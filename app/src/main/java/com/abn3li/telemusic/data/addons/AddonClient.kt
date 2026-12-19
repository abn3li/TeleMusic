package com.abn3li.telemusic.data.addons

import com.abn3li.telemusic.data.network.AppHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/** [unreachable]: the server couldn't be reached at all, not just slow to answer. */
class AddonException(message: String, val unreachable: Boolean = false) : Exception(message)

/**
 * Talks to addon servers: plain GETs, JSON back. Its own client, so no cookie, token or header
 * the app uses for YouTube, Spotify or Telegram ever reaches an addon. Every reply is capped in
 * size and time, and links in it are only taken when they're web links (https, or plain
 * http for an addon run at home).
 */
class AddonClient(
    private val onNotice: (AddonManifest, AddonNotice) -> Unit = { _, _ -> },
    /** Whether the phone is on mobile data now, for settings kept apart per network. */
    private val cellular: () -> Boolean = { false }
) {

    private val http = AppHttp.client.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(45, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false) // followed by getSafely
        .build()

    /** The addon's manifest, from a pasted link (with or without /manifest.json). */
    suspend fun fetchManifest(link: String): Pair<String, AddonManifest> {
        val base = normalizeBase(link) ?: throw AddonException("That isn't a web link.")
        val url = endpoint(base, listOf("manifest.json"), emptyMap()) ?: throw AddonException("That isn't a web link.")
        val reply = getWithRetryAfter(url, MANIFEST_LIMIT)
        val (code, json) = reply.code to reply.json
        if (code !in 200..299 || json == null) throw AddonException("No addon at that link (HTTP $code).")
        val manifest = AddonManifest.parse(json) ?: throw AddonException("The addon's manifest is missing its id or name.")
        // An http link its own server sends on to https is kept as https: otherwise every request,
        // keys included, would go out unencrypted first.
        val reached = reply.url
        val secured = base.takeIf { url.isHttps || !reached.isHttps || reached.host != url.host }
            ?: base.toHttpUrlOrNull()?.newBuilder()?.scheme("https")?.port(reached.port)?.build()?.let { normalizeBase(it.toString()) }
            ?: base
        return secured to manifest
    }

    suspend fun search(addon: InstalledAddon, query: String, limit: Int): AddonSearchResult? =
        call(addon, listOf("search"), mapOf("q" to query, "limit" to limit.toString()))?.let { AddonSearchResult.parse(it, addon.manifest.id) }

    suspend fun collection(addon: InstalledAddon, kind: AddonItemKind, id: String, title: String): AddonCollection? {
        val path = when (kind) { AddonItemKind.ALBUM -> "album"; AddonItemKind.ARTIST -> "artist"; AddonItemKind.PLAYLIST -> "playlist" }
        // The page may come as it is or inside {"album": ...}.
        return call(addon, listOf(path, id), emptyMap())?.let { (it.optJSONObject(path) ?: it).let { o -> AddonCollection.parse(o, addon.manifest.id, kind, title) } }
    }

    /** One of the addon's catalog rows, from its start. */
    suspend fun catalog(addon: InstalledAddon, row: AddonCatalogDef): AddonSearchResult? =
        call(addon, listOf("catalog", row.id), mapOf("skip" to "0"))?.let { AddonSearchResult.parseCatalog(it, addon.manifest.id, row.type) }

    /** Words for a song, synced (LRC) or plain, or null. */
    suspend fun lyrics(addon: InstalledAddon, artist: String, title: String): String? {
        val url = endpoint(addon.baseUrl, listOf("lyrics"), mapOf("artist" to artist, "title" to title)) ?: return null
        val (code, json) = get(url, REPLY_LIMIT)
        return json?.takeIf { code in 200..299 }?.opt("lyrics")?.takeIf { it != JSONObject.NULL }?.toString()?.take(200_000)?.ifBlank { null }
    }

    /**
     * A playable link for one of the addon's tracks. A 503 means the addon is still preparing the
     * file: waits what it asks (1 to 30 seconds) and asks again, four tries in all.
     */
    suspend fun stream(addon: InstalledAddon, trackId: String): AddonStream? {
        val url = endpoint(addon.baseUrl, listOf("stream", trackId), addon.query(cellular())) ?: return null
        repeat(STREAM_TRIES) { attempt ->
            val reply = getWithRetryAfter(url)
            AddonNotice.parse(reply.json)?.let { onNotice(addon.manifest, it) }
            when {
                reply.code in 200..299 && reply.json != null -> return AddonStream.parse(reply.json)
                reply.code == 503 && attempt < STREAM_TRIES - 1 -> delay(reply.retryAfterSeconds.coerceIn(1, 30) * 1000L)
                else -> return null
            }
        }
        return null
    }

    /** The addon's own copy of a recording, by ISRC: null when it has none. */
    suspend fun resolveIsrc(addon: InstalledAddon, isrc: String): AddonTrack? {
        val o = call(addon, listOf("resolve-isrc"), mapOf("isrc" to isrc)) ?: return null
        val raw = o.optJSONObject("track") ?: o.optJSONArray("tracks")?.optJSONObject(0) ?: o.optJSONObject("item") ?: o
        return AddonTrack.parse(raw, addon.manifest.id)?.let { if (it.isrc == null) it.copy(isrc = isrc) else it }
    }

    /**
     * The addon's best match by name (and ISRC when known). [Resolved.handled]: the addon answered,
     * so a null track means it said it doesn't have the song and searching it is pointless.
     */
    suspend fun resolve(addon: InstalledAddon, title: String, artist: String, isrc: String?, durationSeconds: Int): Resolved {
        val o = call(addon, listOf("resolve"), buildMap {
            put("title", title); put("artist", artist)
            if (isrc != null) put("isrc", isrc)
            if (durationSeconds > 0) put("durationMs", (durationSeconds * 1000L).toString())
        }) ?: return Resolved(false, null)
        val raw = o.optJSONObject("item") ?: o.optJSONObject("track") ?: o.takeIf { it.has("id") || it.has("trackId") }
            ?: return Resolved(true, null)
        return Resolved(true, AddonTrack.parse(raw, addon.manifest.id))
    }

    class Resolved(val handled: Boolean, val track: AddonTrack?)

    private suspend fun call(addon: InstalledAddon, path: List<String>, query: Map<String, String>): JSONObject? {
        val url = endpoint(addon.baseUrl, path, addon.query(cellular()) + query) ?: return null
        val (code, json) = get(url, REPLY_LIMIT)
        AddonNotice.parse(json)?.let { onNotice(addon.manifest, it) }
        // Busy or broken isn't "I don't have it": the song is asked again later.
        if (code == 429 || code >= 500) throw AddonException("The addon is busy right now.")
        return json.takeIf { code in 200..299 }
    }

    /** [url]: where the answer came from, after any redirects. */
    private class Reply(val code: Int, val json: JSONObject?, val retryAfterSeconds: Int, val url: HttpUrl)

    private suspend fun get(url: HttpUrl, limit: Long): Pair<Int, JSONObject?> =
        getWithRetryAfter(url, limit).let { it.code to it.json }

    private suspend fun getWithRetryAfter(url: HttpUrl, limit: Long = REPLY_LIMIT): Reply = withContext(Dispatchers.IO) {
        // A skipped song stops its request at once, instead of leaving it to run to its time limit.
        val live = AtomicReference<Call?>()
        val stopper = launch(start = CoroutineStart.UNDISPATCHED) {
            try { awaitCancellation() } finally { live.get()?.cancel() }
        }
        try {
            http.getSafely(url, live::set) { header("Accept", "application/json").header("User-Agent", USER_AGENT) }.use { response ->
                val body = response.body
                val text = if (body == null) null else {
                    val source = body.source()
                    if (!source.request(limit + 1)) source.buffer.readUtf8()
                    else throw AddonException("The addon's reply is too big.")
                }
                val json = text?.trim()?.takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }
                Reply(response.code, json, response.header("Retry-After")?.trim()?.toIntOrNull() ?: 5, response.request.url)
            }
        } catch (e: AddonException) { throw e }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        // Stopped for a skip: not the addon's fault, so not counted against it.
        catch (e: java.io.InterruptedIOException) { ensureActive(); throw AddonException("The addon took too long to answer.") }
        catch (e: Exception) { ensureActive(); throw AddonException("The addon didn't answer.", unreachable = true) }
        finally { stopper.cancel() }
    }

    companion object {
        private const val USER_AGENT = "TeleMusic"
        private const val MANIFEST_LIMIT = 256L * 1024
        private const val REPLY_LIMIT = 3L * 1024 * 1024
        private const val STREAM_TRIES = 4

        /** The addon's base link (https or http), without a trailing /manifest.json or slash. Its
         * query (some addons keep options there) stays. */
        fun normalizeBase(link: String): String? {
            val url = link.trim().toHttpUrlOrNull() ?: return null
            val segments = url.pathSegments.filter { it.isNotEmpty() }.toMutableList()
            if (segments.lastOrNull().equals("manifest.json", true)) segments.removeAt(segments.lastIndex)
            val builder = url.newBuilder().encodedPath("/").fragment(null)
            segments.forEach { builder.addPathSegment(it) }
            return builder.build().toString().removeSuffix("/")
        }

        /** [base] plus [path] (each piece encoded) plus [query], the base's own query kept. */
        fun endpoint(base: String, path: List<String>, query: Map<String, String>): HttpUrl? {
            val url = base.toHttpUrlOrNull() ?: return null
            val builder = url.newBuilder()
            path.forEach { builder.addPathSegment(it) }
            query.forEach { (k, v) -> builder.setQueryParameter(k, v) }
            return builder.build()
        }
    }
}

private const val MAX_REDIRECTS = 5

/**
 * For a client that follows redirects on its own (the player's): a redirect from https to plain
 * http is stopped before the http request goes out. As a network interceptor it sees every hop.
 */
internal object NoHttpsDowngrade : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val from = chain.request().url
        val response = chain.proceed(chain.request())
        if (from.isHttps && response.isRedirect) {
            val to = response.header("Location")?.let { from.resolve(it) }
            if (to != null && !to.isHttps) {
                response.close()
                throw IOException("A secure link sent on to plain http")
            }
        }
        return response
    }
}

/**
 * Runs a blocking download that stops at once when its song is skipped, instead of sitting on a
 * slow answer until its time limit (the next song's own search waits for it to end). [block] hands
 * each request it makes to the function it's given.
 */
internal suspend fun <T> stoppable(block: suspend CoroutineScope.((Call) -> Unit) -> T): T = coroutineScope {
    val live = AtomicReference<Call?>()
    val stopper = launch(start = CoroutineStart.UNDISPATCHED) {
        try { awaitCancellation() } finally { live.get()?.cancel() }
    }
    try {
        block { call -> live.set(call); if (!isActive) call.cancel() }
    } catch (e: IOException) {
        // Stopped for a skip, not a failed download.
        ensureActive()
        throw e
    } finally {
        stopper.cancel()
    }
}

/**
 * A GET that follows redirects itself (the client must have its own following off): from http on
 * to https is fine, but a link that started on https never drops back to plain http, where what it
 * carries could be read on the network.
 */
internal fun OkHttpClient.getSafely(url: HttpUrl, onCall: (Call) -> Unit = {}, headers: Request.Builder.() -> Unit = {}): Response {
    var current = url
    // Once on https, it stays there.
    var secure = url.isHttps
    repeat(MAX_REDIRECTS + 1) {
        val response = newCall(Request.Builder().url(current).apply(headers).build()).also(onCall).execute()
        if (!response.isRedirect) return response
        val next = response.header("Location")?.let { current.resolve(it) }
        response.close()
        if (next == null) throw IOException("A redirect without a place to go")
        if (secure && !next.isHttps) throw IOException("A secure link sent on to plain http")
        secure = secure || next.isHttps
        current = next
    }
    throw IOException("Too many redirects")
}
