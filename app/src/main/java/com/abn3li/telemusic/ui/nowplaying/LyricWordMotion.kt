package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import kotlin.math.round

// Past the line's edges: a strip at the start or end of a line reaches this far out.
private const val FAR = 100_000f

// A word rises over its own length (kept between these), stays up while it's sung, and settles
// back over RISE_MS once it's done.
private const val RISE_MS = 700f
private const val RISE_MIN_MS = 250f
// Quick words rise only part of the way; words held this long rise all the way.
private const val LIFT_FLOOR = 0.25f
private const val LIFT_QUICK_MS = 150f
private const val LIFT_HELD_MS = 900f

// Growing words: each letter swells and rises in turn, a little after the one before it.
private const val GROW_MAX_CHARS = 7
private const val GROW_STAGGER = 0.09f
private const val GROW_SPAN = 1.5f
private const val GROW_IN = 0.25f
private const val GROW_HOLD = 0.30f
private const val GROW_OUT = 0.75f
private const val GROW_SCALE_RANGE = 0.08f
private const val GROW_DECAY = 0.5f
// How far the letters spread apart as they swell, in ems, so they don't run into each other.
private const val GROW_SPREAD_EM = 0.72f

private fun smooth(t: Float): Float = t * t * (3f - 2f * t)

/**
 * One sung word of a word-timed line: its characters [startChar] until [endChar] (the space after
 * it included), sung from [startMs] until [endMs]. [letters] > 0 for a long-held word whose
 * letters grow one by one: how many there are.
 */
internal class MotionWord(val startChar: Int, val endChar: Int, val startMs: Long, val endMs: Long, val letters: Int) {
    private val held = (endMs - startMs).toFloat().coerceAtLeast(1f)

    /** How high the word rises, 0..1 of the full lift: a quick word less, a held one all the way. */
    private val height = LIFT_FLOOR + (1f - LIFT_FLOOR) * smooth(((held - LIFT_QUICK_MS) / (LIFT_HELD_MS - LIFT_QUICK_MS)).coerceIn(0f, 1f))

    fun lift(positionMs: Long): Float {
        val rising = ((positionMs - startMs) / held.coerceIn(RISE_MIN_MS, RISE_MS)).coerceIn(0f, 1f)
        return height * smooth(minOf(rising, settling(positionMs)))
    }

    /** 1 while the word is up, easing to 0 as it settles after it's sung. */
    fun settling(positionMs: Long): Float = (1f - (positionMs - endMs) / RISE_MS).coerceIn(0f, 1f)

    // Each growing letter's peak: how much it swells, rises (in full lifts) and spreads (in ems).
    // The longer the word is held, the more; the first letters a little more than the last.
    private val swell = FloatArray(letters)
    private val rise = FloatArray(letters)
    private val spread = FloatArray(letters)

    init {
        if (letters > 0) {
            val earned = ((held - 400f) / 2600f).coerceIn(0f, 1f).let { it * it * it }
            val base = if (letters <= 3) 0.05f else 0.04f
            val pace = (held / 2000f).coerceIn(0.3f, 1f)
            for (i in 0 until letters) {
                val place = if (letters > 1) i.toFloat() / (letters - 1) else 0f
                val scale = 1f + base + earned * (1f - place * GROW_DECAY) * GROW_SCALE_RANGE
                swell[i] = scale * 0.98f
                rise[i] = (scale - 1f) / 0.1f * pace
                spread[i] = ((i + 0.5f) / letters - 0.5f) * 2f * (scale - 1f) * GROW_SPREAD_EM
            }
        }
    }

    /** Until when the word still moves. */
    val restsAtMs: Long = maxOf(endMs + RISE_MS.toLong(), if (letters > 0) startMs + (held * ((letters - 1) * GROW_STAGGER + GROW_SPAN)).toLong() else 0L)

    /** Letter [i] of a growing word at [positionMs] into [out]: scale, rise (in full lifts), spread (in ems). */
    fun letterAt(i: Int, positionMs: Long, out: FloatArray) {
        val phase = ((positionMs - startMs - i * held * GROW_STAGGER) / (held * GROW_SPAN)).coerceIn(0f, 1f)
        val peakScale = swell[i]
        val peakRise = rise[i]
        val peakSpread = spread[i]
        when {
            phase <= 0f -> { out[0] = 1f; out[1] = 0f; out[2] = 0f }
            phase < GROW_IN -> {
                val k = smooth(phase / GROW_IN)
                out[0] = 1f + (peakScale - 1f) * k; out[1] = peakRise * k; out[2] = peakSpread * k
            }
            phase < GROW_HOLD -> { out[0] = peakScale; out[1] = peakRise; out[2] = peakSpread }
            phase < GROW_OUT -> {
                val k = smooth((phase - GROW_HOLD) / (GROW_OUT - GROW_HOLD))
                out[0] = peakScale + (1f - peakScale) * k; out[1] = peakRise + (1f - peakRise) * k; out[2] = peakSpread * (1f - k)
            }
            else -> { out[0] = 1f; out[1] = 1f; out[2] = 0f }
        }
    }
}

/**
 * A strip of the line that moves with one word ([word], -1 for none) or one letter of a growing
 * word; ([centerX], [centerY]) is that letter's middle, which it swells around.
 */
internal class MotionPiece(val word: Int, val letter: Int, val rect: Rect, val centerX: Float, val centerY: Float)

/** Where a word-timed line is cut into strips that move on their own. */
internal class WordMotion(val words: List<MotionWord>, private val pieces: List<MotionPiece>) {
    private val growth = FloatArray(3)

    /**
     * Draws the line ([content]: its letters, already drawn once into their own cached layer)
     * strip by strip, each moved with its word - so only copies of that cached image move, nothing
     * is laid out or drawn again. Each strip is cut from the letters where they stand and then
     * moved, so a moving letter is never clipped. [origin] is where the text starts in this layer;
     * [liftPx] is a full lift, [emPx] the font size.
     */
    fun draw(scope: DrawScope, positionMs: Long, origin: Offset, liftPx: Float, emPx: Float, content: DrawScope.() -> Unit) = with(scope) {
        translate(origin.x, origin.y) {
            for (piece in pieces) {
                val word = words.getOrNull(piece.word)
                var dx = 0f
                var dy = 0f
                var scale = 1f
                if (word != null) {
                    if (piece.letter >= 0) {
                        word.letterAt(piece.letter, positionMs, growth)
                        scale = growth[0]
                        dy = -growth[1] * liftPx * word.settling(positionMs)
                        dx = growth[2] * emPx
                    } else {
                        dy = -word.lift(positionMs) * liftPx
                    }
                }
                // Whole pixels while only moving, so the letters stay sharp.
                if (scale == 1f) { dx = round(dx); dy = round(dy) }
                translate(dx, dy) {
                    scale(scale, scale, Offset(piece.centerX, piece.centerY)) {
                        clipRect(piece.rect.left, piece.rect.top, piece.rect.right, piece.rect.bottom) {
                            translate(-origin.x, -origin.y) { content() }
                        }
                    }
                }
            }
        }
    }
}

/** Until when [words] still move. */
internal fun motionEndMs(words: List<MotionWord>): Long = words.maxOfOrNull { it.restsAtMs } ?: 0L

/**
 * Whether a word held for [heldMs] grows: short words need to be held longer, long ones (over
 * [GROW_MAX_CHARS]) never do, nor words in joined scripts (Arabic) or with a hyphen.
 */
private fun grows(word: String, heldMs: Long): Boolean {
    val length = word.length
    if (length == 0 || length > GROW_MAX_CHARS || '-' in word) return false
    val apart = word.all {
        !it.isSurrogate() && Character.getType(it) != Character.NON_SPACING_MARK.toInt() &&
            Character.getDirectionality(it) != Character.DIRECTIONALITY_RIGHT_TO_LEFT &&
            Character.getDirectionality(it) != Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC &&
            Character.UnicodeScript.of(it.code) !in WIDE_SCRIPTS
    }
    if (!apart) return false
    return when {
        length == 1 -> heldMs >= 1100
        length <= 3 -> heldMs >= 1360 + (length - 2) * 140
        length == 4 -> heldMs >= 1050
        else -> heldMs >= 900 && heldMs >= length * 200L
    }
}

private val WIDE_SCRIPTS = setOf(
    Character.UnicodeScript.HAN, Character.UnicodeScript.HIRAGANA,
    Character.UnicodeScript.KATAKANA, Character.UnicodeScript.HANGUL
)

/**
 * The words of a line from its sweep [points]: a word runs from one point to the next. Points
 * inside a word (one per syllable) join it, so the whole word moves together.
 */
internal fun motionWords(text: String, points: List<WordMark>): List<MotionWord> {
    val spans = mutableListOf<LongArray>() // startChar, endChar, startMs, endMs
    for (i in 0 until points.lastIndex) {
        val a = points[i]
        val b = points[i + 1]
        if (b.chars <= a.chars) continue
        val last = spans.lastOrNull()
        if (last != null && last[1].toInt() == a.chars && a.chars > 0 && !text[a.chars - 1].isWhitespace()) {
            last[1] = b.chars.toLong()
            last[3] = b.timeMs
        } else {
            spans += longArrayOf(a.chars.toLong(), b.chars.toLong(), a.timeMs, b.timeMs)
        }
    }
    return spans.map { (start, end, startMs, endMs) ->
        val word = text.substring(start.toInt(), end.toInt().coerceAtMost(text.length)).trimEnd()
        MotionWord(start.toInt(), end.toInt(), startMs, endMs, if (grows(word, endMs - startMs)) word.length else 0)
    }
}

/**
 * Cuts [layout]'s text into strips: one per word on each wrapped line (one per letter for a
 * growing word), side by side and covering the whole line with nothing drawn twice. Null when a
 * line mixes directions (an English word inside an Arabic line): its words don't sit in order,
 * so the line doesn't move.
 */
internal fun wordMotion(layout: TextLayoutResult, words: List<MotionWord>): WordMotion? {
    if (words.isEmpty()) return null
    fun owner(char: Int) = words.indexOfFirst { char >= it.startChar && char < it.endChar }
    val pieces = mutableListOf<MotionPiece>()
    val lastLine = layout.lineCount - 1
    for (line in 0..lastLine) {
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line)
        if (end <= start) continue
        val rtl = layout.getParagraphDirection(start) == ResolvedTextDirection.Rtl
        val top = if (line == 0) -FAR else layout.getLineTop(line)
        val bottom = if (line == lastLine) FAR else layout.getLineBottom(line)
        val middle = (layout.getLineTop(line) + layout.getLineBottom(line)) / 2f
        val cuts = sortedSetOf(start)
        for (word in words) {
            if (word.startChar in start + 1 until end) cuts += word.startChar
            for (letter in 1..word.letters) {
                val char = word.startChar + letter
                if (char in start + 1 until end) cuts += char
            }
        }
        val chars = cuts.toList()
        val xs = chars.map { layout.getHorizontalPosition(it, usePrimaryDirection = true) }
        for (k in 1 until xs.size) {
            if (if (rtl) xs[k] > xs[k - 1] + 0.5f else xs[k] < xs[k - 1] - 0.5f) return null
        }
        for (k in chars.indices) {
            val index = owner(chars[k])
            val word = words.getOrNull(index)
            val letter = if (word != null && word.letters > 0) (chars[k] - word.startChar).takeIf { it < word.letters } ?: -1 else -1
            val near = if (k == 0) (if (rtl) FAR else -FAR) else xs[k]
            val far = if (k == chars.lastIndex) (if (rtl) -FAR else FAR) else xs[k + 1]
            // A letter's middle, from its own edges (a strip at the line's end reaches past them).
            val centerX = if (letter < 0) 0f else {
                val a = layout.getHorizontalPosition(chars[k], usePrimaryDirection = true)
                val b = if (chars[k] + 1 >= end) (if (rtl) layout.getLineLeft(line) else layout.getLineRight(line))
                else layout.getHorizontalPosition(chars[k] + 1, usePrimaryDirection = true)
                (a + b) / 2f
            }
            pieces += MotionPiece(index, letter, Rect(minOf(near, far), top, maxOf(near, far), bottom), centerX, middle)
        }
    }
    return WordMotion(words, pieces)
}
