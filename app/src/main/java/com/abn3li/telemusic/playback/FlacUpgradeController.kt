package com.abn3li.telemusic.playback

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.quality.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.util.UUID

/** One search per played item, owned by the service so background playback behaves the same. */
internal class FlacUpgradeController(
    private val app: TgMusicApp,
    private var player: ExoPlayer,
    private val scope: CoroutineScope
) {
    private val store get() = app.flacUpgradeStore
    private val requestLock = Mutex()
    private var job: Job? = null
    private var idleClose: Job? = null
    private var prepareTimeout: Job? = null
    private var client: PeerFlacClient? = null
    private var clientUser: String? = null
    private var attempted: MediaItem? = null
    private var original: MediaItem? = null
    private var streamKey: String? = null
    private var file: File? = null
    private var activeHeader: FlacHeader? = null
    private var cachedKey: String? = null
    private var changingSource = false
    // The addon link playing in place of [original], when an addon's copy won (see tryAddons).
    private var addonUri: String? = null
    private var addonInfo: AddonCopyInfo? = null
    // Addons are asked only when some are installed and their switch is on.
    private val addonsOn get() = app.addons.hasAddons && app.addons.upgradeEnabled.value
    // Soulseek rests while External Addons is on: no sign-in, no searches, no connection kept.
    private val soulseekOn get() = store.preferences.value.enabled && !app.addons.upgradeEnabled.value

    /** The song plays from its upgrade now: a FLAC stream or an addon's copy. */
    private fun upgradedUri(uri: Uri?) = uri?.scheme == "quality" || (addonUri != null && uri?.toString() == addonUri)
    private var nextLoginAt = 0L
    private val detachedSessions = mutableSetOf<PeerFlacClient>()
    // The last "not upgraded" reason logged, so a song's repeated player events log it once.
    private var lastSkip: String? = null

    /** Why this song stays on the original: logged once, and shown in the quality sheet when [show]. */
    private fun skip(item: MediaItem, reason: String, show: Boolean = true) {
        val key = item.mediaId + "|" + reason
        if (key == lastSkip) return
        lastSkip = key
        android.util.Log.i("FlacTransfer", "Not upgraded (" + item.mediaMetadata.title + "): " + reason)
        if (show) store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, reason)
    }

    init {
        store.addonsActive = { addonsOn }
        scope.launch {
            kotlinx.coroutines.flow.combine(store.preferences, app.addons.upgradeEnabled) { p, external -> p to external }.collect { (it, external) ->
                val on = it.enabled && !external
                android.util.Log.i("FlacTransfer", "Upgrade settings; enabled=${it.enabled}; external=$external; hasAccount=${it.hasAccount}")
                if (!on || clientUser != null && clientUser != it.username) {
                    // An addon's copy isn't Soulseek's to undo; nor is a FLAC kept on the phone.
                    if (addonUri == null && (!it.enabled || cachedKey == null)) fallback()
                    stopRequest()
                    // Forgotten before the wait: a song started meanwhile keeps its own search.
                    attempted = null
                    val old = client
                    client = null
                    clientUser = null
                    withContext(Dispatchers.IO) { old?.close() }
                }
                if (on || addonsOn) onPlayerEvent()
            }
        }
        // Which songs the addons are asked about, which addons, and their settings: when one changes,
        // the song playing is looked for again at once, not only after a pause or at a later song.
        // Adding an addon, or turning External Addons off again, counts too.
        scope.launch {
            kotlinx.coroutines.flow.combine(app.addons.upgradeEnabled, app.addons.upgradeYouTube,
                app.addons.upgradeTelegram, app.addons.addons) { external, youtube, telegram, installed ->
                if (!external) null
                else Triple(youtube, telegram, installed.filter { it.enabled }.map { Triple(it.id, it.baseUrl, it.settings) })
            }.distinctUntilChanged().drop(1).collect { lookAgain() }
        }
        // A crashed process can leave only this private temporary directory behind.
        scope.launch(Dispatchers.IO) {
            File(app.cacheDir, "quality_streams").listFiles()?.forEach { it.delete() }
        }
    }

    /** Starts the playing song's search over, with the settings as they are now. A song already
     * playing from a better copy keeps it. */
    private fun lookAgain() {
        if (original != null) return
        stopRequest()
        attempted = null
        lastSkip = null
        onPlayerEvent()
    }

    /** Crossfade: another player carries on, with the next song. */
    fun follow(next: ExoPlayer) {
        player = next
        onPlayerEvent()
    }

    fun onPlayerEvent() {
        if (changingSource) return
        val item = player.currentMediaItem
        if (store.upgradeStatus.value.songId != item?.mediaId) {
            store.resetStatus(item?.mediaId)
            lastSkip = null
        }
        if (original != null && !upgradedUri(item?.localConfiguration?.uri)) {
            stopRequest()
            original = null
            clearStream()
        }
        if (attempted != null && item?.mediaId != attempted?.mediaId) {
            stopRequest()
            attempted = null
        }
        if (!player.playWhenReady) {
            // Pause keeps this song's search, transfer and cache alive. Track changes above,
            // account changes and real transfer failures still own their normal cleanup.
            return
        }
        // Starts as soon as the song is chosen - alongside YouTube's own buffering, not after it.
        if (item == null || item.mediaId == attempted?.mediaId || original != null) return
        if (!store.preferences.value.enabled && !addonsOn) { skip(item, "Automatic upgrade is off.", show = false); return }
        val scheme = item.localConfiguration?.uri?.scheme
        // Telegram streams too, for addons: Soulseek still only takes YouTube songs (see upgrade).
        val schemes = listOf("http", "https", YouTubeAudioCache.CACHED_SCHEME, SabrSessions.SCHEME, "file", "content") +
            if (addonsOn && app.addons.upgradeTelegram.value) listOf("tdlib") else emptyList()
        if (scheme !in schemes) {
            skip(item, "This song plays from \"$scheme\", not a YouTube stream or a saved file.")
            return
        }
        // Already its saved FLAC (see MusicRepository.resolvePlayback): nothing to upgrade.
        val path = item.localConfiguration?.uri?.takeIf { scheme == "file" }?.path
        if (path != null && app.flacCache.holds(java.io.File(path))) {
            attempted = item
            store.status(item.mediaId, FlacUpgradeStage.LOSSLESS, "Playing the FLAC saved on the phone.")
            return
        }
        // Not known before the stream is prepared: the library's own length is used then.
        val title = item.mediaMetadata.title?.toString().orEmpty()
        val artist = item.mediaMetadata.artist?.toString().orEmpty()
        if (title.isBlank() || artist.isBlank() || artist == "Unknown artist") {
            skip(item, "No artist name to search with.")
            return
        }
        android.util.Log.i("FlacTransfer", "Song chosen: " + title + " - " + artist + " (" + scheme + ")")
        attempted = item
        idleClose?.cancel()
        job = scope.launch {
            // A song skipped within this moment is never searched: tapping through several songs
            // sends one search, for the one that stays.
            delay(SEARCH_SETTLE_MS)
            var requestClient: PeerFlacClient? = client
            requestLock.withLock {
                idleClose?.cancel()
                try { upgrade(item, title, artist) { requestClient = it } }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) {
                    android.util.Log.i("FlacTransfer", "Upgrade failed: " + e.javaClass.simpleName + ": " + e.message)
                    if (player.currentMediaItem == item) store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, if (e is FlacSignInException) {
                        "Check your Soulseek account in Settings → Addons."
                    } else if (e is FlacTimeoutException) {
                        "${e.operation} timed out."
                    } else "FLAC connection unavailable.")
                } finally {
                    if (requestClient != null && client !== requestClient && !detachedSessions.remove(requestClient)) {
                        withContext(NonCancellable + Dispatchers.IO) { requestClient?.close() }
                    }
                    idleClose?.cancel()
                    idleClose = scope.launch {
                        // A short one-shot grace period avoids login churn during rapid song changes.
                        delay(30000)
                        requestLock.withLock {
                            if (client !== requestClient) return@withLock
                            val oldClient = client
                            client = null
                            clientUser = null
                            withContext(Dispatchers.IO) { oldClient?.close() }
                        }
                    }
                }
            }
        }
    }

    private suspend fun upgrade(item: MediaItem, title: String, artist: String,
        onSession: (PeerFlacClient) -> Unit) {
        val librarySong = withContext(Dispatchers.IO) { item.mediaId.toLongOrNull()?.let { app.musicRepository.getSongById(it) } }
        if (librarySong == null || librarySong.isLocalImport || librarySong.addonId != null) {
            skip(item, when {
                librarySong == null -> "The song isn't in the library or the play queue."
                librarySong.addonId != null -> "This song already plays from an addon."
                else -> "Songs from this phone aren't upgraded."
            })
            return
        }
        val youtube = librarySong.youtubeVideoId != null
        // Data Saver plays a Telegram song from YouTube: that isn't the song's own FLAC.
        val playsFromYouTube = item.localConfiguration?.uri?.scheme in listOf("http", "https", YouTubeAudioCache.CACHED_SCHEME, SabrSessions.SCHEME)
        if (librarySong.sourceMime?.contains("flac", ignoreCase = true) == true && !playsFromYouTube) {
            store.status(item.mediaId, FlacUpgradeStage.LOSSLESS, "Already playing FLAC.")
            return
        }
        // Read the player's duration now, after stream preparation, rather than capturing
        // zero from the transition event. A later READY event can retry if still unknown.
        val durationMs = flacRecordingDuration(player.duration, librarySong.durationSeconds) ?: run {
            if (attempted === item) attempted = null
            android.util.Log.i("FlacTransfer", "Upgrade waiting for recording duration")
            return
        }
        val target = FlacTarget(title, artist, librarySong.album, durationMs)
        val cacheToken = withContext(Dispatchers.IO) { app.flacCache.token() }
        // A FLAC kept from an earlier upgrade plays first: it needs no internet.
        // Kept FLACs still play while External Addons is on: they need no Soulseek.
        val cached = if (!store.preferences.value.enabled || !youtube) null else withContext(NonCancellable + Dispatchers.IO) {
            app.flacCache.acquire(item.mediaId, target) {
                app.workScope.launch(Dispatchers.IO) { app.musicRepository.enforceCacheLimit() }
            }
        }
        if (cached != null) {
            var switched = false
            try {
                currentCoroutineContext().ensureActive()
                if (player.currentMediaItem != item) throw CancellationException()
                cachedKey = cached.key
                switchToFlac(item, cached.buffer, cached.header)
                switched = true
                app.workScope.launch(Dispatchers.IO) { app.musicRepository.enforceCacheLimit(item.mediaId.toLongOrNull()) }
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { fallback(); throw e }
            finally {
                if (!switched) withContext(NonCancellable + Dispatchers.IO) { cached.buffer.deleteWhenUnused() }
            }
            return
        }
        // Then the addons, in the user's order, for the kinds of songs chosen in Settings > Addons;
        // Soulseek is asked only when none has the song.
        val addonsHere = addonsOn && (if (youtube) app.addons.upgradeYouTube.value else app.addons.upgradeTelegram.value)
        addonsWaitForWifi = false
        if (addonsHere && !librarySong.isExplicitDownload && tryAddons(item, librarySong)) return
        if (!soulseekOn) {
            skip(item, if (com.abn3li.telemusic.data.settings.OfflineMode.on) "Offline Mode is on."
                else if (addonsHere && addonsWaitForWifi) "On mobile data: addon copies download on Wi-Fi."
                else if (addonsHere) "None of your addons has this song."
                else if (addonsOn) "Addons don't look for better copies of ${if (youtube) "YouTube" else "Telegram"} songs."
                else "Automatic upgrade is off.")
            return
        }
        // Telegram must play its own file, including when that file is cached locally.
        if (!youtube) {
            skip(item, if (addonsHere) "None of your addons has this song, and Soulseek only upgrades YouTube songs."
                else "Only YouTube songs are upgraded (this one is from Telegram).")
            return
        }
        if (com.abn3li.telemusic.data.settings.OfflineMode.on) {
            skip(item, "Offline Mode is on.")
            return
        }
        if (com.abn3li.telemusic.data.settings.DataSaver.active()) {
            skip(item, "Data Saver is on: better copies download on Wi-Fi.")
            return
        }
        val credentials = store.credentials() ?: run {
            skip(item, "Soulseek account unavailable. Check Settings → Addons.")
            return
        }
        // A saved YouTube original may use a local URI. Reuse its cached upgrade, but
        // do not start a network search for a locally saved file.
        if (item.localConfiguration?.uri?.scheme !in listOf("http", "https", YouTubeAudioCache.CACHED_SCHEME, SabrSessions.SCHEME)) {
            skip(item, "This saved copy has no cached FLAC, and saved songs aren't searched.")
            return
        }
        android.util.Log.i("FlacTransfer", "Starting recording search; durationMs=$durationMs")
        store.status(item.mediaId, FlacUpgradeStage.SEARCHING, "Looking for the same recording in FLAC.")
        val session = withContext(Dispatchers.IO) {
            client?.takeIf { it.isConnected } ?: run {
                client?.close()
                client = null
                clientUser = null
                val wait = nextLoginAt - System.currentTimeMillis()
                if (wait > SKIPPED_LOGIN_WAIT_MS) throw IllegalStateException("Connection cooling down")
                if (wait > 0) delay(wait)
                nextLoginAt = System.currentTimeMillis() + 30000
                PeerFlacClient(credentials.first, credentials.second).also { connecting ->
                    try { connecting.connect() }
                    catch (e: Exception) {
                        connecting.close()
                        // Skipped while signing in, which isn't a failed sign-in: the next song
                        // signs in a moment later instead of going without for 30 seconds.
                        if (e is CancellationException) nextLoginAt = System.currentTimeMillis() + SKIPPED_LOGIN_WAIT_MS
                        throw e
                    }
                    nextLoginAt = 0L
                    client = connecting
                    clientUser = credentials.first
                }
            }
        }
        onSession(session)
        val candidates = withContext(Dispatchers.IO) { session.search(target) }
        if (candidates.isEmpty()) {
            android.util.Log.i("FlacTransfer", "No FLAC match: " + session.lastSearchSummary)
            store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, session.lastSearchSummary)
            return
        }
        val directory = File(app.cacheDir, "quality_streams").apply { mkdirs() }
        val ready = try {
            awaitReadyFlacBuffer(session, target, directory, position = {
                if (player.currentMediaItem != item) throw CancellationException()
                player.currentPosition
            }, report = { stage, detail, transfer -> store.status(item.mediaId, stage, detail, transfer) })
        } catch (e: FlacPeerException) {
            store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, e.reason)
            return
        }
        var switched = false
        try {
            if (player.currentMediaItem != item) throw CancellationException()
            ready.buffer.checkFailure()
            switchToFlac(item, ready.buffer, ready.header)
            switched = true
            session.stopSearch()
            // Only the winning transfer remains; completion needs no further polling.
            withContext(Dispatchers.IO) { session.awaitFinished(ready.candidate.user) }
            // Saving a completed upgrade must never turn successful playback into a failure.
            withContext(Dispatchers.IO) {
                try {
                    if (app.flacCache.store(item.mediaId, target, ready.candidate.filename, ready.buffer, cacheToken)) {
                        app.musicRepository.enforceCacheLimit(item.mediaId.toLongOrNull())
                    }
                } catch (e: CancellationException) { throw e }
                catch (_: Exception) { android.util.Log.w("FlacCache", "Completed upgrade could not be cached") }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val reason = if (e is FlacPeerException) e.reason else "FLAC transfer interrupted"
            if (!fallback(reason)) store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, reason)
        } finally {
            if (!switched) withContext(NonCancellable + Dispatchers.IO) {
                session.discardTransfer(ready.candidate.user)
                ready.file.delete()
            }
        }
    }

    // The last song's addon copy wasn't looked for because the phone is on mobile data.
    private var addonsWaitForWifi = false

    private fun onMeteredNetwork(): Boolean = runCatching {
        app.getSystemService(android.net.ConnectivityManager::class.java).isActiveNetworkMetered
    }.getOrDefault(false)

    /** Asks the addons for this recording and switches to the first copy found. True when it switched. */
    private suspend fun tryAddons(item: MediaItem, song: com.abn3li.telemusic.data.local.SongEntity): Boolean {
        // A copy downloaded on an earlier play switches in at once, without internet.
        val saved = withContext(Dispatchers.IO) { app.addons.copies.saved(item.mediaId) }
        if (saved != null) android.util.Log.i("FlacTransfer", "Using the addon copy saved on the phone")
        // Clear Cache leaves the copy this song uses alone, while it downloads or plays.
        fun release() { if (app.addons.copies.inUse == item.mediaId) app.addons.copies.inUse = null }
        if (saved != null) app.addons.copies.inUse = item.mediaId
        // A new copy (tens of MB) is only downloaded on Wi-Fi; on mobile data the song plays as it is.
        addonsWaitForWifi = saved == null && (com.abn3li.telemusic.data.settings.OfflineMode.on || onMeteredNetwork() || com.abn3li.telemusic.data.settings.DataSaver.active())
        if (addonsWaitForWifi) return false
        val (file, info) = if (saved != null) saved.file to saved.info else {
            store.status(item.mediaId, FlacUpgradeStage.SEARCHING, "Looking for this song in your addons.")
            val isrc = if (app.addons.wantsIsrc()) app.musicRepository.isrcOf(song) else song.isrc
            currentCoroutineContext().ensureActive()
            val copy = app.addons.findCopy(song, isrc) ?: return false
            if (player.currentMediaItem != item) throw CancellationException()
            val stream = copy.stream
            // A stream in pieces can't be saved whole; Soulseek is asked instead.
            if (stream.hls) return false
            app.addons.copies.inUse = item.mediaId
            val info = AddonCopyInfo(copy.addon.manifest.name, stream.lossless,
                listOfNotNull(stream.format?.uppercase(), stream.quality,
                    if (stream.bitDepth != null && stream.sampleRate != null) "${stream.bitDepth}-bit / ${if (stream.sampleRate % 1000 == 0) stream.sampleRate / 1000 else stream.sampleRate / 1000.0} kHz" else null)
                    .distinct().joinToString(" · ").ifBlank { null })
            // The original keeps playing while the whole copy downloads; it switches in only
            // once it's on the phone, so playback never waits on the network.
            store.status(item.mediaId, FlacUpgradeStage.BUFFERING, "Downloading ${info.name}'s copy.", addon = info)
            android.util.Log.i("FlacTransfer", "Downloading an addon copy (none saved on the phone)")
            // A FLAC switches in as soon as enough of it is ahead of the playing position, the
            // way Soulseek's does; other files wait until they're whole.
            var live = false
            var lastCheck = 0L
            var otherLength = false
            val file = runCatching {
                app.addons.copies.download(item.mediaId, stream.url, stream.format, info, dash = stream.dash) { buffer ->
                    if (live) return@download
                    val now = System.nanoTime()
                    if (!buffer.complete && now - lastCheck < READY_CHECK_NS) return@download
                    lastCheck = now
                    if (!buffer.complete && !buffer.seekIndex.isReady) return@download
                    withContext(Dispatchers.Main.immediate) {
                        if (player.currentMediaItem != item) throw CancellationException()
                        if (!buffer.complete && buffer.seekIndex.bufferedUntilMs < player.currentPosition + ADDON_AHEAD_MS) return@withContext
                        val header = withContext(Dispatchers.IO) { runCatching { readFlacHeader(buffer.prefix()) }.getOrNull() }
                            ?: return@withContext
                        // Another version (a live take, an album edit) never switches in mid-song.
                        val playing = player.duration
                        if (playing > 0 && header.durationMs > 0 && kotlin.math.abs(header.durationMs - playing) > ADDON_LENGTH_SLACK_MS) {
                            otherLength = true
                            throw IllegalStateException("Different length")
                        }
                        android.util.Log.i("FlacTransfer", "Switching to an addon FLAC while it downloads")
                        switchToFlac(item, buffer, header)
                        val lossless = info.copy(lossless = true)
                        addonUri = player.currentMediaItem?.localConfiguration?.uri?.toString()
                        addonInfo = lossless
                        store.status(item.mediaId, FlacUpgradeStage.PREPARING, "Switching to ${info.name}'s copy.", addon = lossless)
                        live = true
                    }
                }
            }.getOrElse { e -> if (e is CancellationException) { release(); throw e }; null }
            if (file != null) {
                android.util.Log.i("FlacTransfer", "Addon copy saved on the phone")
                app.musicRepository.cacheChanged()
            }
            if (live) {
                // Playing from it already; a failed download ends that playback through fallback.
                if (file != null) app.workScope.launch(Dispatchers.IO) { app.musicRepository.enforceCacheLimit(item.mediaId.toLongOrNull()) }
                return true
            }
            if (file == null) {
                release()
                item.mediaId.toLongOrNull()?.let(app.addons::forgetMatch)
                // Another version isn't downloaded again on the next play.
                if (otherLength) item.mediaId.toLongOrNull()?.let(app.addons::markMiss)
                android.util.Log.i("FlacTransfer", if (otherLength) "Addon copy has a different length" else "Addon copy couldn't be downloaded")
                // Soulseek still gets its turn when it can take this song.
                if (soulseekOn && song.youtubeVideoId != null) return false
                store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE,
                    if (otherLength) "${info.name}'s copy is a different length." else "${info.name}'s copy couldn't be downloaded.", addon = info)
                return true
            }
            app.workScope.launch(Dispatchers.IO) { app.musicRepository.enforceCacheLimit(item.mediaId.toLongOrNull()) }
            file to info.copy(lossless = info.lossless || file.extension == "flac" || file.extension == "wav")
        }
        currentCoroutineContext().ensureActive()
        if (player.currentMediaItem != item) { release(); throw CancellationException() }
        // A whole file (or one saved earlier) is checked for length here; a FLAC that played while
        // it arrived was checked before it switched.
        val copyMs = withContext(Dispatchers.IO) { durationOf(file) }
        val playingMs = player.duration
        if (copyMs > 0 && playingMs > 0 && kotlin.math.abs(copyMs - playingMs) > ADDON_LENGTH_SLACK_MS) {
            android.util.Log.i("FlacTransfer", "Addon copy has a different length")
            release()
            withContext(Dispatchers.IO) { app.addons.copies.remove(item.mediaId) }
            item.mediaId.toLongOrNull()?.let { app.addons.forgetMatch(it); app.addons.markMiss(it) }
            app.musicRepository.cacheChanged()
            if (soulseekOn && song.youtubeVideoId != null) return false
            store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, "${info.name}'s copy is a different length.", addon = info)
            return true
        }
        val uri = Uri.fromFile(file)
        original = item
        addonUri = uri.toString()
        addonInfo = info
        android.util.Log.i("FlacTransfer", "Switching to an addon copy")
        changingSource = true
        try {
            val position = player.currentPosition
            val playing = player.playWhenReady
            player.setMediaItem(item.buildUpon().setUri(uri).setMimeType(null).build(), position)
            player.prepare()
            player.playWhenReady = playing
        } finally { changingSource = false }
        store.status(item.mediaId, FlacUpgradeStage.PREPARING, "Switching to ${info.name}'s copy.", addon = info)
        prepareTimeout?.cancel()
        val key = uri.toString()
        prepareTimeout = scope.launch {
            delay(ADDON_PREPARE_MS)
            if (addonUri == key && player.playbackState != androidx.media3.common.Player.STATE_READY) {
                fallback("${info.name}'s copy didn't start in time.")
            }
        }
        return true
    }

    /** The audio file's length in ms, or 0 when it can't be read. */
    private fun durationOf(file: java.io.File): Long {
        val retriever = android.media.MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) { 0L } finally { runCatching { retriever.release() } }
    }

    private fun switchToFlac(item: MediaItem, buffer: FlacStreamBuffer, header: FlacHeader) {
        val transfer = FlacTransferInfo(buffer.totalSize, buffer.transferProgress,
            header.sampleRate, header.bitDepth, header.channels)
        val key = UUID.randomUUID().toString()
        FlacStreamRegistry.streams[key] = buffer
        original = item
        streamKey = key
        file = buffer.file
        activeHeader = header
        changingSource = true
        try {
            val position = player.currentPosition
            val playing = player.playWhenReady
            player.setMediaItem(item.buildUpon().setUri(Uri.parse("quality://stream/$key"))
                .setMimeType(MimeTypes.AUDIO_FLAC).build(), position)
            player.prepare()
            player.playWhenReady = playing
        } finally { changingSource = false }
        store.status(item.mediaId, FlacUpgradeStage.PREPARING,
            "Preparing FLAC playback at the current position.", transfer)
        prepareTimeout?.cancel()
        prepareTimeout = scope.launch {
            delay(5000)
            if (streamKey == key && player.playbackState != androidx.media3.common.Player.STATE_READY) {
                fallback("FLAC playback preparation timed out.")
            }
        }
    }

    fun onReady() {
        // The initial transition can have no duration. Retry that deferred attempt once
        // the player has prepared; completed searches remain guarded by attempted.
        if (original == null) onPlayerEvent()
        val info = addonInfo
        if (original != null && info != null && upgradedUri(player.currentMediaItem?.localConfiguration?.uri)) {
            prepareTimeout?.cancel()
            prepareTimeout = null
            // A FLAC still arriving can be saved with Download, the same as Soulseek's.
            streamKey?.let { FlacStreamRegistry.streams[it] }?.let { store.playingFlac(player.currentMediaItem?.mediaId, activeHeader, it) }
            store.status(player.currentMediaItem?.mediaId, FlacUpgradeStage.LOSSLESS,
                "Playing ${info.name}'s copy of this song.", addon = info)
            return
        }
        if (original != null && player.currentMediaItem?.localConfiguration?.uri?.scheme == "quality") {
            prepareTimeout?.cancel()
            prepareTimeout = null
            android.util.Log.i("FlacTransfer", "FLAC playback ready")
            store.playingFlac(player.currentMediaItem?.mediaId, activeHeader,
                streamKey?.let { FlacStreamRegistry.streams[it] })
            val buffer = streamKey?.let { FlacStreamRegistry.streams[it] }
            val header = activeHeader
            val transfer = if (buffer != null && header != null) FlacTransferInfo(buffer.totalSize,
                buffer.transferProgress, header.sampleRate, header.bitDepth, header.channels) else null
            store.status(player.currentMediaItem?.mediaId, FlacUpgradeStage.LOSSLESS, "Quality upgraded successfully.", transfer)
        }
    }

    /** A stalled transfer or seek beyond received bytes restores normal playback at the same time. */
    fun fallback(reason: String = "FLAC playback or transfer became unavailable."): Boolean {
        val item = original ?: return false
        cachedKey?.let { key -> app.workScope.launch(Dispatchers.IO) { app.flacCache.invalidate(key) } }
        // A copy that wouldn't play is looked for again next time.
        if (addonUri != null) {
            item.mediaId.toLongOrNull()?.let(app.addons::forgetMatch)
            app.workScope.launch(Dispatchers.IO) { app.addons.copies.remove(item.mediaId) }
        }
        original = null
        changingSource = true
        try {
            val position = player.currentPosition
            val playing = player.playWhenReady
            player.setMediaItem(item, position)
            player.prepare()
            player.playWhenReady = playing
        } finally { changingSource = false }
        stopRequest()
        clearStream()
        store.status(item.mediaId, FlacUpgradeStage.UNAVAILABLE, reason)
        return true
    }

    private fun stopRequest() {
        client?.stopSearch()
        val buffer = streamKey?.let { FlacStreamRegistry.streams[it] }
        if (buffer?.shouldFinishDownload == true) {
            // Download owns the ongoing transfer after playback leaves it. The old request
            // closes its session on completion; a new song gets an independent session.
            val session = client
            if (session != null) {
                detachedSessions.add(session)
                app.workScope.launch(Dispatchers.IO) {
                    try { session.awaitFinished() }
                    catch (_: Exception) { buffer.fail("FLAC download interrupted") }
                    finally { session.close() }
                }
            }
            job?.cancel()
            job = null
            client = null
            clientUser = null
            return
        }
        job?.cancel()
        job = null
        client?.cancelTransfer()
    }

    private fun clearStream() {
        prepareTimeout?.cancel()
        prepareTimeout = null
        store.playingFlac(null)
        store.resetStatus(player.currentMediaItem?.mediaId)
        val buffer = streamKey?.let { FlacStreamRegistry.streams.remove(it) }
        if (buffer?.shouldFinishDownload != true) buffer?.fail("Stream replaced")
        streamKey = null
        val oldFile = file
        file = null
        activeHeader = null
        cachedKey = null
        if (addonUri != null) app.addons.copies.inUse = null
        addonUri = null
        addonInfo = null
        app.workScope.launch(Dispatchers.IO) {
            if (buffer != null) buffer.deleteWhenUnused() else oldFile?.delete()
            app.musicRepository.enforceCacheLimit()
        }
    }

    private companion object {
        const val SEARCH_SETTLE_MS = 400L
        // Between a sign-in cut short by a skip and the next one.
        const val SKIPPED_LOGIN_WAIT_MS = 2_000L
        const val ADDON_PREPARE_MS = 10_000L
        // How much of an addon's FLAC must be ahead of the playing position before it switches in.
        const val ADDON_AHEAD_MS = 15_000L
        const val READY_CHECK_NS = 250_000_000L
        const val ADDON_LENGTH_SLACK_MS = 3_000L
    }

    fun close() {
        stopRequest()
        idleClose?.cancel()
        client?.close()
        clearStream()
    }
}
