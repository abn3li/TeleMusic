package com.abn3li.telemusic.data.addons

import com.abn3li.telemusic.data.network.AppHttp
import com.abn3li.telemusic.data.quality.AddonCopyInfo
import com.abn3li.telemusic.data.quality.FlacStreamBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Addon copies kept on the phone, one per library song: downloaded whole while the original
 * plays, so the switch happens from the phone and never waits on the network mid-song.
 * Counted in the app's cache limit and emptied by Clear Cache.
 */
class AddonCopyCache(private val directory: File) {
    class Entry(val songId: String, val size: Long, val lastPlayed: Long)
    class Saved(val file: File, val info: AddonCopyInfo)

    private val http = AppHttp.client.newBuilder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false) // followed by getSafely
        .build()

    /** The most one copy may take: a song's size at most, and never the phone's last free space. */
    private fun room(): Long = minOf(MAX_COPY_BYTES, (directory.usableSpace - KEEP_FREE_BYTES).coerceAtLeast(0))

    private fun info(songId: String) = File(directory, "$songId.json")

    /** The song whose copy is playing or downloading now: Clear Cache leaves it alone. */
    @Volatile var inUse: String? = null

    private fun audio(songId: String): File? = directory.listFiles { f ->
        f.isFile && f.name.startsWith("$songId.") && f.extension != "json" && f.extension != "part"
    }?.firstOrNull()

    /** The copy saved for [songId], marked as just played. */
    @Synchronized fun saved(songId: String): Saved? {
        val file = audio(songId) ?: return null
        val info = runCatching {
            val o = JSONObject(info(songId).readText())
            AddonCopyInfo(o.getString("name"), o.optBoolean("lossless"), o.optString("quality").ifBlank { null })
        }.getOrNull() ?: return null // Still downloading, or left unfinished.
        file.setLastModified(System.currentTimeMillis())
        return Saved(file, info)
    }

    /**
     * Downloads [url] whole for [songId]; stops (and leaves nothing) when the caller is cancelled.
     * A FLAC of known size can play while it arrives: [onProgress] gets its growing buffer as
     * bytes come in, and the finished file stays as the saved copy.
     */
    internal suspend fun download(songId: String, url: String, format: String?, info: AddonCopyInfo, dash: Boolean = false,
        onProgress: suspend (FlacStreamBuffer) -> Unit = {}): File? = withContext(Dispatchers.IO) {
        directory.mkdirs()
        val part = File(directory, "$songId.part")
        val limit = room()
        try {
            if (dash) dash(songId, url, info, part, limit)
            else stoppable { onCall -> whole(songId, url, format, info, part, limit, onCall, onProgress) }
        } finally {
            part.delete()
        }
    }

    /** A song in one file. */
    private suspend fun whole(songId: String, url: String, format: String?, info: AddonCopyInfo, part: File, limit: Long,
        onCall: (Call) -> Unit, onProgress: suspend (FlacStreamBuffer) -> Unit): File? {
        val link = url.toHttpUrlOrNull() ?: return null
        http.getSafely(link, onCall).use { response ->
            if (!response.isSuccessful) return null
            val body = response.body ?: return null
            val type = body.contentType()?.subtype.orEmpty()
            val size = body.contentLength()
            // Bigger than any song, or than the room left: not started at all.
            if (size > limit) return null
            body.byteStream().use { input ->
                val chunk = ByteArray(64 * 1024)
                var read = input.read(chunk)
                val flac = read >= 4 && chunk[0] == 'f'.code.toByte() && chunk[1] == 'L'.code.toByte() &&
                    chunk[2] == 'a'.code.toByte() && chunk[3] == 'C'.code.toByte()
                if (flac && size > 0) return live(songId, size, chunk, read, input, info, onProgress)
                var written = 0L
                part.outputStream().use { output ->
                    while (read >= 0) {
                        written += read
                        // A size it didn't say up front is held to the same limit.
                        if (written > limit) return null
                        output.write(chunk, 0, read)
                        currentCoroutineContext().ensureActive()
                        read = input.read(chunk)
                    }
                }
            }
            if (part.length() == 0L) return null
            return keep(songId, part, extension(format, type, url), info)
        }
    }

    /** A song in DASH pieces, joined into one file (see [DashAudio]). */
    private suspend fun dash(songId: String, url: String, info: AddonCopyInfo, part: File, limit: Long): File? {
        val link = url.toHttpUrlOrNull() ?: return null
        val xml = stoppable { onCall ->
            http.getSafely(link, onCall).use { response ->
                val body = response.body?.takeIf { response.isSuccessful && it.contentLength() <= MANIFEST_LIMIT }
                body?.byteStream()?.use { String(it.readNBytesCompat(MANIFEST_LIMIT), Charsets.UTF_8) }
            }
        } ?: return null
        val plan = DashAudio.plan(xml, url, flacWanted = info.lossless) ?: return null
        // The pieces and the joined file are both on the phone for a moment: half the room each.
        DashAudio.download(http, plan, part, File(directory, "$songId.pieces"), maxBytes = limit / 2)
        if (part.length() == 0L) return null
        return keep(songId, part, if (plan.flac) "flac" else "m4a", info)
    }

    /** [part] becomes [songId]'s saved copy. */
    private fun keep(songId: String, part: File, ext: String, info: AddonCopyInfo): File? = synchronized(this) {
        audio(songId)?.delete()
        val done = File(directory, "$songId.$ext")
        if (!part.renameTo(done)) return null
        info(songId).writeText(JSONObject().put("name", info.name).put("lossless", info.lossless || ext == "flac" || ext == "wav")
            .put("quality", info.quality ?: "").toString())
        done
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val chunk = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val read = read(chunk, 0, minOf(chunk.size, limit - out.size()))
            if (read < 0) break
            out.write(chunk, 0, read)
        }
        return out.toByteArray()
    }

    /** The FLAC written straight to its saved name and published as it arrives. */
    private suspend fun live(songId: String, size: Long, first: ByteArray, firstRead: Int, input: java.io.InputStream,
        info: AddonCopyInfo, onProgress: suspend (FlacStreamBuffer) -> Unit): File? {
        val file = synchronized(this) {
            remove(songId)
            File(directory, "$songId.flac")
        }
        var kept = false
        val buffer = FlacStreamBuffer(file, size) { if (!kept) file.delete() }
        try {
            var written = 0L
            var lastPublish = 0L
            java.io.FileOutputStream(file).use { output ->
                val chunk = first
                var read = firstRead
                while (read >= 0) {
                    if (written + read > size) throw java.io.IOException("More bytes than the addon said")
                    output.write(chunk, 0, read)
                    written += read
                    val now = System.nanoTime()
                    if (now - lastPublish >= PUBLISH_INTERVAL_NS) {
                        lastPublish = now
                        buffer.publish(written)
                        onProgress(buffer)
                    }
                    currentCoroutineContext().ensureActive()
                    read = input.read(chunk)
                }
            }
            if (written != size) throw java.io.IOException("The copy ended early")
            synchronized(this) {
                info(songId).writeText(JSONObject().put("name", info.name).put("lossless", true)
                    .put("quality", info.quality ?: "").toString())
                kept = true
            }
            buffer.publish(written, done = true)
            onProgress(buffer)
            return file
        } catch (e: Exception) {
            buffer.fail("The addon copy stopped downloading")
            throw e
        } finally {
            // Gone at once unless playing; the player's own cleanup removes it then.
            if (!kept) buffer.deleteWhenUnused()
        }
    }

    private companion object {
        const val PUBLISH_INTERVAL_NS = 150_000_000L
        const val LEFTOVER_MS = 5 * 60 * 1000L
        const val MANIFEST_LIMIT = 2 * 1024 * 1024
        // More than a long hi-res song needs (an hour of 24-bit/96 kHz FLAC is about 2 GB).
        const val MAX_COPY_BYTES = 3L * 1024 * 1024 * 1024
        const val KEEP_FREE_BYTES = 1L * 1024 * 1024 * 1024
    }

    private fun extension(format: String?, type: String, url: String): String {
        val f = format?.lowercase().orEmpty()
        val path = url.substringBefore('?').substringAfterLast('/').substringAfterLast('.', "").lowercase()
        return when {
            "flac" in f || "flac" in type || path == "flac" -> "flac"
            "opus" in f || "ogg" in type || path == "opus" || path == "ogg" -> "ogg"
            "mp3" in f || "mpeg" in type || path == "mp3" -> "mp3"
            "wav" in f || "wav" in type || path == "wav" -> "wav"
            else -> "m4a"
        }
    }

    /**
     * Finished copies only: one still downloading (no json yet) isn't counted or trimmed. One left
     * unfinished (the app closed mid-download) is deleted once it's stopped growing.
     */
    @Synchronized fun entries(): List<Entry> {
        val now = System.currentTimeMillis()
        // A folder of DASH pieces left by an unfinished download counts as unfinished.
        val (done, unfinished) = directory.listFiles { f -> f.extension != "json" }.orEmpty()
            .partition { it.isFile && it.extension != "part" && info(it.nameWithoutExtension).exists() }
        unfinished.forEach { f ->
            if (f.nameWithoutExtension != inUse && now - f.lastModified() > LEFTOVER_MS) f.deleteRecursively()
        }
        return done.map { Entry(it.nameWithoutExtension, it.length(), it.lastModified()) }
    }

    /** Removes [songId]'s copy; returns the bytes freed. */
    @Synchronized fun remove(songId: String): Long {
        val file = audio(songId)
        val size = file?.length() ?: 0L
        file?.delete()
        info(songId).delete()
        return size
    }

    /** Removes every copy; returns how many and the bytes freed. */
    @Synchronized fun clear(): Pair<Int, Long> {
        val keep = inUse
        val all = entries().filter { it.songId != keep }
        directory.listFiles()?.forEach { f -> if (keep == null || !f.name.startsWith("$keep.")) f.deleteRecursively() }
        return all.size to all.sumOf { it.size }
    }
}
