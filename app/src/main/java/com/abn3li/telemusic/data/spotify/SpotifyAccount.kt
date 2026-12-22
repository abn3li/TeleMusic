package com.abn3li.telemusic.data.spotify

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import com.abn3li.telemusic.ui.message.AppMessages

/** One Spotify track, from your account or from a public link. */
data class SpotifyTrack(val id: String, val title: String, val artists: String, val durationMs: Long, val album: String? = null)

/** A playlist in your Spotify library. */
data class SpotifyPlaylist(val id: String, val name: String, val imageUrl: String?, val total: Int, val owner: String?)

/** What Home and the Spotify page show: Liked Songs count plus your playlists. */
data class SpotifyLibrary(
    val loading: Boolean = false,
    val loaded: Boolean = false,
    val likedTotal: Int? = null,
    val playlists: List<SpotifyPlaylist> = emptyList(),
    val error: String? = null
)

class SpotifyException(message: String, val code: Int = 0) : Exception(message)

/**
 * Your Spotify account, read-only - Liked Songs and playlists. Two ways in:
 * - signing in to Spotify itself, inside the app ([SpotifyWebSession]): works for free accounts
 *   and needs nothing set up;
 * - your own Spotify developer app (its Client ID), using the phone-app flow (PKCE): no secret is
 *   stored or needed.
 * Everything is kept encrypted on the phone and refreshed only when a request needs it; nothing
 * here runs in the background.
 */
class SpotifyAccount(context: Context, private val scope: CoroutineScope) {
    private val appContext = context.applicationContext
    // Opened the first time Spotify is actually used, not at app start - setting up the
    // encrypted store costs ~100 ms of CPU, which every launch would pay for nothing.
    private val prefs by lazy {
        EncryptedSharedPreferences.create(
            appContext, "spotify_account",
            MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }
    private val http = com.abn3li.telemusic.data.network.AppHttp.client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val tokenLock = Mutex()
    private val web by lazy { SpotifyWebSession(prefs, http) }
    /** Signed in to Spotify itself rather than through a developer app. */
    val usesWebSignIn: Boolean get() = web.cookie != null
    // Synchronous account changes and asynchronous responses share this monitor.
    private var accountGeneration = 0L
    private fun checkSession(expected: Long) {
        if (accountGeneration != expected) throw CancellationException("Spotify account changed")
    }

    /** Display name while signed in, else null. */
    private val _accountName by lazy { MutableStateFlow(if (prefs.contains(KEY_REFRESH) || web.cookie != null) prefs.getString(KEY_NAME, "Spotify") else null) }
    val accountName: StateFlow<String?> get() = _accountName

    private val _library = MutableStateFlow(SpotifyLibrary())
    val library: StateFlow<SpotifyLibrary> = _library

    // Set when a sign-in finished, so Settings opens the Spotify library straight away.
    private val _openLibrary = MutableStateFlow(false)
    val openLibraryRequest: StateFlow<Boolean> = _openLibrary
    fun requestOpenLibrary() { _openLibrary.value = true }
    fun consumeOpenLibrary() { _openLibrary.value = false }

    var clientId: String
        get() = prefs.getString(KEY_CLIENT_ID, "").orEmpty()
        set(value) = prefs.edit().putString(KEY_CLIENT_ID, value.trim()).apply()

    val isConnected: Boolean get() = _accountName.value != null

    // ---- Sign-in ----

    /** Opens Spotify's login page in the browser. False when there's no Client ID yet. */
    @Synchronized fun startSignIn(context: Context): Boolean {
        val id = clientId
        if (id.isBlank()) return false
        val verifier = randomUrlSafe(64)
        val state = randomUrlSafe(16)
        accountGeneration++
        _library.value = SpotifyLibrary()
        prefs.edit().putString(KEY_VERIFIER, verifier).putString(KEY_STATE, state).apply()
        val challenge = base64Url(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val uri = Uri.parse("https://accounts.spotify.com/authorize").buildUpon()
            .appendQueryParameter("client_id", id)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("redirect_uri", REDIRECT_URI)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("scope", SCOPES)
            .appendQueryParameter("state", state)
            .build()
        context.startActivity(Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        return true
    }

    /** Spotify sent the browser back to telemusic://spotify: finish signing in, then say so. */
    fun completeSignIn(redirect: Uri) {
        val generation = synchronized(this) { accountGeneration }
        scope.launch {
            val message = try {
                val error = redirect.getQueryParameter("error")
                if (error != null) throw SpotifyException(if (error == "access_denied") "Spotify sign-in was cancelled" else "Spotify said: $error")
                val code = redirect.getQueryParameter("code") ?: throw SpotifyException("Spotify didn't return a sign-in code")
                val verifier = synchronized(this@SpotifyAccount) {
                    checkSession(generation)
                    val expectedState = prefs.getString(KEY_STATE, null)
                        ?: throw SpotifyException("Sign-in expired - try again")
                    if (redirect.getQueryParameter("state") != expectedState) throw SpotifyException("Sign-in expired - try again")
                    prefs.getString(KEY_VERIFIER, null) ?: throw SpotifyException("Sign-in expired - try again")
                }
                val tokens = postToken(
                    FormBody.Builder()
                        .add("grant_type", "authorization_code")
                        .add("code", code)
                        .add("redirect_uri", REDIRECT_URI)
                        .add("client_id", clientId)
                        .add("code_verifier", verifier)
                        .build()
                )
                val signedInGeneration = synchronized(this@SpotifyAccount) {
                    checkSession(generation)
                    accountGeneration++
                    // A new authorization must never inherit another account's refresh token.
                    prefs.edit().remove(KEY_REFRESH).putString(KEY_NAME, "Spotify").apply()
                    saveTokens(tokens, accountGeneration)
                    prefs.edit().remove(KEY_VERIFIER).remove(KEY_STATE).apply()
                    _library.value = SpotifyLibrary()
                    _accountName.value = "Spotify"
                    accountGeneration
                }
                val me = getJson("https://api.spotify.com/v1/me", signedInGeneration)
                val name = me.optString("display_name").ifBlank { me.optString("id").ifBlank { "Spotify" } }
                synchronized(this@SpotifyAccount) {
                    checkSession(signedInGeneration)
                    prefs.edit().putString(KEY_NAME, name).apply()
                    _accountName.value = name
                }
                "Connected to Spotify as $name"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Spotify sign-in failed", e)
                e.message ?: "Spotify sign-in failed"
            }
            withContext(Dispatchers.Main) { AppMessages.show(appContext, message, long = true) }
        }
    }

    /** Signs in with the cookie Spotify's own login page set ([spDc]): returns the account's name
     * once Spotify has accepted it, or throws with what went wrong. */
    suspend fun signInWithWebCookie(spDc: String): String {
        val generation = synchronized(this) {
            accountGeneration++
            // One account at a time: a developer-app sign-in gives way to this one.
            prefs.edit().remove(KEY_ACCESS).remove(KEY_EXPIRES).remove(KEY_REFRESH).apply()
            web.cookie = spDc
            _library.value = SpotifyLibrary()
            accountGeneration
        }
        try {
            web.accessToken(forceRefresh = true)
            val name = web.displayName() ?: "Spotify"
            synchronized(this) {
                checkSession(generation)
                prefs.edit().putString(KEY_NAME, name).apply()
                _accountName.value = name
            }
            return name
        } catch (e: Exception) {
            if (e !is CancellationException) Log.w(TAG, "Spotify web sign-in failed", e)
            synchronized(this) {
                if (generation == accountGeneration) { web.clear(); _accountName.value = null }
            }
            throw e
        }
    }

    @Synchronized fun signOut() {
        accountGeneration++
        if (web.cookie != null) {
            web.clear()
            forgetWebCookies()
        }
        prefs.edit().remove(KEY_ACCESS).remove(KEY_EXPIRES).remove(KEY_REFRESH).remove(KEY_NAME)
            .remove(KEY_VERIFIER).remove(KEY_STATE).apply()
        _accountName.value = null
        _library.value = SpotifyLibrary()
    }

    // ---- Library ----

    /** Loads Liked Songs' count and your playlists - once per app run unless [force]. */
    @Synchronized fun loadLibrary(force: Boolean = false) {
        val current = _library.value
        if (!isConnected || current.loading || (current.loaded && !force)) return
        _library.update { it.copy(loading = true, error = null) }
        val generation = accountGeneration
        scope.launch {
            try {
                if (usesWebSignIn) {
                    val loaded = webCall(generation) { webLibrary() }
                    synchronized(this@SpotifyAccount) {
                        checkSession(generation)
                        _library.value = loaded
                    }
                    // The library list doesn't say how many songs a playlist has; each is asked
                    // after the list shows, and the counts fill in together.
                    val counts = runCatching { webCall(generation) { webPlaylistCounts(loaded.playlists) } }.getOrNull().orEmpty()
                    if (counts.isNotEmpty()) synchronized(this@SpotifyAccount) {
                        if (generation == accountGeneration) _library.update { library ->
                            library.copy(playlists = library.playlists.map { p -> counts[p.id]?.let { p.copy(total = it) } ?: p })
                        }
                    }
                    return@launch
                }
                val liked = getJson("https://api.spotify.com/v1/me/tracks?limit=1", generation).optInt("total")
                val playlists = mutableListOf<SpotifyPlaylist>()
                var url: String? = "https://api.spotify.com/v1/me/playlists?limit=50"
                while (url != null) {
                    val page = getJson(url, generation)
                    val items = page.optJSONArray("items")
                    for (i in 0 until (items?.length() ?: 0)) {
                        val p = items!!.optJSONObject(i) ?: continue
                        val id = p.optString("id")
                        if (id.isBlank()) continue
                        val counts = p.optJSONObject("tracks") ?: p.optJSONObject("items")
                        playlists += SpotifyPlaylist(
                            id = id,
                            name = p.optString("name").ifBlank { "Playlist" },
                            imageUrl = p.optJSONArray("images")?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() },
                            total = counts?.optInt("total") ?: 0,
                            owner = p.optJSONObject("owner")?.optString("display_name")?.takeIf { it.isNotBlank() }
                        )
                    }
                    url = page.optString("next").takeIf { it.isNotBlank() && it != "null" }
                }
                synchronized(this@SpotifyAccount) {
                    checkSession(generation)
                    _library.value = SpotifyLibrary(loaded = true, likedTotal = liked, playlists = playlists)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Loading Spotify library failed", e)
                synchronized(this@SpotifyAccount) {
                    if (generation == accountGeneration)
                        _library.value = SpotifyLibrary(loaded = false, error = e.message ?: "Couldn't reach Spotify")
                }
            }
        }
    }

    /** Every song in your Liked Songs, newest first. */
    suspend fun likedTracks(): List<SpotifyTrack> =
        if (usesWebSignIn) webCall { webLikedTracks() }
        else pagedTracks("https://api.spotify.com/v1/me/tracks?limit=50")

    /** Every song in a playlist, in the playlist's order. Spotify is replacing the old
     * /playlists/{id}/tracks address with /playlists/{id}/items and refuses newer developer apps
     * on the old one - so the new one is asked first, the old one only if that isn't available. */
    suspend fun playlistTracks(playlistId: String): List<SpotifyTrack> {
        if (usesWebSignIn) return webCall { webPlaylistTracks(playlistId) }
        val first = try {
            return pagedTracks("https://api.spotify.com/v1/playlists/$playlistId/items?limit=100&additional_types=track")
        } catch (e: SpotifyException) {
            if (e.code != 403 && e.code != 404) throw e
            Log.w(TAG, "playlist $playlistId /items refused (${e.code}): ${e.message}")
            e
        }
        return try {
            pagedTracks("https://api.spotify.com/v1/playlists/$playlistId/tracks?limit=100&additional_types=track")
        } catch (e: SpotifyException) {
            Log.w(TAG, "playlist $playlistId /tracks refused (${e.code}): ${e.message}")
            // Both refused: say what Spotify said rather than guess.
            throw if (e.code == 403 || e.code == 404) SpotifyException("Spotify won't share this playlist's songs: ${first.message}", e.code) else e
        }
    }

    private suspend fun pagedTracks(firstUrl: String): List<SpotifyTrack> {
        val generation = synchronized(this) { accountGeneration }
        val tracks = mutableListOf<SpotifyTrack>()
        var url: String? = firstUrl
        while (url != null) {
            val page = getJson(url, generation)
            val items = page.optJSONArray("items")
            for (i in 0 until (items?.length() ?: 0)) {
                // "track" in the old reply format, "item" in the new one.
                val entry = items!!.optJSONObject(i) ?: continue
                val t = entry.optJSONObject("track") ?: entry.optJSONObject("item") ?: continue
                if (t.optString("type", "track") != "track" || t.optBoolean("is_local")) continue
                val title = t.optString("name")
                if (title.isBlank()) continue
                val artists = t.optJSONArray("artists")?.let { a ->
                    (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
                }.orEmpty().joinToString(", ")
                val album = t.optJSONObject("album")?.optString("name")?.takeIf { it.isNotBlank() }
                tracks += SpotifyTrack(t.optString("id"), title, artists, t.optLong("duration_ms"), album)
            }
            url = page.optString("next").takeIf { it.isNotBlank() && it != "null" }
        }
        return tracks
    }

    // ---- Signed in to Spotify itself ----

    /** Runs a request on the web sign-in; a sign-in Spotify no longer accepts signs out, so the
     * app asks to sign in again instead of failing every time. */
    private suspend fun <T> webCall(generation: Long = synchronized(this) { accountGeneration }, block: suspend () -> T): T {
        val result = try {
            block()
        } catch (e: SpotifyException) {
            if (e.code == 401) synchronized(this) { if (generation == accountGeneration) signOut() }
            throw if (e.code == 401) SpotifyException("Spotify sign-in expired - sign in again in Settings", 401) else e
        }
        synchronized(this) { checkSession(generation) }
        return result
    }

    private suspend fun webLibrary(): SpotifyLibrary {
        val liked = web.query(SpotifyWebSession.OP_LIKED, """{"offset":0,"limit":1}""")
            .path("data", "me", "library", "tracks")?.optInt("totalCount")
        val playlists = mutableListOf<SpotifyPlaylist>()
        var offset = 0
        while (offset < MAX_WEB_ITEMS) {
            val library = web.query(
                SpotifyWebSession.OP_PLAYLISTS,
                """{"filters":["Playlists"],"order":null,"textFilter":null,"features":[],"limit":50,"offset":$offset,""" +
                    """"flatten":true,"expandedFolders":[],"folderUri":null,"includeFoldersWhenFlattening":false}"""
            ).path("data", "me", "libraryV3") ?: break
            val items = library.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val wrapper = items.optJSONObject(i)?.optJSONObject("item") ?: continue
                if (wrapper.optString("__typename") != "PlaylistResponseWrapper") continue
                val data = wrapper.optJSONObject("data") ?: continue
                val id = data.optString("uri").removePrefix("spotify:playlist:").takeIf { it.isNotBlank() } ?: continue
                playlists += SpotifyPlaylist(
                    id = id,
                    name = data.optString("name").ifBlank { "Playlist" },
                    imageUrl = data.optJSONObject("images")?.optJSONArray("items")?.optJSONObject(0)
                        ?.optJSONArray("sources")?.optJSONObject(0)?.optString("url")?.takeIf { it.isNotBlank() },
                    total = data.optJSONObject("content")?.optInt("totalCount") ?: 0,
                    owner = data.path("ownerV2", "data")?.optString("name")?.takeIf { it.isNotBlank() }
                )
            }
            offset += items.length()
            if (items.length() == 0 || offset >= library.optInt("totalCount", 0)) break
        }
        return SpotifyLibrary(loaded = true, likedTotal = liked, playlists = playlists)
    }

    /** Song counts for [playlists] that don't have one yet, a few requests at a time. */
    private suspend fun webPlaylistCounts(playlists: List<SpotifyPlaylist>): Map<String, Int> = coroutineScope {
        val gate = Semaphore(4)
        playlists.filter { it.total == 0 }.map { playlist ->
            async {
                gate.withPermit {
                    runCatching {
                        web.query(
                            SpotifyWebSession.OP_PLAYLIST,
                            """{"uri":"spotify:playlist:${playlist.id}","offset":0,"limit":1,"enableWatchFeedEntrypoint":false}"""
                        ).path("data", "playlistV2", "content")?.optInt("totalCount")
                    }.getOrNull()?.let { playlist.id to it }
                }
            }
        }.awaitAll().filterNotNull().toMap()
    }

    private suspend fun webLikedTracks(): List<SpotifyTrack> {
        val tracks = mutableListOf<SpotifyTrack>()
        var offset = 0
        while (offset < MAX_WEB_ITEMS) {
            val page = web.query(SpotifyWebSession.OP_LIKED, """{"offset":$offset,"limit":50}""")
                .path("data", "me", "library", "tracks") ?: break
            val items = page.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val track = items.optJSONObject(i)?.optJSONObject("track") ?: continue
                webTrack(track.optJSONObject("data") ?: track, track.optString("_uri"))?.let(tracks::add)
            }
            offset += items.length()
            if (items.length() == 0 || offset >= page.optInt("totalCount", 0)) break
        }
        return tracks
    }

    private suspend fun webPlaylistTracks(playlistId: String): List<SpotifyTrack> {
        val tracks = mutableListOf<SpotifyTrack>()
        var offset = 0
        while (offset < MAX_WEB_ITEMS) {
            val content = web.query(
                SpotifyWebSession.OP_PLAYLIST,
                """{"uri":"spotify:playlist:$playlistId","offset":$offset,"limit":100,"enableWatchFeedEntrypoint":false}"""
            ).path("data", "playlistV2", "content") ?: break
            val items = content.optJSONArray("items") ?: JSONArray()
            for (i in 0 until items.length()) {
                val item = items.optJSONObject(i)?.optJSONObject("itemV2") ?: continue
                // Podcast episodes sit in playlists too; only songs are imported.
                if (item.optString("__typename", "TrackResponseWrapper") != "TrackResponseWrapper") continue
                webTrack(item.optJSONObject("data"), null)?.let(tracks::add)
            }
            offset += items.length()
            if (items.length() == 0 || offset >= content.optInt("totalCount", 0)) break
        }
        return tracks
    }

    private fun webTrack(data: JSONObject?, uri: String?): SpotifyTrack? {
        data ?: return null
        val title = data.optString("name").replace('\u00a0', ' ').trim().takeIf { it.isNotBlank() } ?: return null
        val artists = data.optJSONObject("artists")?.optJSONArray("items")?.let { a ->
            (0 until a.length()).mapNotNull { i ->
                val artist = a.optJSONObject(i) ?: return@mapNotNull null
                (artist.optJSONObject("profile")?.optString("name") ?: artist.optString("name"))
                    .replace('\u00a0', ' ').trim().takeIf { it.isNotBlank() }
            }
        }.orEmpty().joinToString(", ")
        val id = data.optString("uri").ifBlank { uri.orEmpty() }.substringAfterLast(':')
        val duration = (data.optJSONObject("trackDuration") ?: data.optJSONObject("duration"))?.optLong("totalMilliseconds") ?: 0L
        val album = data.optJSONObject("albumOfTrack")?.optString("name")?.takeIf { it.isNotBlank() }
        return SpotifyTrack(id, title, artists, duration, album)
    }

    private fun JSONObject.path(vararg keys: String): JSONObject? =
        keys.fold(this as JSONObject?) { node, key -> node?.optJSONObject(key) }

    /** Spotify's login page set cookies in the app's web view; signing out clears them too. */
    private fun forgetWebCookies() = SpotifyWebCookies.clear()

    // ---- HTTP ----

    private suspend fun getJson(url: String, generation: Long = synchronized(this) { accountGeneration }): JSONObject {
        var refreshed = false
        var waits = 0
        while (true) {
            val token = accessToken(forceRefresh = false, generation)
            val (code, body, retryAfter) = withContext(Dispatchers.IO) {
                val request = Request.Builder().url(url).header("Authorization", "Bearer $token").build()
                http.newCall(request).execute().use { r ->
                    Triple(r.code, r.body?.string().orEmpty(), r.header("Retry-After")?.toLongOrNull())
                }
            }
            synchronized(this) { checkSession(generation) }
            when {
                code in 200..299 -> return JSONObject(body.ifBlank { "{}" })
                code == 401 && !refreshed -> { refreshed = true; accessToken(forceRefresh = true, generation) }
                // Rate limited: wait what Spotify asks (a few seconds), a few times at most.
                code == 429 && waits < 3 -> { waits++; delay(((retryAfter ?: 2L).coerceIn(1L, 30L)) * 1000L) }
                else -> throw SpotifyException(errorMessage(code, body), code)
            }
        }
    }

    private fun errorMessage(code: Int, body: String): String {
        val detail = runCatching { JSONObject(body).optJSONObject("error")?.optString("message") }.getOrNull()
        return when (code) {
            401 -> "Spotify sign-in expired - connect again in Settings"
            403 -> detail?.takeIf { it.isNotBlank() }?.let { "Spotify refused: $it" } ?: "Spotify refused (is your email added under User Management in your Spotify app?)"
            429 -> "Spotify is busy - try again in a minute"
            else -> "Spotify error $code${detail?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}"
        }
    }

    private suspend fun accessToken(forceRefresh: Boolean, generation: Long): String = tokenLock.withLock {
        synchronized(this) { checkSession(generation) }
        val token = prefs.getString(KEY_ACCESS, null)
        val expiresAt = prefs.getLong(KEY_EXPIRES, 0L)
        if (!forceRefresh && token != null && System.currentTimeMillis() < expiresAt - 60_000L) return token
        val refresh = prefs.getString(KEY_REFRESH, null) ?: throw SpotifyException("Not connected to Spotify", 401)
        val tokens = try {
            postToken(
                FormBody.Builder()
                    .add("grant_type", "refresh_token")
                    .add("refresh_token", refresh)
                    .add("client_id", clientId)
                    .build()
            )
        } catch (e: SpotifyException) {
            // A refresh token Spotify no longer accepts (revoked, or the app changed): sign out
            // so the app asks to connect again instead of failing every time.
            if (e.code == 400 || e.code == 401) synchronized(this) {
                if (generation == accountGeneration) signOut()
            }
            throw e
        }
        saveTokens(tokens, generation)
        tokens.getString("access_token")
    }

    private suspend fun postToken(form: FormBody): JSONObject = withContext(Dispatchers.IO) {
        val request = Request.Builder().url("https://accounts.spotify.com/api/token").post(form).build()
        http.newCall(request).execute().use { r ->
            val body = r.body?.string().orEmpty()
            if (!r.isSuccessful) {
                val detail = runCatching { JSONObject(body).optString("error_description") }.getOrNull()
                throw SpotifyException("Spotify sign-in failed${detail?.takeIf { it.isNotBlank() }?.let { ": $it" } ?: ""}", r.code)
            }
            JSONObject(body)
        }
    }

    @Synchronized private fun saveTokens(tokens: JSONObject, generation: Long) {
        checkSession(generation)
        val edit = prefs.edit()
            .putString(KEY_ACCESS, tokens.getString("access_token"))
            .putLong(KEY_EXPIRES, System.currentTimeMillis() + tokens.optLong("expires_in", 3600L) * 1000L)
        tokens.optString("refresh_token").takeIf { it.isNotBlank() }?.let { edit.putString(KEY_REFRESH, it) }
        edit.apply()
    }

    private fun randomUrlSafe(bytes: Int): String = base64Url(ByteArray(bytes).also { SecureRandom().nextBytes(it) })
    private fun base64Url(data: ByteArray): String = Base64.encodeToString(data, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    companion object {
        private const val TAG = "SpotifyAccount"
        const val REDIRECT_URI = "telemusic://spotify"
        private const val SCOPES = "user-library-read playlist-read-private playlist-read-collaborative"
        private const val KEY_CLIENT_ID = "client_id"
        private const val KEY_ACCESS = "access_token"
        private const val KEY_EXPIRES = "expires_at"
        private const val KEY_REFRESH = "refresh_token"
        private const val KEY_NAME = "display_name"
        private const val KEY_VERIFIER = "pkce_verifier"
        private const val KEY_STATE = "pkce_state"
        /** Items read at most from one list on the web sign-in, so a fault can't page forever. */
        private const val MAX_WEB_ITEMS = 20_000
    }
}
