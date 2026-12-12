package com.abn3li.telemusic.data.addons

import com.abn3li.telemusic.data.network.AppHttp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.TimeUnit

/** [unreachable]: the server couldn't be reached at all, not just slow to answer. */
class AddonException(message: String, val unreachable: Boolean = false) : Exception(message)

/**
 * Talks to addon servers: plain GETs, JSON back. Its own client, so no cookie, token or header
 * the app uses for YouTube, Spotify or Telegram ever reaches an addon. Every reply is capped in
 * size and time, and links in it are only taken when they're https.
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
        .followRedirects(true).followSslRedirects(false)
        .build()

    /** The addon's manifest, from a pasted link (with or without /manifest.json). */
    suspend fun fetchManifest(link: String): Pair<String, AddonManifest> {
        val base = normalizeBase(link) ?: throw AddonException("That isn't an https link.")
        val url = endpoint(base, listOf("manifest.json"), emptyMap()) ?: throw AddonException("That isn't an https link.")
        val (code, json) = get(url, MANIFEST_LIMIT)
        if (code !in 200..299 || json == null) throw AddonException("No addon at that link (HTTP $code).")
        val manifest = AddonManifest.parse(json) ?: throw AddonException("The addon's manifest is missing its id or name.")
        return base to manifest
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

    private class Reply(val code: Int, val json: JSONObject?, val retryAfterSeconds: Int)

    private suspend fun get(url: HttpUrl, limit: Long): Pair<Int, JSONObject?> =
        getWithRetryAfter(url, limit).let { it.code to it.json }

    private suspend fun getWithRetryAfter(url: HttpUrl, limit: Long = REPLY_LIMIT): Reply = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("Accept", "application/json").header("User-Agent", USER_AGENT).build()
        try {
            http.newCall(request).execute().use { response ->
                val body = response.body
                val text = if (body == null) null else {
                    val source = body.source()
                    if (!source.request(limit + 1)) source.buffer.readUtf8()
                    else throw AddonException("The addon's reply is too big.")
                }
                val json = text?.trim()?.takeIf { it.startsWith("{") }?.let { runCatching { JSONObject(it) }.getOrNull() }
                Reply(response.code, json, response.header("Retry-After")?.trim()?.toIntOrNull() ?: 5)
            }
        } catch (e: AddonException) { throw e }
        catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (e: java.io.InterruptedIOException) { throw AddonException("The addon took too long to answer.") }
        catch (e: Exception) { throw AddonException("The addon didn't answer.", unreachable = true) }
    }

    companion object {
        private const val USER_AGENT = "TeleMusic"
        private const val MANIFEST_LIMIT = 256L * 1024
        private const val REPLY_LIMIT = 3L * 1024 * 1024
        private const val STREAM_TRIES = 4

        /** The addon's base link: https only, without a trailing /manifest.json or slash. Its
         * query (some addons keep options there) stays. */
        fun normalizeBase(link: String): String? {
            val url = link.trim().toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
            val segments = url.pathSegments.filter { it.isNotEmpty() }.toMutableList()
            if (segments.lastOrNull().equals("manifest.json", true)) segments.removeAt(segments.lastIndex)
            val builder = url.newBuilder().encodedPath("/").fragment(null)
            segments.forEach { builder.addPathSegment(it) }
            return builder.build().toString().removeSuffix("/")
        }

        /** [base] plus [path] (each piece encoded) plus [query], the base's own query kept. */
        fun endpoint(base: String, path: List<String>, query: Map<String, String>): HttpUrl? {
            val url = base.toHttpUrlOrNull()?.takeIf { it.isHttps } ?: return null
            val builder = url.newBuilder()
            path.forEach { builder.addPathSegment(it) }
            query.forEach { (k, v) -> builder.setQueryParameter(k, v) }
            return builder.build()
        }
    }
}
