package com.abn3li.telemusic.repository

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.File
import java.io.InputStream

/**
 * The cover inside an audio file. FLAC is read here directly, because Android's own reader
 * misses many FLAC pictures (a big picture, an ID3 tag in front of the FLAC, a cover kept in the
 * Vorbis comments) and takes the first picture rather than the front cover. Other files, and
 * FLACs with no picture block, fall back to Android's reader.
 */
object EmbeddedArtwork {
    /** A picture and its FLAC picture type (3 is the front cover; -1 when unknown). */
    class Picture(val bytes: ByteArray, val type: Int, val width: Int, val height: Int)

    private const val FRONT_COVER = 3
    private const val MAX_BLOCK = 16 * 1024 * 1024

    /** The file's cover: from its FLAC blocks first, else Android's reader. Null if it has none. */
    fun read(context: Context, path: String): Picture? {
        flac(context, path)?.let { return it }
        val retriever = MediaMetadataRetriever()
        return try {
            if (path.startsWith("content://")) retriever.setDataSource(context, Uri.parse(path)) else retriever.setDataSource(path)
            retriever.embeddedPicture?.let { Picture(it, -1, 0, 0) }
        } catch (e: Exception) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    /** Only a FLAC's own picture blocks (no fallback). Null for any other file. */
    fun flac(context: Context, path: String): Picture? = runCatching {
        open(context, path)?.use { flacPicture(it) }
    }.getOrNull()

    private fun open(context: Context, path: String): InputStream? =
        if (path.startsWith("content://")) context.contentResolver.openInputStream(Uri.parse(path))
        else File(path).takeIf { it.isFile }?.inputStream()

    /** Walks the FLAC metadata blocks (past an ID3v2 tag in front, if any) and returns the front
     * cover, else the first picture. Only the metadata at the start of the file is read. */
    internal fun flacPicture(raw: InputStream): Picture? {
        val input = DataInputStream(BufferedInputStream(raw, 64 * 1024))
        val magic = ByteArray(4)
        input.readFully(magic)
        if (magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() && magic[2] == '3'.code.toByte()) {
            // ID3v2 header: 10 bytes, its size is "syncsafe" (7 bits a byte), plus a footer if flagged.
            val rest = ByteArray(6)
            input.readFully(rest)
            val flags = rest[1].toInt() and 0xFF
            val size = ((rest[2].toInt() and 0x7F) shl 21) or ((rest[3].toInt() and 0x7F) shl 14) or
                ((rest[4].toInt() and 0x7F) shl 7) or (rest[5].toInt() and 0x7F)
            skip(input, size + if (flags and 0x10 != 0) 10 else 0)
            input.readFully(magic)
        }
        if (String(magic, Charsets.US_ASCII) != "fLaC") return null
        val pictures = ArrayList<Picture>()
        while (true) {
            val header = input.readUnsignedByte()
            val last = header and 0x80 != 0
            val type = header and 0x7F
            val length = (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
            when {
                length > MAX_BLOCK -> return pictures.best()
                type == 6 -> ByteArray(length).also(input::readFully).let { parsePicture(it) }?.let(pictures::add)
                type == 4 -> ByteArray(length).also(input::readFully).let { vorbisPictures(it) }.let(pictures::addAll)
                else -> skip(input, length)
            }
            // The front cover ends the search early; otherwise keep going to the last block.
            if (last || pictures.any { it.type == FRONT_COVER }) return pictures.best()
        }
    }

    private fun List<Picture>.best(): Picture? = firstOrNull { it.type == FRONT_COVER } ?: firstOrNull()

    /** A FLAC PICTURE block (big-endian): type, MIME, description, size, colours, then the data. */
    private fun parsePicture(block: ByteArray): Picture? = runCatching {
        val d = DataInputStream(block.inputStream())
        val type = d.readInt()
        skip(d, d.readInt()) // MIME type
        skip(d, d.readInt()) // description
        val width = d.readInt()
        val height = d.readInt()
        d.readInt(); d.readInt() // colour depth, indexed colours
        val length = d.readInt()
        if (length <= 0 || length > block.size) return null
        Picture(ByteArray(length).also(d::readFully), type, width, height)
    }.getOrNull()

    /** Covers kept in the Vorbis comments as METADATA_BLOCK_PICTURE (a base64 picture block). */
    private fun vorbisPictures(block: ByteArray): List<Picture> = runCatching {
        fun le(i: Int) = (block[i].toInt() and 0xFF) or ((block[i + 1].toInt() and 0xFF) shl 8) or
            ((block[i + 2].toInt() and 0xFF) shl 16) or ((block[i + 3].toInt() and 0xFF) shl 24)
        var at = 0
        at += 4 + le(at) // vendor
        val count = le(at); at += 4
        val found = ArrayList<Picture>()
        repeat(count) {
            val len = le(at); at += 4
            val comment = String(block, at, len, Charsets.UTF_8); at += len
            val eq = comment.indexOf('=')
            if (eq > 0 && comment.substring(0, eq).equals("METADATA_BLOCK_PICTURE", true)) {
                runCatching { android.util.Base64.decode(comment.substring(eq + 1), android.util.Base64.DEFAULT) }
                    .getOrNull()?.let { parsePicture(it) }?.let(found::add)
            }
        }
        found
    }.getOrDefault(emptyList())

    private fun skip(input: DataInputStream, count: Int) {
        var left = count
        while (left > 0) {
            val skipped = input.skipBytes(left)
            if (skipped <= 0) { input.readByte(); left-- } else left -= skipped
        }
    }
}

/**
 * Lyrics kept inside an audio file: a FLAC's Vorbis comments (LYRICS, UNSYNCEDLYRICS,
 * SYNCEDLYRICS) or an MP3's ID3v2 USLT frame. Lines with [mm:ss] times count as synced.
 */
object EmbeddedLyrics {
    class Lyrics(val plain: String?, val synced: String?)

    private val timed = Regex("""\[\d{1,2}:\d{2}""")

    fun read(context: Context, path: String): Lyrics? = runCatching {
        val stream = if (path.startsWith("content://")) context.contentResolver.openInputStream(Uri.parse(path))
            else File(path).takeIf { it.isFile }?.inputStream()
        stream?.use { text(it) }?.trim()?.takeIf { it.isNotEmpty() }?.let {
            if (timed.containsMatchIn(it)) Lyrics(null, it) else Lyrics(it, null)
        }
    }.getOrNull()

    private fun text(raw: InputStream): String? {
        val input = DataInputStream(BufferedInputStream(raw, 64 * 1024))
        val magic = ByteArray(4)
        input.readFully(magic)
        if (magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() && magic[2] == '3'.code.toByte()) {
            val rest = ByteArray(6)
            input.readFully(rest)
            val major = magic[3].toInt()
            val size = syncsafe(rest, 2)
            if (size in 1..(32 * 1024 * 1024)) {
                val tag = ByteArray(size).also(input::readFully)
                id3Lyrics(tag, major)?.let { return it }
            }
            input.readFully(magic)
        }
        if (String(magic, Charsets.US_ASCII) != "fLaC") return null
        while (true) {
            val header = input.readUnsignedByte()
            val length = (input.readUnsignedByte() shl 16) or (input.readUnsignedByte() shl 8) or input.readUnsignedByte()
            if (header and 0x7F == 4) return vorbisLyrics(ByteArray(length).also(input::readFully))
            var left = length
            while (left > 0) { val s = input.skipBytes(left); if (s <= 0) { input.readByte(); left-- } else left -= s }
            if (header and 0x80 != 0) return null
        }
    }

    private fun syncsafe(b: ByteArray, at: Int) = ((b[at].toInt() and 0x7F) shl 21) or ((b[at + 1].toInt() and 0x7F) shl 14) or
        ((b[at + 2].toInt() and 0x7F) shl 7) or (b[at + 3].toInt() and 0x7F)

    /** The first USLT frame of an ID3v2.3/2.4 tag body. */
    private fun id3Lyrics(tag: ByteArray, major: Int): String? {
        var at = 0
        while (at + 10 <= tag.size) {
            val id = String(tag, at, 4, Charsets.ISO_8859_1)
            if (id[0] == '\u0000') return null
            val size = if (major >= 4) syncsafe(tag, at + 4) else
                ((tag[at + 4].toInt() and 0xFF) shl 24) or ((tag[at + 5].toInt() and 0xFF) shl 16) or
                    ((tag[at + 6].toInt() and 0xFF) shl 8) or (tag[at + 7].toInt() and 0xFF)
            val body = at + 10
            if (size <= 0 || body + size > tag.size) return null
            if (id == "USLT" && size > 4) {
                val encoding = tag[body].toInt()
                val charset = when (encoding) { 1 -> Charsets.UTF_16; 2 -> Charsets.UTF_16BE; 3 -> Charsets.UTF_8; else -> Charsets.ISO_8859_1 }
                val wide = encoding == 1 || encoding == 2
                // After the encoding byte and the language: a description ending in a zero (two for UTF-16).
                var i = body + 4
                val end = body + size
                if (wide) { while (i + 1 < end && !(tag[i].toInt() == 0 && tag[i + 1].toInt() == 0)) i += 2; i += 2 }
                else { while (i < end && tag[i].toInt() != 0) i++; i += 1 }
                if (i < end) return String(tag, i, end - i, charset).trimEnd('\u0000')
            }
            at = body + size
        }
        return null
    }

    private fun vorbisLyrics(block: ByteArray): String? = runCatching {
        fun le(i: Int) = (block[i].toInt() and 0xFF) or ((block[i + 1].toInt() and 0xFF) shl 8) or
            ((block[i + 2].toInt() and 0xFF) shl 16) or ((block[i + 3].toInt() and 0xFF) shl 24)
        var at = 0
        at += 4 + le(at)
        val count = le(at); at += 4
        val found = HashMap<String, String>()
        repeat(count) {
            val len = le(at); at += 4
            val comment = String(block, at, len, Charsets.UTF_8); at += len
            val eq = comment.indexOf('=')
            if (eq > 0) {
                val key = comment.substring(0, eq).uppercase()
                if (key == "LYRICS" || key == "UNSYNCEDLYRICS" || key == "SYNCEDLYRICS") found.putIfAbsent(key, comment.substring(eq + 1))
            }
        }
        found["SYNCEDLYRICS"] ?: found["LYRICS"] ?: found["UNSYNCEDLYRICS"]
    }.getOrNull()
}
