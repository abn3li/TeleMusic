package com.abn3li.telemusic.data.telegram

import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.TreeMap
import java.util.zip.CRC32

/**
 * Makes a database folder left by an earlier version of the app safe to open. Earlier versions
 * shipped a newer TDLib, and this one stops the whole app on data saved by a newer one. Only the
 * sign-in is carried over, as its format is the same in both; chats and messages load again from
 * Telegram. Downloaded songs sit in the same folder and aren't touched.
 *
 * Runs once per folder, before TDLib opens it.
 */
internal object TdlibSession {
    private const val TAG = "TelegramLogin"
    private const val MARKER = "session_ready"

    // TDLib's log: size, id, type, flags, extra, then the data and a checksum.
    private const val HEADER_SIZE = 28
    private const val MIN_SIZE = HEADER_SIZE + 4
    private const val MAX_SIZE = 1 shl 24
    private const val TYPE_EMPTY = -2
    private const val TYPE_ENCRYPTED = -3
    private const val TYPE_KEY_VALUE = 0x4327
    private const val FLAG_REWRITE = 1

    // The account, its data centre, and the key held with each data centre (auth1, auth2...).
    private val SIGN_IN_KEY = Regex("auth|my_id|main_dc_id|auth[0-9]+")

    private class Event(val type: Int, val data: ByteArray)

    fun prepare(folder: File) {
        val marker = File(folder, MARKER)
        if (marker.exists()) return
        folder.mkdirs()
        val log = File(folder, "td.binlog")
        val rebuilt = File(folder, "td.binlog.new")
        // TDLib swaps its log for a rebuilt one; closed half way, only the rebuilt one is left.
        val saved = log.takeIf { it.exists() } ?: rebuilt.takeIf { it.exists() }
        if (saved != null) {
            val signIn = try {
                signInOnly(saved.readBytes())
            } catch (e: Exception) {
                Log.w(TAG, "saved sign-in unreadable: ${e.javaClass.simpleName}")
                null
            }
            val kept = File(folder, "td.binlog.kept")
            val written = signIn != null && runCatching {
                FileOutputStream(kept).use { it.write(signIn); it.fd.sync() }
            }.isSuccess
            folder.listFiles { file -> file.name.startsWith("db.sqlite") }?.forEach { it.delete() }
            // With nothing to carry over the log goes too, and the app asks to sign in again.
            if (!written || !kept.renameTo(log)) { log.delete(); kept.delete() }
            rebuilt.delete()
            Log.i(TAG, "saved sign-in carried over: ${written && log.exists()}")
        }
        runCatching { marker.createNewFile() }
    }

    /** A log holding only the sign-in of [log], or null when it has no finished one. */
    internal fun signInOnly(log: ByteArray): ByteArray? {
        val kept = LinkedHashMap<String, Pair<String, ByteArray>>()
        for (event in events(log)) {
            if (event.type != TYPE_KEY_VALUE) continue
            val data = ByteBuffer.wrap(event.data)
            val key = readString(data)
            if (SIGN_IN_KEY.matches(key)) kept[key] = readString(data) to event.data
        }
        if (kept["auth"]?.first != "ok") return null
        val centre = kept["main_dc_id"]?.first ?: return null
        if ("auth$centre" !in kept) return null

        val out = ByteBuffer.allocate(kept.values.sumOf { it.second.size + MIN_SIZE }).order(ByteOrder.LITTLE_ENDIAN)
        kept.values.forEachIndexed { index, (_, data) ->
            val start = out.position()
            out.putInt(data.size + MIN_SIZE).putLong(index + 1L).putInt(TYPE_KEY_VALUE).putInt(0).putLong(0L).put(data)
            out.putInt(checksum(out.array(), start, HEADER_SIZE + data.size))
        }
        return out.array()
    }

    /** What the log adds up to: a later event can replace or empty an earlier one by its id. Stops
     * at an unfinished or damaged end, as TDLib does. */
    private fun events(log: ByteArray): Collection<Event> {
        val events = TreeMap<Long, Event>()
        val buffer = ByteBuffer.wrap(log).order(ByteOrder.LITTLE_ENDIAN)
        var start = 0
        while (log.size - start >= MIN_SIZE) {
            val size = buffer.getInt(start)
            if (size < MIN_SIZE || size > MAX_SIZE || size > log.size - start) break
            if (buffer.getInt(start + size - 4) != checksum(log, start, size - 4)) break
            val id = buffer.getLong(start + 4)
            val type = buffer.getInt(start + 12)
            val rewrites = buffer.getInt(start + 16) and FLAG_REWRITE != 0
            check(type != TYPE_ENCRYPTED) { "encrypted" }
            if (type >= 0) {
                events[id] = Event(type, log.copyOfRange(start + HEADER_SIZE, start + size - 4))
            } else if (type == TYPE_EMPTY && rewrites) {
                events.remove(id)
            }
            start += size
        }
        return events.values
    }

    /** One of TDLib's strings: its length in one byte, or 254 and three; padded to four bytes. */
    private fun readString(data: ByteBuffer): String {
        val start = data.position()
        fun byte() = data.get().toInt() and 0xFF
        val first = byte()
        val length = if (first < 254) first else {
            check(first == 254) { "string too long" }
            byte() or (byte() shl 8) or (byte() shl 16)
        }
        val bytes = ByteArray(length).also { data.get(it) }
        data.position(start + (data.position() - start + 3) / 4 * 4)
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun checksum(bytes: ByteArray, start: Int, length: Int): Int =
        CRC32().apply { update(bytes, start, length) }.value.toInt()
}
