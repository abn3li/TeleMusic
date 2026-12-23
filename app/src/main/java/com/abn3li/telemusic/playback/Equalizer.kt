package com.abn3li.telemusic.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import com.abn3li.telemusic.data.settings.EqualizerBands
import com.abn3li.telemusic.data.settings.EqualizerSettings
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Ten peaking filters in front of Android's normal output, and the level [volume] gives the song.
 * While nothing is changed the music's own buffers go straight through, untouched and at no cost.
 *
 * What the bands raise is taken off the overall level. Filters still reshape the wave, so the peaks of
 * a loud song can come out higher than they went in: a limiter holds those down. Every change glides
 * over a few hundredths of a second, which keeps turning it on, off or dragging a band free of clicks.
 * Used from the playback thread only.
 */
@UnstableApi
internal class Equalizer(private val volume: SongVolume, private val wanted: () -> EqualizerSettings?) {
    private val bands = EqualizerBands.frequencies.size
    private var rate = 0
    private var channels = 0
    private var encoding = Format.NO_VALUE

    private var applied: EqualizerSettings? = null
    private val target = DoubleArray(bands)
    private val current = DoubleArray(bands)
    private var targetLevel = 0.0
    // What the bands take off the level, and what the song's own loudness asks for, in dB.
    private var headroom = 0.0
    var songLevel = 0.0
        private set
    private var currentLevel = 0.0
    private var level = 1.0
    // Where the level was: it slides from there to [level] over the next chunk.
    private var levelFrom = 1.0
    private var fresh = true

    // Per band: b0, b1, b2, a1, a2 (already divided by a0).
    private val coefficients = DoubleArray(bands * 5)
    // Per band and channel: the last two samples in and the last two out. Kept up to date at 0 dB too, so
    // a band sets in and lets go without a tick.
    private var memory = DoubleArray(0)
    private var limit = 1.0
    // The music went by untouched until now, so what the memory holds is old.
    private var passedBy = false
    private var samples = DoubleArray(0)

    private var output: ByteBuffer = ByteBuffer.allocateDirect(0).order(ByteOrder.nativeOrder())
    // The buffer the output is still taking: it has to be offered the same one until it's done with it.
    private var pending: ByteBuffer? = null
    private var pendingUntouched = false

    fun configure(format: Format) {
        val newRate = format.sampleRate
        val newChannels = format.channelCount
        val pcm = format.pcmEncoding.takeIf { MimeTypes.AUDIO_RAW == format.sampleMimeType && it in SUPPORTED } ?: Format.NO_VALUE
        if (newRate == rate && newChannels == channels && pcm == encoding) return
        rate = newRate
        channels = newChannels
        encoding = pcm
        memory = DoubleArray(bands * maxOf(channels, 0) * 4)
        samples = DoubleArray(CHUNK * maxOf(channels, 0))
        applied = null
        target.fill(0.0)
        targetLevel = 0.0
        headroom = 0.0
        volume.flush()
        fresh = true
    }

    /** Playback jumped or stopped: whatever comes next starts clean, already at the chosen sound. */
    fun flush() {
        pending = null
        memory.fill(0.0)
        volume.flush()
        fresh = true
    }

    /** Hands [input] on through [sink], equalized when there's something to do. Same contract as the sink's own. */
    fun feed(input: ByteBuffer, sink: (ByteBuffer) -> Boolean): Boolean {
        if (pending !== input) {
            pendingUntouched = !prepare(input)
            if (!pendingUntouched) process(input)
            passedBy = pendingUntouched
            pending = input
        }
        if (!sink(if (pendingUntouched) input else output)) return false
        if (!pendingUntouched) input.position(input.limit())
        pending = null
        return true
    }

    /** Takes in the latest settings; false when the music should pass as it is. */
    private fun prepare(input: ByteBuffer): Boolean {
        if (encoding == Format.NO_VALUE || rate <= 0 || channels <= 0) return false
        songLevel = volume.next(input, rate, channels, encoding)
        val settings = wanted()?.takeIf { it.changesSound }
        if (settings != applied) {
            applied = settings
            val gains = settings?.gains
            for (band in 0 until bands) {
                // A band the song's rate can't carry is left alone.
                target[band] = if (gains == null || EqualizerBands.frequencies[band] >= rate * 0.45) 0.0 else gains[band].toDouble()
            }
            headroom = highestBoost()
        }
        targetLevel = songLevel - headroom
        if (fresh) {
            fresh = false
            target.copyInto(current)
            currentLevel = targetLevel
            updateFilters()
            levelFrom = level
        }
        return targetLevel != 0.0 || currentLevel != 0.0 || limit < 1.0 || target.any { it != 0.0 } || current.any { it != 0.0 } ||
            (0 until bands * channels).any { !settled(it * 4) }
    }

    private fun process(input: ByteBuffer) {
        val bytesPerSample = bytesPerSample()
        val source = input.duplicate().order(ByteOrder.nativeOrder())
        val size = source.remaining()
        if (output.capacity() < size) output = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        output.clear()
        var left = size / (bytesPerSample * channels)
        while (left > 0) {
            val frames = minOf(left, CHUNK)
            val count = frames * channels
            glide()
            read(source, count)
            if (passedBy) {
                // As if the music had stood at its first sample: the filters set in without a tick.
                for (slot in memory.indices) memory[slot] = samples[slot / 4 % channels]
                passedBy = false
            }
            filter(frames)
            write(count)
            left -= frames
        }
        output.flip()
    }

    /** Moves one small step towards the chosen sound. */
    private fun glide() {
        var moved = false
        for (band in 0 until bands) if (current[band] != target[band]) {
            current[band] = step(current[band], target[band])
            moved = true
        }
        if (currentLevel != targetLevel) {
            // Going down it leads: bands next to each other add up, and rise faster than any one of them.
            currentLevel = if (targetLevel < currentLevel) maxOf(targetLevel, currentLevel - STEP_DB * 2) else step(currentLevel, targetLevel)
            moved = true
        }
        if (moved) updateFilters()
    }

    private fun step(from: Double, to: Double) = if (abs(to - from) <= STEP_DB) to else if (to > from) from + STEP_DB else from - STEP_DB

    private fun updateFilters() {
        level = 10.0.pow(currentLevel / 20)
        for (band in 0 until bands) {
            val a = 10.0.pow(current[band] / 40)
            val w = 2 * PI * EqualizerBands.frequencies[band] / rate
            val alpha = sin(w) / (2 * WIDTH_Q)
            val a0 = 1 + alpha / a
            val at = band * 5
            coefficients[at] = (1 + alpha * a) / a0
            coefficients[at + 1] = -2 * cos(w) / a0
            coefficients[at + 2] = (1 - alpha * a) / a0
            coefficients[at + 3] = coefficients[at + 1]
            coefficients[at + 4] = (1 - alpha / a) / a0
        }
    }

    private fun filter(frames: Int) {
        val end = frames * channels
        if (levelFrom == level) for (i in 0 until end) samples[i] *= level
        else {
            val change = (level - levelFrom) / frames
            for (frame in 0 until frames) {
                val now = levelFrom + change * (frame + 1)
                for (channel in 0 until channels) samples[frame * channels + channel] *= now
            }
            levelFrom = level
        }
        for (band in 0 until bands) {
            val at = band * 5
            val b0 = coefficients[at]; val b1 = coefficients[at + 1]; val b2 = coefficients[at + 2]
            val a1 = coefficients[at + 3]; val a2 = coefficients[at + 4]
            for (channel in 0 until channels) {
                val slot = (band * channels + channel) * 4
                if (current[band] == 0.0 && settled(slot)) {
                    val last = samples[end - channels + channel]
                    val before = if (frames > 1) samples[end - channels * 2 + channel] else memory[slot]
                    memory[slot] = last; memory[slot + 1] = before
                    memory[slot + 2] = last; memory[slot + 3] = before
                    continue
                }
                var x1 = memory[slot]
                var x2 = memory[slot + 1]
                var y1 = memory[slot + 2]
                var y2 = memory[slot + 3]
                var i = channel
                while (i < end) {
                    val x = samples[i]
                    val y = b0 * x + b1 * x1 + b2 * x2 - a1 * y1 - a2 * y2
                    x2 = x1
                    x1 = x
                    y2 = y1
                    y1 = y
                    samples[i] = y
                    i += channels
                }
                memory[slot] = x1
                memory[slot + 1] = x2
                // In silence what's left fades towards numbers too small to be worth working on.
                memory[slot + 2] = if (abs(y1) < SILENT) 0.0 else y1
                memory[slot + 3] = if (abs(y2) < SILENT) 0.0 else y2
            }
        }
        holdPeaks(frames)
    }

    /** What goes in comes out: the band at [slot] has nothing left to add. */
    private fun settled(slot: Int) =
        abs(memory[slot] - memory[slot + 2]) < SETTLED && abs(memory[slot + 1] - memory[slot + 3]) < SETTLED

    /** Turns down at once for a peak past full scale, and back up over about half a second. */
    private fun holdPeaks(frames: Int) {
        val release = 2.0 / rate
        for (frame in 0 until frames) {
            val at = frame * channels
            var peak = 0.0
            for (channel in 0 until channels) peak = maxOf(peak, abs(samples[at + channel]))
            if (limit < 1.0) limit = if (limit > 0.99999) 1.0 else limit + (1.0 - limit) * release
            if (peak * limit > 1.0) limit = 1.0 / peak
            if (limit < 1.0) for (channel in 0 until channels) samples[at + channel] *= limit
        }
    }

    /** The most any frequency is raised once the bands add up, in dB. */
    private fun highestBoost(): Double {
        if (target.all { it <= 0.0 }) return 0.0
        var highest = 0.0
        val top = minOf(20_000.0, rate * 0.49)
        for (point in 0..PEAK_POINTS) {
            val w = 2 * PI * 20.0 * (top / 20.0).pow(point.toDouble() / PEAK_POINTS) / rate
            var total = 0.0
            for (band in 0 until bands) if (target[band] != 0.0) total += response(band, w)
            if (total > highest) highest = total
        }
        return highest
    }

    /** What one band at its chosen gain does at the angular frequency [w], in dB. */
    private fun response(band: Int, w: Double): Double {
        val a = 10.0.pow(target[band] / 40)
        val center = 2 * PI * EqualizerBands.frequencies[band] / rate
        val alpha = sin(center) / (2 * WIDTH_Q)
        // Both halves share the real part; only the imaginary one carries the gain.
        val real = (cos(w) - cos(center)).pow(2)
        val imaginary = sin(w).pow(2) * alpha * alpha
        return 10 * log10((real + imaginary * a * a) / (real + imaginary / (a * a)))
    }

    private fun bytesPerSample() = when (encoding) {
        C.ENCODING_PCM_16BIT -> 2
        C.ENCODING_PCM_24BIT -> 3
        else -> 4
    }

    private fun read(from: ByteBuffer, count: Int) {
        when (encoding) {
            C.ENCODING_PCM_16BIT -> for (i in 0 until count) samples[i] = from.short / 32768.0
            C.ENCODING_PCM_24BIT -> for (i in 0 until count) {
                val low = from.get().toInt() and 0xFF
                val middle = from.get().toInt() and 0xFF
                samples[i] = ((from.get().toInt() shl 16) or (middle shl 8) or low) / 8388608.0
            }
            C.ENCODING_PCM_32BIT -> for (i in 0 until count) samples[i] = from.int / 2147483648.0
            else -> for (i in 0 until count) samples[i] = from.float.toDouble()
        }
    }

    private fun write(count: Int) {
        when (encoding) {
            C.ENCODING_PCM_16BIT -> for (i in 0 until count)
                output.putShort((samples[i] * 32768.0).roundToInt().coerceIn(-32768, 32767).toShort())
            C.ENCODING_PCM_24BIT -> for (i in 0 until count) {
                val value = (samples[i] * 8388608.0).roundToInt().coerceIn(-8388608, 8388607)
                output.put(value.toByte()).put((value shr 8).toByte()).put((value shr 16).toByte())
            }
            // Rounding to an Int stops at the ends of its range by itself.
            C.ENCODING_PCM_32BIT -> for (i in 0 until count) output.putInt((samples[i] * 2147483648.0).roundToInt())
            else -> for (i in 0 until count) output.putFloat(samples[i].toFloat())
        }
    }

    private companion object {
        val SUPPORTED = setOf(C.ENCODING_PCM_16BIT, C.ENCODING_PCM_24BIT, C.ENCODING_PCM_32BIT, C.ENCODING_PCM_FLOAT)
        /** One octave wide, the distance between two bands. */
        const val WIDTH_Q = 1.41
        const val CHUNK = 128
        const val STEP_DB = 0.5
        const val PEAK_POINTS = 96
        const val SILENT = 1e-15
        const val SETTLED = 1e-7
    }
}
