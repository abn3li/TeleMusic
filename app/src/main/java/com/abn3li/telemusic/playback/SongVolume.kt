package com.abn3li.telemusic.playback

import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.tan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch

/** How loud one copy of a song is: [lufs] over its whole length, [peak] its highest sample (1 is full
 * scale), [seconds] how much of it was heard to tell. */
class Loudness(val lufs: Double, val peak: Double, val seconds: Int, val complete: Boolean)

/** One play of one copy of a song: [copy] tells its saved FLAC, its stream and its file apart (see
 * [LoudnessStore.copy]). [lengthMs] is 0 until the player knows it. */
internal class PlayingSong(val id: String, val copy: String, val play: String, val lengthMs: Long) {
    fun sameAs(other: PlayingSong) = id == other.id && copy == other.copy && play == other.play
}

/**
 * What was measured so far, in a small file that's only ever added to: one line per measurement, the
 * last one of a song counts. Read when Volume Normalization first needs it.
 */
class LoudnessStore(private val file: File, private val scope: CoroutineScope) {
    private var known: HashMap<String, Loudness>? = null
    @OptIn(ExperimentalCoroutinesApi::class)
    private val writing = Dispatchers.IO.limitedParallelism(1)

    @Synchronized fun of(id: String, copy: String): Loudness? = load()["$id|$copy"]

    /** Reads the file ahead, so the first song doesn't wait for it. */
    @Synchronized fun warm() { load() }

    @Synchronized fun clear() {
        known = HashMap()
        scope.launch(writing) { file.delete() }
    }

    /** This copy's own, or else another copy's: they're rarely far apart. Another stream doesn't
     * count: that's the music video in place of the song, or the other way round. */
    @Synchronized fun closest(id: String, copy: String): Loudness? = of(id, copy) ?: load().entries
        .filter { it.key.startsWith("$id|") }
        .map { kindOf(it.key.substringAfter('|')) to it.value }
        .filter { (kind, _) -> kind != STREAM || kindOf(copy) != STREAM }
        .minByOrNull { (kind, _) -> KINDS.indexOf(kind) }?.second

    @Synchronized fun save(id: String, copy: String, loudness: Loudness) {
        load()["$id|$copy"] = loudness
        val line = line("$id|$copy", loudness)
        scope.launch(writing) { runCatching { file.appendText(line) }.onFailure { Log.w(TAG, "not saved", it) } }
    }

    private fun load(): HashMap<String, Loudness> {
        known?.let { return it }
        val read = HashMap<String, Loudness>()
        var lines = 0
        runCatching {
            if (file.exists()) file.forEachLine { text ->
                lines++
                val parts = text.split(' ')
                if (parts.size != 5) return@forEachLine
                val lufs = parts[1].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                val peak = parts[2].toDoubleOrNull()?.takeIf { it.isFinite() } ?: return@forEachLine
                read[parts[0]] = Loudness(lufs, peak, parts[3].toIntOrNull() ?: return@forEachLine, parts[4] == "1")
            }
        }.onFailure { Log.w(TAG, "not read", it) }
        known = read
        if (lines > read.size * 2 + 200) {
            val text = read.entries.joinToString("") { line(it.key, it.value) }
            scope.launch(writing) {
                runCatching {
                    val fresh = File(file.path + ".new")
                    fresh.writeText(text)
                    if (!fresh.renameTo(file)) fresh.delete()
                }
            }
        }
        return read
    }

    private fun line(key: String, value: Loudness) =
        "$key ${value.lufs.toFloat()} ${value.peak.toFloat()} ${value.seconds} ${if (value.complete) 1 else 0}\n"

    companion object {
        private const val TAG = "LoudnessStore"
        const val FILE = "file"
        const val STREAM = "stream"
        const val UPGRADE = "upgrade"
        private val KINDS = listOf(FILE, STREAM, UPGRADE)

        /** A copy's name: its kind, and [which] of that kind when that's known. */
        fun copy(kind: String, which: Any?) = if (which == null) kind else "$kind:$which"
        private fun kindOf(copy: String) = copy.substringBefore(':')
    }
}

/**
 * Volume Normalization for one player: how far to turn the song up or down, and the measuring of songs
 * whose loudness isn't known yet. While it's off, and for a song already measured, nothing is worked
 * out. A song's level is chosen as it starts and stays: a song heard for the first time plays as it
 * is. Used from the playback thread only.
 */
@UnstableApi
internal class SongVolume(private val store: LoudnessStore, private val wanted: () -> Boolean, private val playing: () -> PlayingSong?) {
    private var song: PlayingSong? = null
    // Playback started anew or jumped: whose sound comes next is looked at again.
    private var restarted = true
    private var on = false
    private var chosen: Loudness? = null
    private var meter: LoudnessMeter? = null
    // Playback jumped while measuring: a part heard twice would count as two.
    private var jumped = false

    /** The next buffer is about to play: its level in dB. */
    fun next(input: ByteBuffer, rate: Int, channels: Int, encoding: Int): Double {
        val active = wanted()
        if (!active && !on) return 0.0
        if (restarted || active != on) {
            restarted = false
            choose(active)
        }
        meter?.let {
            it.hear(input, rate, channels, encoding)
            if (it.seconds >= ENOUGH_S) keep(complete = true)
        }
        return chosen?.let(::levelFor) ?: 0.0
    }

    fun flush() {
        keep(complete = false)
        meter?.let { if (it.seconds > 0) jumped = true; it.gap() }
        restarted = true
    }

    /** The song played to its end. That's all of it only when measuring went on from its start:
     * it can begin part way too, with a better copy taking over or the switch turned on. */
    fun ended() {
        val lengthMs = playing()?.takeIf { song?.sameAs(it) == true }?.lengthMs ?: 0L
        val heardMs = (meter?.seconds ?: 0) * 1000L
        keep(complete = !jumped && lengthMs > 0 && heardMs >= lengthMs * NEARLY_ALL)
    }

    private fun choose(active: Boolean) {
        val now = playing()
        val before = song
        val same = active && on && now != null && before != null && now.id == before.id && now.play == before.play
        if (same && now!!.copy == before!!.copy) return
        if (!active || now == null) {
            meter = null
            chosen = null
        } else {
            val own = store.of(now.id, now.copy)
            // A better copy taking over mid-song goes on at the level the song had.
            if (!same) chosen = own ?: store.closest(now.id, now.copy)
            else if (chosen != null && own != null) chosen = own
            meter = if (own?.complete == true) null else LoudnessMeter()
            jumped = false
        }
        song = now
        on = active
    }

    private fun keep(complete: Boolean) {
        val heard = meter ?: return
        val now = song ?: return
        val seconds = heard.seconds
        if (complete) meter = null
        if (seconds < LEAST_S) return
        val before = store.of(now.id, now.copy)
        if (before != null && (before.complete || !complete && seconds < before.seconds + WORTH_S)) return
        val lufs = heard.loudness() ?: return
        store.save(now.id, now.copy, Loudness(lufs, heard.peak, seconds, complete))
    }

    companion object {
        /** What songs are brought to. */
        private const val TARGET_LUFS = -14.0
        private const val MOST_UP_DB = 6.0
        private const val MOST_DOWN_DB = -12.0
        private const val PEAK_ROOM_DB = -0.5
        private const val LEAST_S = 30
        private const val ENOUGH_S = 150
        private const val WORTH_S = 10
        private const val NEARLY_ALL = 0.9

        /** Loud songs go down; quiet ones go up only as far as their peaks have room. */
        fun levelFor(loudness: Loudness): Double {
            val wanted = (TARGET_LUFS - loudness.lufs).coerceIn(MOST_DOWN_DB, MOST_UP_DB)
            if (wanted <= 0) return wanted
            val room = PEAK_ROOM_DB - 20 * log10(loudness.peak.coerceAtLeast(1e-4))
            return minOf(wanted, room.coerceAtLeast(0.0))
        }
    }
}

/** Loudness the way broadcasters measure it (ITU-R BS.1770): weighted like the ear hears, over blocks of
 * 0.4 s, leaving out the silent and much quieter ones. */
@UnstableApi
internal class LoudnessMeter {
    private var rate = 0
    private var channels = 0
    // Both filters, b0 b1 b2 a1 a2 each, and per channel their last two states.
    private val shelf = DoubleArray(5)
    private val pass = DoubleArray(5)
    private var memory = DoubleArray(0)
    // Mean power of every 0.1 s; a block is four of them in a row. A jump in playback leaves a NaN.
    private var steps = DoubleArray(1024)
    private var count = 0
    private var stepFrames = 0
    private var frames = 0
    private var sum = 0.0
    private var played = 0

    var peak = 0.0
        private set
    val seconds: Int get() = played / 10

    fun hear(input: ByteBuffer, rate: Int, channels: Int, encoding: Int) {
        if (rate <= 0 || channels <= 0) return
        if (rate != this.rate || channels != this.channels) configure(rate, channels)
        val source = input.duplicate().order(ByteOrder.nativeOrder())
        val size = when (encoding) {
            C.ENCODING_PCM_16BIT -> 2
            C.ENCODING_PCM_24BIT -> 3
            C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT -> 4
            else -> return
        }
        repeat(source.remaining() / (size * channels)) {
            for (channel in 0 until channels) {
                val sample = when (encoding) {
                    C.ENCODING_PCM_16BIT -> source.short / 32768.0
                    C.ENCODING_PCM_24BIT -> {
                        val low = source.get().toInt() and 0xFF
                        val middle = source.get().toInt() and 0xFF
                        ((source.get().toInt() shl 16) or (middle shl 8) or low) / 8388608.0
                    }
                    C.ENCODING_PCM_32BIT -> source.int / 2147483648.0
                    else -> source.float.toDouble()
                }
                val height = abs(sample)
                if (height > peak) peak = height
                val weighted = filter(pass, filter(shelf, sample, channel * 4), channel * 4 + 2)
                sum += weighted * weighted
            }
            if (++frames == stepFrames) {
                // One channel plays from both sides.
                add(sum / frames * if (channels == 1) 2 else 1)
                played++
                frames = 0
                sum = 0.0
            }
        }
        // In silence what's left fades towards numbers too small to be worth working on.
        for (i in memory.indices) if (abs(memory[i]) < 1e-15) memory[i] = 0.0
    }

    /** What comes next doesn't follow on from what was heard. */
    fun gap() {
        memory.fill(0.0)
        frames = 0
        sum = 0.0
        if (count > 0 && !steps[count - 1].isNaN()) add(Double.NaN)
    }

    /** Null when all of it was silent. */
    fun loudness(): Double? {
        val blocks = DoubleArray((count - 3).coerceAtLeast(0)) { (steps[it] + steps[it + 1] + steps[it + 2] + steps[it + 3]) / 4 }
        val heard = blocks.filter { !it.isNaN() && it > power(-70.0) }
        if (heard.isEmpty()) return null
        val least = heard.average() / 10
        return -0.691 + 10 * log10(heard.filter { it > least }.average())
    }

    private fun power(lufs: Double) = 10.0.pow((lufs + 0.691) / 10)

    private fun add(value: Double) {
        if (count == steps.size) steps = steps.copyOf(count * 2)
        steps[count++] = value
    }

    private fun filter(c: DoubleArray, x: Double, at: Int): Double {
        val y = c[0] * x + memory[at]
        memory[at] = c[1] * x - c[3] * y + memory[at + 1]
        memory[at + 1] = c[2] * x - c[4] * y
        return y
    }

    private fun configure(newRate: Int, newChannels: Int) {
        rate = newRate
        channels = newChannels
        memory = DoubleArray(channels * 4)
        stepFrames = (rate / 10).coerceAtLeast(1)
        gap()
        // The two filters of the standard, worked out for this rate.
        val k1 = tan(PI * 1681.974450955533 / rate)
        val q1 = 0.7071752369554196
        val high = 10.0.pow(3.999843853973347 / 20)
        val band = high.pow(0.4996667741545416)
        val a = 1 + k1 / q1 + k1 * k1
        shelf[0] = (high + band * k1 / q1 + k1 * k1) / a
        shelf[1] = 2 * (k1 * k1 - high) / a
        shelf[2] = (high - band * k1 / q1 + k1 * k1) / a
        shelf[3] = 2 * (k1 * k1 - 1) / a
        shelf[4] = (1 - k1 / q1 + k1 * k1) / a
        val k2 = tan(PI * 38.13547087602444 / rate)
        val q2 = 0.5003270373238773
        val b = 1 + k2 / q2 + k2 * k2
        pass[0] = 1.0
        pass[1] = -2.0
        pass[2] = 1.0
        pass[3] = 2 * (k2 * k2 - 1) / b
        pass[4] = (1 - k2 / q2 + k2 * k2) / b
    }
}
