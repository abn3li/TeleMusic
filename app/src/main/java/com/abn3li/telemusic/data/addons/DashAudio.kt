package com.abn3li.telemusic.data.addons

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.atomic.AtomicLong

/**
 * A DASH link (.mpd): the song comes in pieces. The best audio in it is downloaded piece by piece
 * and joined into one file - a plain FLAC when it's FLAC, otherwise one MP4 the player reads as is.
 */
internal object DashAudio {

    class Plan(
        val initUrl: String?,
        val segmentUrls: List<String>,
        val flac: Boolean,
        // In samples, when the pieces' timescale is the sample rate; 0 when unknown.
        val totalSamples: Long
    )

    /**
     * The piece list for the best unencrypted audio in [xml], fetched from [mpdUrl]; null when
     * there's none. [flacWanted]: the addon offered FLAC, so FLAC comes first; otherwise its
     * other formats do, as the addon's quality setting asked.
     */
    fun plan(xml: String, mpdUrl: String, flacWanted: Boolean): Plan? {
        val root = tree(xml) ?: return null
        if (root.name != "MPD" || root.attrs["type"] == "dynamic") return null
        val period = root.child("Period") ?: return null
        val base = resolve(resolve(mpdUrl, root.child("BaseURL")?.text), period.child("BaseURL")?.text)
        val seconds = seconds(period.attrs["duration"] ?: root.attrs["mediaPresentationDuration"])

        class Choice(val set: Node, val rep: Node) {
            val codecs = (rep.attrs["codecs"] ?: set.attrs["codecs"]).orEmpty().lowercase()
            val bandwidth = rep.attrs["bandwidth"]?.toLongOrNull() ?: 0L
        }
        val best = period.all("AdaptationSet")
            .filter { set ->
                val type = set.attrs["contentType"] ?: set.attrs["mimeType"]?.substringBefore('/')
                type == null || type == "audio"
            }
            .flatMap { set -> set.all("Representation").map { Choice(set, it) } }
            .filter { it.set.child("ContentProtection") == null && it.rep.child("ContentProtection") == null }
            .filter { (it.rep.attrs["mimeType"] ?: it.set.attrs["mimeType"] ?: "audio/mp4").endsWith("mp4") }
            .maxWithOrNull(compareBy<Choice>({ ("flac" in it.codecs) == flacWanted }, { it.bandwidth }))
            ?: return null

        val repBase = resolve(resolve(base, best.set.child("BaseURL")?.text), best.rep.child("BaseURL")?.text)
        val template = best.rep.child("SegmentTemplate") ?: best.set.child("SegmentTemplate")
        val flac = "flac" in best.codecs
        if (template == null) {
            // One whole file, named by its BaseURL.
            if (best.rep.child("BaseURL") == null || !isWebLink(repBase)) return null
            return Plan(null, listOf(repBase), flac = false, totalSamples = 0)
        }
        val id = best.rep.attrs["id"].orEmpty()
        fun expand(pattern: String, number: Long, time: Long) = resolve(repBase, fill(pattern, id, best.bandwidth, number, time))
        val timescale = template.attrs["timescale"]?.toLongOrNull()?.takeIf { it > 0 } ?: 1L
        val start = template.attrs["startNumber"]?.toLongOrNull() ?: 1L
        val media = template.attrs["media"] ?: return null
        val end = (seconds * timescale).toLong()
        val urls = ArrayList<String>()
        var samples = 0L
        val timeline = template.child("SegmentTimeline")
        if (timeline != null) {
            var time = 0L
            var number = start
            for (s in timeline.all("S")) {
                s.attrs["t"]?.toLongOrNull()?.let { time = it }
                val d = s.attrs["d"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
                val r = s.attrs["r"]?.toLongOrNull() ?: 0L
                val count = if (r >= 0) r + 1 else if (end > time) (end - time + d - 1) / d else 0
                repeat(count.toInt()) {
                    if (urls.size >= MAX_PIECES) return null
                    urls += expand(media, number++, time)
                    time += d
                    samples += d
                }
            }
        } else {
            val d = template.attrs["duration"]?.toLongOrNull()?.takeIf { it > 0 } ?: return null
            val count = if (end > 0) (end + d - 1) / d else return null
            if (count > MAX_PIECES) return null
            for (i in 0 until count) urls += expand(media, start + i, i * d)
            samples = end
        }
        if (urls.isEmpty() || urls.any { !isWebLink(it) }) return null
        val init = template.attrs["initialization"]?.let { expand(it, start, 0) }?.takeIf(::isWebLink)
        if (flac && init == null) return null
        val rate = (best.rep.attrs["audioSamplingRate"] ?: best.set.attrs["audioSamplingRate"])?.toLongOrNull()
        return Plan(init, urls, flac, if (rate == timescale) samples else 0L)
    }

    /**
     * Downloads [plan]'s pieces (a few at a time) and writes the joined file to [out]. A FLAC is
     * rebuilt as a plain FLAC: its header from the first piece, then the audio of every piece.
     */
    suspend fun download(http: OkHttpClient, plan: Plan, out: File, pieces: File, maxBytes: Long) = withContext(Dispatchers.IO) {
        pieces.deleteRecursively()
        pieces.mkdirs()
        try {
            val all = listOfNotNull(plan.initUrl) + plan.segmentUrls
            val gate = Semaphore(PARALLEL)
            // Every piece together is held to [maxBytes]: a server that never stops can't fill the phone.
            val total = AtomicLong()
            coroutineScope {
                all.mapIndexed { i, url ->
                    async { gate.withPermit { fetch(http, url, File(pieces, i.toString()), total, maxBytes) } }
                }.awaitAll()
            }
            out.outputStream().buffered(256 * 1024).use { output ->
                if (plan.flac) {
                    output.write(flacHeader(File(pieces, "0").readBytes(), plan.totalSamples))
                    for (i in 1 until all.size) {
                        currentCoroutineContext().ensureActive()
                        copyMdat(File(pieces, i.toString()), output)
                    }
                } else {
                    for (i in all.indices) {
                        currentCoroutineContext().ensureActive()
                        File(pieces, i.toString()).inputStream().use { it.copyTo(output, 64 * 1024) }
                    }
                }
            }
        } finally {
            pieces.deleteRecursively()
        }
    }

    private suspend fun fetch(http: OkHttpClient, url: String, to: File, total: AtomicLong, maxBytes: Long) = stoppable { onCall ->
        val link = url.toHttpUrlOrNull() ?: throw IOException("A piece of the song has no usable link")
        repeat(TRIES) { attempt ->
            currentCoroutineContext().ensureActive()
            var got = 0L
            val result = runCatching {
                http.getSafely(link, onCall).use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body ?: throw IOException("No body")
                    to.outputStream().use { output ->
                        body.byteStream().use { input ->
                            val chunk = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(chunk)
                                if (read < 0) break
                                got += read
                                if (total.addAndGet(read.toLong()) > maxBytes) throw TooBig()
                                output.write(chunk, 0, read)
                            }
                        }
                    }
                }
            }
            if (result.isSuccess) return@stoppable
            // A failed try's bytes are gone again.
            total.addAndGet(-got)
            if (result.exceptionOrNull() is TooBig) throw IOException("The song is bigger than it can be")
            if (attempt == TRIES - 1) throw IOException("A piece of the song couldn't be downloaded")
        }
    }

    private class TooBig : IOException()

    /** "fLaC" and the metadata blocks kept in the first piece's dfLa box (STREAMINFO first). */
    private fun flacHeader(init: ByteArray, totalSamples: Long): ByteArray {
        val box = findBox(init, "dfLa") ?: throw IOException("No FLAC header in the song's first piece")
        // The box: 4 bytes of version and flags, then FLAC metadata blocks as in a .flac file.
        val blocks = init.copyOfRange(box.first + 4, box.second)
        if (blocks.size < 38 || (blocks[0].toInt() and 0x7F) != 0) throw IOException("No STREAMINFO in the song's first piece")
        // Some files leave the total sample count at 0; seeking needs it.
        val info = 4
        val stored = ((blocks[info + 13].toLong() and 0x0F) shl 32) or
            ((blocks[info + 14].toLong() and 0xFF) shl 24) or ((blocks[info + 15].toLong() and 0xFF) shl 16) or
            ((blocks[info + 16].toLong() and 0xFF) shl 8) or (blocks[info + 17].toLong() and 0xFF)
        if (stored == 0L && totalSamples in 1..0xFFFFFFFFFL) {
            blocks[info + 13] = ((blocks[info + 13].toInt() and 0xF0) or ((totalSamples shr 32).toInt() and 0x0F)).toByte()
            blocks[info + 14] = (totalSamples shr 24).toByte()
            blocks[info + 15] = (totalSamples shr 16).toByte()
            blocks[info + 16] = (totalSamples shr 8).toByte()
            blocks[info + 17] = totalSamples.toByte()
        }
        return "fLaC".toByteArray(Charsets.US_ASCII) + blocks
    }

    /** Writes the audio (every mdat box's contents) of one piece. */
    private fun copyMdat(piece: File, output: OutputStream) {
        RandomAccessFile(piece, "r").use { file ->
            val length = file.length()
            var at = 0L
            val header = ByteArray(16)
            val chunk = ByteArray(64 * 1024)
            while (at + 8 <= length) {
                file.seek(at)
                file.readFully(header, 0, 8)
                var size = u32(header, 0)
                val type = String(header, 4, 4, Charsets.US_ASCII)
                var headerSize = 8L
                if (size == 1L) {
                    file.readFully(header, 8, 8)
                    size = (u32(header, 8) shl 32) or u32(header, 12)
                    headerSize = 16
                } else if (size == 0L) size = length - at
                if (size < headerSize || at + size > length) throw IOException("A piece of the song is damaged")
                if (type == "mdat") {
                    var left = size - headerSize
                    file.seek(at + headerSize)
                    while (left > 0) {
                        val read = file.read(chunk, 0, minOf(chunk.size.toLong(), left).toInt())
                        if (read < 0) throw IOException("A piece of the song ended early")
                        output.write(chunk, 0, read)
                        left -= read
                    }
                }
                at += size
            }
        }
    }

    /** The contents (start, end) of the first [type] box, looking inside the boxes that hold others. */
    private fun findBox(bytes: ByteArray, type: String, from: Int = 0, to: Int = bytes.size, depth: Int = 0): Pair<Int, Int>? {
        // Real files nest these boxes six deep at most; a deeper pile isn't a song.
        if (depth > MAX_BOX_DEPTH) return null
        var at = from
        while (at + 8 <= to) {
            val size = u32(bytes, at).toInt()
            if (size < 8 || at + size > to) return null
            val name = String(bytes, at + 4, 4, Charsets.US_ASCII)
            if (name == type) return at + 8 to at + size
            val inner = when (name) {
                "moov", "trak", "mdia", "minf", "stbl" -> at + 8
                "stsd" -> at + 16 // version, flags and entry count
                "fLaC" -> at + 36 // the audio sample entry's own fields
                else -> -1
            }
            if (inner >= 0) findBox(bytes, type, inner, at + size, depth + 1)?.let { return it }
            at += size
        }
        return null
    }

    private fun u32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    /** $RepresentationID$, $Bandwidth$, $Number$ and $Time$ (with an optional %0Nd width), and $$. */
    private fun fill(pattern: String, id: String, bandwidth: Long, number: Long, time: Long): String =
        Regex("\\$(RepresentationID|Bandwidth|Number|Time|)(%0(\\d+)d)?\\$").replace(pattern) { m ->
            val width = m.groupValues[3].toIntOrNull() ?: 0
            fun pad(v: Long) = v.toString().padStart(width, '0')
            when (m.groupValues[1]) {
                "RepresentationID" -> id
                "Bandwidth" -> pad(bandwidth)
                "Number" -> pad(number)
                "Time" -> pad(time)
                else -> "$"
            }
        }

    private fun resolve(base: String, path: String?): String {
        val p = path?.trim().orEmpty()
        if (p.isEmpty()) return base
        return runCatching { java.net.URI(base).resolve(p).toString() }.getOrDefault(p)
    }

    /** An xs:duration such as PT4M49.181S, in seconds; 0 when missing. */
    private fun seconds(value: String?): Double {
        val m = Regex("P(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:([\\d.]+)S)?)?").matchEntire(value?.trim() ?: return 0.0) ?: return 0.0
        val (d, h, min, s) = m.destructured
        return (d.toDoubleOrNull() ?: 0.0) * 86400 + (h.toDoubleOrNull() ?: 0.0) * 3600 +
            (min.toDoubleOrNull() ?: 0.0) * 60 + (s.toDoubleOrNull() ?: 0.0)
    }

    private class Node(val name: String, val attrs: Map<String, String>) {
        val children = ArrayList<Node>()
        var text = ""
        fun child(name: String) = children.firstOrNull { it.name == name }
        fun all(name: String) = children.filter { it.name == name }
    }

    private fun tree(xml: String): Node? = runCatching {
        val parser = android.util.Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(java.io.StringReader(xml))
        val stack = ArrayList<Node>()
        var root: Node? = null
        while (true) {
            when (parser.next()) {
                XmlPullParser.START_TAG -> {
                    val attrs = HashMap<String, String>()
                    for (i in 0 until parser.attributeCount) attrs[parser.getAttributeName(i)] = parser.getAttributeValue(i)
                    val node = Node(parser.name, attrs)
                    stack.lastOrNull()?.children?.add(node) ?: run { root = node }
                    stack.add(node)
                }
                XmlPullParser.TEXT -> stack.lastOrNull()?.let { it.text += parser.text }
                XmlPullParser.END_TAG -> stack.removeAt(stack.size - 1)
                XmlPullParser.END_DOCUMENT -> break
            }
        }
        root
    }.getOrNull()

    private const val PARALLEL = 6
    private const val TRIES = 3
    private const val MAX_PIECES = 5000
    private const val MAX_BOX_DEPTH = 12
}
