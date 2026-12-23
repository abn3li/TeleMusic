package com.abn3li.telemusic.data.telegram

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull
import android.content.Context
import android.util.Log
import com.abn3li.telemusic.data.settings.ProxySettings
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.ConcurrentHashMap
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A Telegram call made while Telegram isn't set up (before the Telegram settings' setup, or after
 * Log Out). Its message is what the user sees. */
class TelegramNotSetUpException : IllegalStateException("Telegram isn't set up - set it up in Settings > Telegram")

/**
 * Coroutine wrapper around TDLib. Credentials come in at start() time (never baked into the
 * build). TDLib itself is vendored in third_party/tdlib.
 */
class TdlibManager(private val context: Context) {

    private val nativeLibrary by lazy { System.loadLibrary("tdjni") }

    // Volatile: set on the main thread (Telegram setup), read from playback/IO threads.
    @Volatile private var client: Client? = null

    /** Telegram is set up and TDLib is running - false before setup and after Log Out, when
     * Telegram songs can't be streamed or downloaded. */
    val isStarted: Boolean get() = client != null
    private val _authState = MutableStateFlow<TelegramAuthState>(TelegramAuthState.LoggedOut)
    val authState: StateFlow<TelegramAuthState> = _authState

    private val _connectionState = MutableStateFlow<TelegramConnectionState>(TelegramConnectionState.CONNECTING)
    val connectionState: StateFlow<TelegramConnectionState> = _connectionState

    private var apiId: Int = 0
    private var apiHash: String = ""
    private var initialProxySettings: ProxySettings? = null

    // Latest known download progress per fileId (updated from TdApi.UpdateFile on TDLib's own
    // thread, read from a different thread by TdlibDataSource - hence ConcurrentHashMap).
    private val fileProgress = ConcurrentHashMap<Int, TdApi.File>()

    // Fix for the streaming-loop bug: track which fileIds already have a download request in
    // flight so open() being called again (ExoPlayer retries/seeks) never re-issues
    // DownloadFile from byte 0 - it just reads current progress instead.
    private val downloadsStarted = ConcurrentHashMap.newKeySet<Int>()

    // TDLib has said it's fully closed (AuthorizationStateClosed) - see logOut.
    private val tdlibClosed = MutableStateFlow(false)

    fun start(
        apiId: Int,
        apiHash: String,
        initialProxy: ProxySettings? = null
    ) {
        this.apiId = apiId
        this.apiHash = apiHash
        this.initialProxySettings = initialProxy
        _connectionState.value = if (initialProxy?.enabled == true) TelegramConnectionState.CONNECTING_TO_PROXY else TelegramConnectionState.CONNECTING
        // TDLib's native logging defaults to a very verbose level that writes real message
        // content, chat/message ids and session details straight to Logcat under the "DLTD"
        // tag - readable via `adb logcat` by anyone with USB debugging access to the device, or
        // by any app holding log-read permissions on older/rooted Android. Level 1 keeps only
        // fatal/error output, which is what TDLib itself recommends for production use.
        // Its Java side leaves loading to the app; OpenSSL and the C++ runtime load with it.
        nativeLibrary
        runCatching { Client.execute(TdApi.SetLogVerbosityLevel(1)) }
        client = Client.create({ update -> handleUpdate(update) }, null, null)

        if (com.abn3li.telemusic.data.settings.OfflineMode.on) setOffline(true)

        // Ultra-fast network options: disable IPv6 timeout delays on IPv4 networks
        client?.send(TdApi.SetOption("prefer_ipv6", TdApi.OptionValueBoolean(false))) { }
        client?.send(TdApi.SetOption("online", TdApi.OptionValueBoolean(true))) { }

        // The proxy applies from the first connection. (Telegram has no DNS setting: it reaches
        // its servers by address, so the DNS picked in Settings is for the rest of the app.)
        applyProxySettings(initialProxy)
    }

    /** Offline Mode: TDLib drops its connection and makes no other, or connects again. */
    fun setOffline(offline: Boolean) {
        client?.send(TdApi.SetNetworkType(if (offline) TdApi.NetworkTypeNone() else TdApi.NetworkTypeOther())) { }
    }

    /**
     * Called when the app returns to the foreground. Keeps TDLib's network socket active
     * without artificially resetting the connection state.
     */
    fun onAppForegrounded() {
        if (_authState.value is TelegramAuthState.Ready) {
            Log.d("TdlibManager", "App foregrounded, refreshing online option...")
            client?.send(TdApi.SetOption("online", TdApi.OptionValueBoolean(true))) { }
        }
    }

    /**
     * Applies MTProto proxy settings directly to TDLib and forces immediate proxy lock.
     */
    fun applyProxySettings(proxy: ProxySettings?) {
        if (proxy != null && proxy.enabled && proxy.server.isNotBlank()) {
            _connectionState.value = TelegramConnectionState.CONNECTING_TO_PROXY
            val proxyType = TdApi.ProxyTypeMtproto(proxy.secret.trim())
            client?.send(TdApi.AddProxy(TdApi.Proxy(proxy.server.trim(), proxy.port, proxyType), true, "")) { result ->
                if (result is TdApi.AddedProxy) {
                    Log.d("TdlibManager", "AddProxy succeeded with id=${result.id}, enabling proxy immediately...")
                    client?.send(TdApi.EnableProxy(result.id)) { }
                } else {
                    Log.d("TdlibManager", "AddProxy result: $result")
                }
            }
        } else {
            _connectionState.value = TelegramConnectionState.CONNECTING
            client?.send(TdApi.DisableProxy()) { }
        }
    }

    private fun handleUpdate(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> handleAuthState(update.authorizationState)
            is TdApi.UpdateConnectionState -> handleConnectionState(update.state)
            is TdApi.UpdateFile -> fileProgress[update.file.id] = update.file
            is TdApi.UpdateMessageSendSucceeded ->
                if (!abandonedSends.remove(update.oldMessageId)) sendResult(update.oldMessageId).complete(update.message.id)
            is TdApi.UpdateMessageSendFailed ->
                if (!abandonedSends.remove(update.oldMessageId)) sendResult(update.oldMessageId).completeExceptionally(RuntimeException(update.error.message))
        }
    }

    // Files being sent (see sendDocument), by the message's temporary id until Telegram has it.
    // Either side may get here first: the update can arrive before SendMessage's own reply.
    private val pendingSends = ConcurrentHashMap<Long, kotlinx.coroutines.CompletableDeferred<Long>>()
    private fun sendResult(temporaryId: Long) = pendingSends.computeIfAbsent(temporaryId) { kotlinx.coroutines.CompletableDeferred() }
    // Sends given up on: their late update is dropped instead of left waiting in pendingSends.
    private val abandonedSends = ConcurrentHashMap.newKeySet<Long>()

    /** A document in a chat: its message, when it was sent, its file and its name. */
    data class ChatDocument(val messageId: Long, val dateSeconds: Int, val fileId: Int, val fileName: String)

    /** Sends the file at [path] to [chatId] as a document with [caption], and waits until it's
     * uploaded (up to 10 minutes). Returns the sent message's id. */
    suspend fun sendDocument(chatId: Long, path: String, caption: String): Long {
        runCatching { sendSuspend(TdApi.OpenChat(chatId)) }
        val content = TdApi.InputMessageDocument(
            TdApi.InputDocument(TdApi.InputFileLocal(path), null, true),
            TdApi.FormattedText(caption, emptyArray())
        )
        val pending = sendSuspend(TdApi.SendMessage(chatId, null, null, null, null, content)) as TdApi.Message
        if (pending.sendingState == null) return pending.id
        val sentId = withTimeoutOrNull(10 * 60_000L) { sendResult(pending.id).await() }
        // Removed after any result; if none came, its update may still arrive, and is dropped.
        if (pendingSends.remove(pending.id)?.isCompleted != true) abandonedSends += pending.id
        return sentId ?: error("Upload didn't finish")
    }

    /** The newest documents in [chatId] whose text matches [query], newest first. */
    suspend fun findDocuments(chatId: Long, query: String, limit: Int = 20): List<ChatDocument> {
        runCatching { sendSuspend(TdApi.OpenChat(chatId)) }
        val found = sendSuspend(
            TdApi.SearchChatMessages(chatId, null, query, null, 0, 0, limit, TdApi.SearchMessagesFilterDocument())
        ) as TdApi.FoundChatMessages
        return found.messages.mapNotNull { message ->
            val doc = (message.content as? TdApi.MessageDocument)?.document ?: return@mapNotNull null
            ChatDocument(message.id, message.date, doc.document.id, doc.fileName)
        }.sortedByDescending { it.messageId }
    }

    /** Downloads a whole file, waiting as long as it keeps moving; stops after [stallMs] with no progress. */
    suspend fun downloadWhileMoving(fileId: Int, stallMs: Long = 30_000L): String {
        sendSuspend(TdApi.DownloadFile(fileId, 1, 0, 0, false))
        var lastSize = -1L
        var lastMoved = System.currentTimeMillis()
        while (true) {
            val file = sendSuspend(TdApi.GetFile(fileId)) as TdApi.File
            if (file.local.isDownloadingCompleted) return file.local.path
            if (file.local.downloadedSize != lastSize) {
                lastSize = file.local.downloadedSize
                lastMoved = System.currentTimeMillis()
            } else if (System.currentTimeMillis() - lastMoved > stallMs) {
                runCatching { sendSuspend(TdApi.CancelDownloadFile(fileId, false)) }
                error("Download stopped")
            }
            delay(500)
        }
    }

    /** Deletes messages in [chatId] for everyone (your own messages, or a channel you post in). */
    suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        sendSuspend(TdApi.DeleteMessages(chatId, messageIds.toLongArray(), true))
    }

    private fun handleConnectionState(state: TdApi.ConnectionState) {
        when (state) {
            is TdApi.ConnectionStateReady -> {
                Log.d("TdlibManager", "ConnectionStateReady received from TDLib C++ socket engine!")
                _connectionState.value = TelegramConnectionState.CONNECTED
            }
            is TdApi.ConnectionStateConnecting -> _connectionState.value = TelegramConnectionState.CONNECTING
            is TdApi.ConnectionStateConnectingToProxy -> _connectionState.value = TelegramConnectionState.CONNECTING_TO_PROXY
            is TdApi.ConnectionStateWaitingForNetwork -> _connectionState.value = TelegramConnectionState.WAITING_FOR_NETWORK
            is TdApi.ConnectionStateUpdating -> _connectionState.value = TelegramConnectionState.UPDATING
            else -> _connectionState.value = TelegramConnectionState.DISCONNECTED
        }
    }

    private fun handleAuthState(state: TdApi.AuthorizationState) {
        logLoginState(state)
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> {
                check(apiId != 0 && apiHash.isNotBlank()) { "TdlibManager.start() called without real credentials" }

                // Apply the proxy, if one is set
                applyProxySettings(initialProxySettings)

                val params = TdApi.SetTdlibParameters().apply {
                    databaseDirectory = context.filesDir.absolutePath + "/tdlib"
                    useMessageDatabase = true
                    useSecretChats = false
                    apiId = this@TdlibManager.apiId
                    apiHash = this@TdlibManager.apiHash
                    systemLanguageCode = java.util.Locale.getDefault().toLanguageTag()
                    deviceModel = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}"
                    systemVersion = "Android ${android.os.Build.VERSION.RELEASE}"
                    applicationVersion = context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
                }
                client?.send(params) { result ->
                    if (result is TdApi.Error) {
                        Log.w(LOGIN_TAG, "parameters refused: ${result.code} ${result.message}")
                        _authState.value = TelegramAuthState.Error("TDLib params rejected (${result.code}): ${result.message}")
                    }
                }
            }
            is TdApi.AuthorizationStateWaitPhoneNumber -> _authState.value = TelegramAuthState.WaitingForPhoneNumber
            is TdApi.AuthorizationStateWaitCode -> _authState.value = waitingForCode(state.codeInfo)
            is TdApi.AuthorizationStateWaitOtherDeviceConfirmation -> _authState.value = TelegramAuthState.WaitingForQrScan(state.link)
            is TdApi.AuthorizationStateWaitEmailAddress -> _authState.value = TelegramAuthState.WaitingForEmail
            is TdApi.AuthorizationStateWaitEmailCode ->
                _authState.value = TelegramAuthState.WaitingForEmailCode(state.codeInfo?.emailAddressPattern.orEmpty())
            is TdApi.AuthorizationStateWaitPassword -> _authState.value = TelegramAuthState.WaitingForPassword(state.passwordHint.orEmpty())
            is TdApi.AuthorizationStateWaitRegistration -> _authState.value = TelegramAuthState.Unsupported(
                "This number has no Telegram account. Check the number, or make the account in the Telegram app first.")
            is TdApi.AuthorizationStateWaitPremiumPurchase -> _authState.value = TelegramAuthState.Unsupported(
                "Telegram asks for a payment to send a code to this number. Sign in to the Telegram app first, then ask for the code here again.")
            is TdApi.AuthorizationStateReady -> {
                _authState.value = TelegramAuthState.Ready
            }
            is TdApi.AuthorizationStateClosed -> {
                tdlibClosed.value = true
                _authState.value = TelegramAuthState.LoggedOut
                _connectionState.value = TelegramConnectionState.DISCONNECTED
            }
            else -> {
                _authState.value = TelegramAuthState.Connecting
            }
        }
    }

    // Login steps and Telegram's answers, for finding out why a code doesn't arrive. Only kinds and
    // error names: never the number, the code, the password, the email, the QR link or the API id.
    private fun logLoginState(state: TdApi.AuthorizationState) {
        val detail = (state as? TdApi.AuthorizationStateWaitCode)?.codeInfo?.let { info ->
            " sentBy=${info.type?.javaClass?.simpleName} next=${info.nextType?.javaClass?.simpleName} timeout=${info.timeout}s"
        }.orEmpty()
        Log.i(LOGIN_TAG, "state ${state.javaClass.simpleName}$detail")
    }

    private suspend fun sendLogin(function: TdApi.Function<*>): TdApi.Object {
        val name = function.javaClass.simpleName
        Log.i(LOGIN_TAG, "ask $name (connection ${_connectionState.value})")
        return try {
            sendSuspend(function).also { Log.i(LOGIN_TAG, "ok $name") }
        } catch (e: kotlinx.coroutines.CancellationException) {
            Log.w(LOGIN_TAG, "no answer to $name")
            throw e
        } catch (e: Exception) {
            // Only numbers of 7 digits and up could be a phone; waits (FLOOD_WAIT) are kept.
            Log.w(LOGIN_TAG, "refused $name: ${e.message?.replace(Regex("\\d{7,}"), "#")}")
            throw e
        }
    }

    private fun waitingForCode(info: TdApi.AuthenticationCodeInfo): TelegramAuthState {
        val type = info.type
        return TelegramAuthState.WaitingForCode(
            phoneNumber = info.phoneNumber.orEmpty().let { if (it.isBlank() || it.startsWith("+")) it else "+$it" },
            delivery = describeCodeDelivery(type),
            nextDelivery = info.nextType?.let { describeCodeDelivery(it) },
            resendAtMillis = android.os.SystemClock.elapsedRealtime() + info.timeout.coerceAtLeast(0) * 1000L,
            digits = type !is TdApi.AuthenticationCodeTypeSmsWord && type !is TdApi.AuthenticationCodeTypeSmsPhrase,
            link = (type as? TdApi.AuthenticationCodeTypeFragment)?.url?.takeIf { it.startsWith("https://") },
            inTelegram = type is TdApi.AuthenticationCodeTypeTelegramMessage
        )
    }

    private fun describeCodeDelivery(type: TdApi.AuthenticationCodeType): String = when (type) {
        is TdApi.AuthenticationCodeTypeTelegramMessage ->
            "a message inside the Telegram app, on a device signed in with this number (the \"Telegram\" chat). Not SMS."
        is TdApi.AuthenticationCodeTypeSms -> "SMS."
        is TdApi.AuthenticationCodeTypeSmsWord -> "SMS with a word, starting with \"${type.firstLetter.orEmpty()}\"."
        is TdApi.AuthenticationCodeTypeSmsPhrase -> "SMS with a phrase, starting with \"${type.firstWord.orEmpty()}\"."
        is TdApi.AuthenticationCodeTypeCall -> "a phone call that reads the code."
        is TdApi.AuthenticationCodeTypeFlashCall -> "a short phone call; the code is in the number that calls."
        is TdApi.AuthenticationCodeTypeMissedCall ->
            "a missed call from ${type.phoneNumberPrefix.orEmpty()}…; the code is that number's last ${type.length} digits."
        is TdApi.AuthenticationCodeTypeFragment -> "Fragment, where this number was bought."
        is TdApi.AuthenticationCodeTypeFirebaseAndroid, is TdApi.AuthenticationCodeTypeFirebaseIos ->
            "a check only the official Telegram app can do."
        else -> "a way this app doesn't know (${type.javaClass.simpleName})."
    }

    suspend fun submitPhoneNumber(phone: String) = sendLogin(TdApi.SetAuthenticationPhoneNumber(phone, null))
    suspend fun submitCode(code: String) = sendLogin(TdApi.CheckAuthenticationCode(code))
    suspend fun resendCode() = sendLogin(TdApi.ResendAuthenticationCode(TdApi.ResendCodeReasonUserRequest()))
    suspend fun requestQr() = sendLogin(TdApi.RequestQrCodeAuthentication(LongArray(0)))
    suspend fun submitEmail(address: String) = sendLogin(TdApi.SetAuthenticationEmailAddress(address))
    suspend fun submitEmailCode(code: String) =
        sendLogin(TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(code)))

    private val restarting = kotlinx.coroutines.sync.Mutex()

    /** Back from the QR code to the phone number. Telegram keeps making new QR codes for as long
     * as TDLib waits on one, so TDLib is closed and started again ([start]). Nothing is signed
     * out: a scan that just went through is simply signed in after the restart. */
    suspend fun leaveQr(start: () -> Unit) {
        if (!restarting.tryLock()) return
        try {
            val running = client ?: return
            if (_authState.value !is TelegramAuthState.WaitingForQrScan) return
            tdlibClosed.value = false
            running.send(TdApi.Close()) { }
            // Still open: starting a second one on the same files would fail.
            withTimeoutOrNull(LOG_OUT_TIMEOUT_MS) { tdlibClosed.first { it } } ?: return
            start()
        } finally {
            restarting.unlock()
        }
    }

    suspend fun submitPassword(password: String) = sendLogin(TdApi.CheckAuthenticationPassword(password))

    /**
     * Applies MTProto proxy settings directly to TDLib and forces connection via proxy.
     */
    suspend fun applyProxy(enabled: Boolean, server: String, port: Int, secret: String): Boolean {
        return try {
            val settings = ProxySettings(enabled = enabled, server = server, port = port, secret = secret)
            applyProxySettings(settings)
            true
        } catch (e: Exception) {
            Log.e("TdlibManager", "Failed to apply MTProto proxy settings", e)
            false
        }
    }

    /** Lists channels the account already belongs to (including fully private ones with no
     * public username) - used instead of asking the user to type a username.
     *
     * TdApi.GetChats only returns whatever is already sitting in TDLib's LOCAL chat list
     * cache - it never talks to the server itself. TdApi.LoadChats is what actually populates
     * that cache, and per TDLib's own docs it has to be called REPEATEDLY: each call loads
     * some more chats, and it only throws its documented "chat list is fully loaded" error
     * once the list is completely populated. A single LoadChats call, or stopping the moment
     * GetChats returns ANY chats at all, can both return a list that's still missing the
     * specific channel the user wants - especially right after a fresh login, when the cache
     * starts out completely empty.
     *
     * The loop used to treat ANY exception from LoadChats - not just that specific "fully
     * loaded" signal - as "done", so a single transient/unrelated error (a slow connection
     * right after login, for instance) silently cut the load short after just one batch,
     * which is exactly what made only a handful of channels ever show up. It now only stops on
     * that specific completion message and otherwise keeps retrying (with a cap on CONSECUTIVE
     * real failures, so a genuinely broken connection still doesn't loop forever). */
    suspend fun listMyChats(limit: Int = 200, resolvePublicStatus: Boolean = true): List<TelegramChatInfo> {
        // Both the main list AND Archive - a channel the user synced from once can end up
        // archived later (Telegram does this automatically for a quiet chat, and the user can
        // do it manually too, both very plausible right after moving on to sync a different
        // channel). ChatListMain-only meant an archived channel's songs silently became
        // unresolvable forever the moment lastSyncedChatId moved past it - this same list also
        // backs the Sync screen's own picker, so it was ALSO impossible to select that channel
        // again to re-sync it, not just a background lookup failure.
        val chatIds = (loadChatIds(TdApi.ChatListMain(), limit) + loadChatIds(TdApi.ChatListArchive(), limit)).distinct()
        Log.d("TdlibManager", "listMyChats: local cache has ${chatIds.size} chats (main+archive) after loading")

        // Fetched in parallel, not one GetChat round trip after another - with limit raised to
        // 200 (from 100) and a GetSupergroup lookup now added per channel, doing this
        // sequentially made a large account's fetch noticeably slower for no reason: each
        // sendSuspend is an independent TDLib request/callback pair, so there's nothing for one
        // chat's fetch to wait on from another's.
        val chats = coroutineScope {
            chatIds.map { id -> async { runCatching { sendSuspend(TdApi.GetChat(id)) as TdApi.Chat }.getOrNull() } }
                .awaitAll()
                .filterNotNull()
        }

        // Public/private needs a second call per channel (Chat itself doesn't carry a username,
        // only the linked Supergroup does) - skippable via resolvePublicStatus for callers like
        // findFirstChannelId() that only want a chat id and would otherwise pay for a
        // GetSupergroup round trip on every channel just to throw the result away.
        //
        // Resolved as its own parallel pass over the DISTINCT supergroup ids first, into a
        // plain read-only map, rather than a shared mutable cache mutated from inside the
        // per-chat fetch above: sendSuspend's callback can resume on whichever thread TDLib's
        // own callback dispatch uses, so concurrent getOrPut()s into a shared HashMap from that
        // context would be a real race (and a plain HashMap isn't thread-safe to begin with).
        val publicBySupergroupId = if (resolvePublicStatus) {
            val supergroupIds = chats.mapNotNull { (it.type as? TdApi.ChatTypeSupergroup)?.takeIf { t -> t.isChannel }?.supergroupId }.distinct()
            coroutineScope {
                supergroupIds.map { supergroupId ->
                    async {
                        supergroupId to (runCatching { sendSuspend(TdApi.GetSupergroup(supergroupId)) as TdApi.Supergroup }
                            .getOrNull()?.usernames?.activeUsernames?.isNotEmpty() == true)
                    }
                }.awaitAll()
            }.toMap()
        } else {
            emptyMap()
        }

        // Own user id, so a private chat with yourself (i.e. Saved Messages) can be excluded
        // below - it's already surfaced as its own dedicated row via getSavedMessagesChat(),
        // and without this it would now also show up a second time in the general list below,
        // now that private chats aren't filtered out entirely any more.
        val myId = runCatching { (sendSuspend(TdApi.GetMe()) as TdApi.User).id }.getOrNull()

        // Bot vs a real person is NOT something the Chat object itself carries - only the linked
        // User's own `type` says that, same "needs a second call per item" shape as the
        // public/private resolution above, so it's resolved the same way: one parallel pass over
        // the distinct private-chat user ids into a read-only map.
        val privateUserIds = chats.mapNotNull { (it.type as? TdApi.ChatTypePrivate)?.userId }.distinct()
        val botByUserId = coroutineScope {
            privateUserIds.map { userId ->
                async {
                    userId to (runCatching { sendSuspend(TdApi.GetUser(userId)) as TdApi.User }
                        .getOrNull()?.type is TdApi.UserTypeBot)
                }
            }.awaitAll()
        }.toMap()

        return chats.mapNotNull { chat ->
            when (val type = chat.type) {
                is TdApi.ChatTypeSupergroup -> {
                    val category = if (type.isChannel) TelegramChatCategory.CHANNEL else TelegramChatCategory.GROUP
                    val isPublic = type.isChannel && publicBySupergroupId[type.supergroupId] == true
                    TelegramChatInfo(chat.id, chat.title, category, isPublic)
                }
                is TdApi.ChatTypeBasicGroup -> TelegramChatInfo(chat.id, chat.title, TelegramChatCategory.GROUP)
                is TdApi.ChatTypePrivate -> {
                    if (type.userId == myId) return@mapNotNull null
                    val category = if (botByUserId[type.userId] == true) TelegramChatCategory.BOT else TelegramChatCategory.CHAT
                    TelegramChatInfo(chat.id, chat.title, category)
                }
                is TdApi.ChatTypeSecret -> {
                    if (type.userId == myId) return@mapNotNull null
                    TelegramChatInfo(chat.id, chat.title, TelegramChatCategory.CHAT)
                }
                else -> null
            }
        }
    }

    /** Fully loads and returns every chat id in [chatList] - the retry loop LoadChats itself
     * needs (see listMyChats' own doc above this call site) factored out so it can run once per
     * chat list instead of just the main one. */
    private suspend fun loadChatIds(chatList: TdApi.ChatList, limit: Int): List<Long> {
        var consecutiveFailures = 0
        for (i in 0 until 40) {
            try {
                sendSuspend(TdApi.LoadChats(chatList, limit))
                consecutiveFailures = 0
            } catch (e: Exception) {
                val message = e.message.orEmpty()
                if (message.contains("fully loaded", ignoreCase = true) || message.contains("404")) {
                    break // The documented "nothing left to load" signal - genuinely done.
                }
                Log.w("TdlibManager", "LoadChats attempt $i failed (not the completion signal): $message")
                consecutiveFailures++
                if (consecutiveFailures >= 3) break // A persistent unrelated failure, not "done" - stop retrying but keep whatever loaded so far.
            }
        }
        return (sendSuspend(TdApi.GetChats(chatList, limit)) as TdApi.Chats).chatIds.toList()
    }

    /** The "Saved Messages" chat - just the private chat with your own account, same convention
     * Telegram's own clients use (there's no dedicated chat type for it).
     *
     * Originally used GetChat on your own user id, which only succeeds if that chat object is
     * ALREADY sitting in TDLib's local cache - true for most accounts (any client opening Saved
     * Messages once is enough to seed it), but not guaranteed for one that never has, especially
     * right after a fresh login before anything's been materialized locally. That's exactly why
     * it worked "for some accounts" and not others. CreatePrivateChat(force = true) is TDLib's
     * actual documented way to get this chat regardless of whether it already exists locally -
     * it creates it on the spot if needed, so it can't come back missing the way GetChat did. */
    suspend fun getSavedMessagesChat(): TelegramChatInfo? = try {
        val myId = (sendSuspend(TdApi.GetMe()) as TdApi.User).id
        val chat = sendSuspend(TdApi.CreatePrivateChat(myId, true)) as TdApi.Chat
        TelegramChatInfo(chat.id, chat.title.ifBlank { "Saved Messages" }, TelegramChatCategory.CHAT)
    } catch (_: Exception) {
        null
    }

    private val AUDIO_EXTENSIONS_SET = setOf("flac", "wav", "m4a", "mp3", "ogg", "opus", "aac", "alac", "wma", "weba")
    // DSD files (.dsf/.dff) can't be played by the app, so they're never synced.
    private val UNSUPPORTED_EXTENSIONS_SET = setOf("dsf", "dff")

    /**
     * One page of a chat's music: audio messages, or (with [documents]) audio files sent as
     * documents. The two are separate searches with their own paging - mixing them into one
     * page and continuing from its oldest message skipped every audio message between the two.
     * [TelegramAudioPage.nextFromMessageId] is TDLib's own cursor for the next page (0 = done);
     * it follows the raw search, so a page of non-audio documents still pages on. A failed
     * search ends that search (empty page, cursor 0).
     */
    suspend fun fetchAudioPage(chatId: Long, fromMessageId: Long, documents: Boolean, limit: Int = 50): TelegramAudioPage {
        val filter = if (documents) TdApi.SearchMessagesFilterDocument() else TdApi.SearchMessagesFilterAudio()
        val found = runCatching {
            sendSuspend(TdApi.SearchChatMessages(chatId, null, "", null, fromMessageId, 0, limit, filter)) as TdApi.FoundChatMessages
        }.getOrNull() ?: return TelegramAudioPage(emptyList(), 0, failed = true)

        val songs = found.messages.mapNotNull { message ->
            when (val content = message.content) {
                is TdApi.MessageAudio -> {
                    val audio = content.audio
                    val ext = audio.fileName.substringAfterLast('.', "").lowercase()
                    if (ext in UNSUPPORTED_EXTENSIONS_SET) return@mapNotNull null
                    TelegramAudioMessage(
                        message.id,
                        audio.audio.id,
                        audio.title.ifBlank { audio.fileName },
                        audio.performer,
                        audio.duration,
                        sizeBytes = audio.audio.size.takeIf { it > 0 } ?: audio.audio.expectedSize,
                        mimeType = audio.mimeType.orEmpty(),
                        dateSeconds = message.date,
                        thumbnailFileId = audio.albumCoverThumbnail?.file?.id ?: 0
                    )
                }
                is TdApi.MessageDocument -> {
                    val doc = content.document
                    val ext = doc.fileName.substringAfterLast('.', "").lowercase()
                    if (ext !in AUDIO_EXTENSIONS_SET) return@mapNotNull null
                    TelegramAudioMessage(
                        message.id,
                        doc.document.id,
                        doc.fileName.substringBeforeLast('.'),
                        "Telegram Document",
                        0,
                        sizeBytes = doc.document.size.takeIf { it > 0 } ?: doc.document.expectedSize,
                        mimeType = doc.mimeType.orEmpty(),
                        dateSeconds = message.date,
                        thumbnailFileId = doc.thumbnail?.file?.id ?: 0
                    )
                }
                else -> null
            }
        }
        return TelegramAudioPage(songs, found.nextFromMessageId)
    }

    /** Fetches the current valid session-local file ID for a message from TDLib. [chatId] is
     * always one this client already resolved a real Chat object for (via listMyChats/
     * getSavedMessagesChat, which built the candidate list this is called against) - a separate
     * GetChat here would just be a wasted round trip re-confirming something already known,
     * which mattered: this runs once PER CANDIDATE CHAT in a parallel sweep (see
     * MusicRepository.getFreshFileIdForSong), so a redundant hop on every candidate raised the
     * floor of the whole sweep's total time, not just one lookup's. */
    suspend fun getFreshFileId(chatId: Long, messageId: Long): Int? {
        return try {
            // TDLib documents GetChatHistory/history-dependent calls as needing the chat opened
            // first, and testing showed GetMessage/GetMessages themselves can miss for a chat
            // this client session never opened (e.g. any chat other than the one just synced) -
            // cheap and idempotent, safe to call on every lookup rather than tracking which
            // chats are "already open".
            runCatching { sendSuspend(TdApi.OpenChat(chatId)) }
            var message = runCatching { sendSuspend(TdApi.GetMessage(chatId, messageId)) as? TdApi.Message }.getOrNull()
            if (message == null) {
                val messages = sendSuspend(TdApi.GetMessages(chatId, longArrayOf(messageId))) as? TdApi.Messages
                message = messages?.messages?.firstOrNull()
            }
            val fileId = (message?.content as? TdApi.MessageAudio)?.audio?.audio?.id
                ?: (message?.content as? TdApi.MessageDocument)?.document?.document?.id
            if (fileId == null) {
                Log.w("TdlibManager", "getFreshFileId(chatId=$chatId, messageId=$messageId): message=${message != null}, not audio or document")
            }
            fileId
        } catch (e: Exception) {
            Log.w("TdlibManager", "getFreshFileId(chatId=$chatId, messageId=$messageId) failed: ${e.message}")
            null
        }
    }

    /** Where a file's downloaded part sits, once its start is on disk; null before that. */
    suspend fun partialFilePath(fileId: Int): String? = runCatching {
        val file = sendSuspend(TdApi.GetFile(fileId)) as? TdApi.File ?: return null
        file.local.path.takeIf { !it.isNullOrBlank() && file.local.downloadedPrefixSize > 0 && java.io.File(it).exists() }
    }.getOrNull()

    /** Fetches the exact total file size for a fileId directly from TDLib's file metadata. */
    suspend fun getFreshFileSize(fileId: Int): Long? {
        return try {
            val file = sendSuspend(TdApi.GetFile(fileId)) as? TdApi.File
            val size = file?.expectedSize?.takeIf { it > 0 }?.toLong()
                ?: file?.size?.takeIf { it > 0 }?.toLong()
            size
        } catch (_: Exception) {
            null
        }
    }

    /** Finds the first channel chatId in the user's account if lastSyncedChatId isn't stored yet. */
    suspend fun findFirstChannelId(): Long? {
        return try {
            val chats = listMyChats(resolvePublicStatus = false).filter { it.category == TelegramChatCategory.CHANNEL }
            chats.firstOrNull()?.id
        } catch (_: Exception) {
            null
        }
    }

    /** A small cover from Telegram, downloaded once; its local path, or null when it can't be had. */
    suspend fun downloadThumbnail(fileId: Int): String? = runCatching {
        val file = sendSuspend(TdApi.DownloadFile(fileId, 1, 0, 0, true)) as TdApi.File
        file.local.path.takeIf { file.local.isDownloadingCompleted && it.isNotEmpty() }
    }.getOrNull()

    /** Asks for the whole file. When TDLib says it already has it but the file is gone (deleted
     * without it), it's told so and asked again. */
    private suspend fun requestDownload(fileId: Int, priority: Int, synchronous: Boolean): TdApi.File {
        val file = sendSuspend(TdApi.DownloadFile(fileId, priority, 0, 0, synchronous)) as TdApi.File
        val gone = file.local.isDownloadingCompleted && (file.local.path.isNullOrBlank() || !java.io.File(file.local.path).exists())
        if (!gone) return file
        runCatching { sendSuspend(TdApi.DeleteFile(fileId)) }
        return sendSuspend(TdApi.DownloadFile(fileId, priority, 0, 0, synchronous)) as TdApi.File
    }

    /** Full blocking download - used only for the explicit "Download" button, not streaming. */
    suspend fun downloadFile(fileId: Int): String {
        requestDownload(fileId, 1, synchronous = true)
        var file = sendSuspend(TdApi.GetFile(fileId)) as TdApi.File
        var attempts = 0
        while (!file.local.isDownloadingCompleted && attempts < 120) {
            delay(500)
            file = sendSuspend(TdApi.GetFile(fileId)) as TdApi.File
            attempts++
        }
        check(file.local.isDownloadingCompleted) { "Download did not complete for file $fileId" }
        return file.local.path
    }

    /**
     * Starts (or affirms) a background streaming download WITHOUT blocking - safe to call
     * from DataSource.open() every time it's invoked, because it only actually issues
     * TdApi.DownloadFile the FIRST time for a given fileId (fixes the streaming-loop bug
     * where re-opening the DataSource kept re-requesting from byte 0).
     */
    suspend fun beginStreamingDownload(fileId: Int): TdApi.File {
        return try {
            if (downloadsStarted.add(fileId)) {
                val file = requestDownload(fileId, 32, synchronous = false)
                fileProgress[fileId] = file
                file
            } else {
                var file = sendSuspend(TdApi.GetFile(fileId)) as TdApi.File
                // Already requested this session, but TDLib is no longer fetching it: the
                // download stalled/was cancelled, or its finished file was deleted since (cache
                // limit, Clear Cache). Ask again - a GetFile alone would wait on bytes forever.
                // A download that's still active is left alone (re-requesting it is what used to
                // restart streams from byte 0).
                val local = file.local
                val fileGone = local.isDownloadingCompleted && (local.path.isNullOrBlank() || !java.io.File(local.path).exists())
                if (fileGone || (!local.isDownloadingCompleted && !local.isDownloadingActive)) {
                    file = sendSuspend(TdApi.DownloadFile(fileId, 32, 0, 0, false)) as TdApi.File
                }
                fileProgress[fileId] = file
                file
            }
        } catch (e: Exception) {
            downloadsStarted.remove(fileId)
            throw e
        }
    }

    /** Real on-disk paths (canonical) of the files TDLib is downloading for playback right now -
     * the partial files a cache wipe must leave alone so the playing song keeps streaming. */
    suspend fun activeDownloadPaths(): Set<String> = downloadsStarted.mapNotNullTo(HashSet()) { fileId ->
        val file = runCatching { sendSuspend(TdApi.GetFile(fileId)) as? TdApi.File }.getOrNull()
        file?.local?.path?.takeIf { it.isNotBlank() }?.let { runCatching { java.io.File(it).canonicalPath }.getOrNull() }
    }

    /** Removes a finished download's file through TDLib itself (so TDLib's own records say it's
     * gone and a later download really fetches it again), and forgets it for this session. */
    suspend fun deleteDownloadedFile(fileId: Int) {
        runCatching { sendSuspend(TdApi.DeleteFile(fileId)) }
        forgetDownload(fileId)
    }

    /** Called when this app deletes a finished cache file itself, so a later replay requests a
     * fresh download instead of trusting what this session saw before. */
    fun forgetDownload(fileId: Int) {
        downloadsStarted.remove(fileId)
        fileProgress.remove(fileId)
    }

    /** Non-suspending - safe to call from a playback/loading thread. */
    fun getCachedFileProgress(fileId: Int): TdApi.File? = fileProgress[fileId]

    /** Diagnostic only - see TdlibDataSource.open()'s own doc on why this is being checked. */
    fun hasStartedDownload(fileId: Int): Boolean = fileId in downloadsStarted

    /**
     * Stops TDLib actually downloading [fileId] in the background - beginStreamingDownload()
     * requests the WHOLE file at real priority, and TDLib keeps working on that request
     * regardless of whether the song is still playing, so without an explicit cancel every
     * skipped-past streamed song kept silently downloading to completion (consuming bandwidth
     * and disk MusicRepository.enforceCacheLimit() has no way to know about or bound until each
     * one finishes - see NowPlayingViewModel's own doc on the job this backs). Removing the
     * fileId from downloadsStarted too so a later replay of the same song calls DownloadFile
     * again instead of skipping straight to a stale GetFile that won't resume anything.
     *
     * CancelDownloadFile alone only stops further progress - it does NOT remove the partial
     * bytes TDLib already wrote to its own storage directory. Since MusicRepository only ever
     * records a song's localFilePath once markStreamedFileCached() observes a real completion,
     * a cancelled-but-incomplete download's partial file never gets a DB row at all - making it
     * permanently invisible to enforceCacheLimit()'s DB-driven accounting despite very much
     * taking up real disk space. DeleteFile is what actually removes it, so it's called here too
     * (skipped if the download had already finished by the time this ran - deleting a
     * genuinely-completed, about-to-be-tracked cache file would be its own bug).
     *
     * The completion check re-fetches via GetFile rather than trusting the cached fileProgress
     * map: that map is only updated by TDLib's own async UpdateFile push, so it can still say
     * "incomplete" for a moment after the download has actually finished (e.g. skipping to the
     * next song at the exact instant the outgoing one completes) - trusting the stale value
     * there would delete a file that just became a legitimate, about-to-be-tracked cache entry.
     */
    suspend fun cancelDownload(fileId: Int) {
        downloadsStarted.remove(fileId)
        val freshFile = runCatching { sendSuspend(TdApi.GetFile(fileId)) as? TdApi.File }.getOrNull()
        val wasIncomplete = freshFile?.local?.isDownloadingCompleted != true
        runCatching { sendSuspend(TdApi.CancelDownloadFile(fileId, false)) }
        if (wasIncomplete) {
            runCatching { sendSuspend(TdApi.DeleteFile(fileId)) }
        }
    }

    private suspend fun sendSuspend(function: TdApi.Function<*>): TdApi.Object =
        suspendCancellableCoroutine { cont ->
            client?.send(function) { result ->
                if (result is TdApi.Error) cont.resumeWithException(RuntimeException("TDLib error ${result.code}: ${result.message}"))
                else cont.resume(result)
            } ?: cont.resumeWithException(TelegramNotSetUpException())
        }

    /** Deletes every song file Telegram downloaded, through TDLib so it knows they're gone and
     * fetches them again when asked. What's still downloading stops. */
    suspend fun deleteAudioFiles() {
        for (fileId in downloadsStarted.toList()) runCatching { sendSuspend(TdApi.CancelDownloadFile(fileId, false)) }
        withTimeoutOrNull(DELETE_FILES_TIMEOUT_MS) {
            runCatching {
                sendSuspend(TdApi.OptimizeStorage().apply {
                    // No size, age, count or grace period: all files of these kinds go.
                    fileTypes = arrayOf(TdApi.FileTypeAudio(), TdApi.FileTypeDocument())
                    chatIds = LongArray(0)
                    excludeChatIds = LongArray(0)
                })
            }
        }
        downloadsStarted.clear()
        fileProgress.clear()
    }

    /** Files a Log Out couldn't delete. Only for when Telegram is signed out. */
    fun deleteLeftoverData() {
        if (client == null) java.io.File(context.filesDir, "tdlib").deleteRecursively()
    }

    /** How a Log Out went: whether Telegram's servers ended the session (it no longer appears
     * under Telegram's Devices), and whether this phone's copy of it is gone. */
    data class LogOutResult(val sessionEnded: Boolean, val localDataRemoved: Boolean)

    /**
     * A real logout, not just disconnecting: TdApi.LogOut() ends the session on Telegram's
     * servers (Close() alone only stops TDLib here and leaves the session alive there), then the
     * local session database is deleted so restarting can't quietly restore it. Waits for TDLib
     * to report it has fully closed before deleting its files (up to [LOG_OUT_TIMEOUT_MS] - no
     * connection can hold LogOut up). If LogOut fails or doesn't finish, TDLib is closed
     * directly and the result says the session may still be open on Telegram's side.
     */
    suspend fun logOut(): LogOutResult {
        val running = client
        var sessionEnded = false
        if (running != null) {
            tdlibClosed.value = false
            sessionEnded = try {
                sendSuspend(TdApi.LogOut())
                withTimeoutOrNull(LOG_OUT_TIMEOUT_MS) { tdlibClosed.first { it } } != null
            } catch (e: Exception) {
                Log.w("TdlibManager", "LogOut failed: ${e.message}")
                false
            }
            if (!sessionEnded) {
                // Stop TDLib here at least, and wait for it to let go of its files.
                running.send(TdApi.Close()) { }
                withTimeoutOrNull(CLOSE_TIMEOUT_MS) { tdlibClosed.first { it } }
            }
        }

        client = null
        fileProgress.clear()
        downloadsStarted.clear()

        val databaseDirectory = java.io.File(context.filesDir, "tdlib")
        val removed = databaseDirectory.deleteRecursively() || !databaseDirectory.exists() ||
            // A file TDLib was still letting go of: one more try.
            (delay(500).let { databaseDirectory.deleteRecursively() })

        _authState.value = TelegramAuthState.LoggedOut
        _connectionState.value = TelegramConnectionState.DISCONNECTED
        return LogOutResult(sessionEnded = sessionEnded || running == null, localDataRemoved = removed)
    }

    private companion object {
        const val LOGIN_TAG = "TelegramLogin"
        const val LOG_OUT_TIMEOUT_MS = 15_000L
        const val CLOSE_TIMEOUT_MS = 5_000L
        const val DELETE_FILES_TIMEOUT_MS = 30_000L
    }
}