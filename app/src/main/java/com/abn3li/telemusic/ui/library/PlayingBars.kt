package com.abn3li.telemusic.ui.library

import android.graphics.Outline
import android.graphics.RenderNode
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
import com.abn3li.telemusic.ui.theme.SystemBarsState
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.math.sin

// One step every 33 ms: 30 fps, where bars this small look smooth. The wait is a little short of
// that, so the step lands on the screen's own frame at 33 ms; nothing wakes for the frames between.
private const val STEP_WAIT_MS = 26L
// An outline is in whole pixels: worked out this many times larger and drawn back down, the
// bars move in quarter pixels.
private const val FINE = 4f
// How long the bars take to rise when the song starts, and to settle into dots when it pauses.
private const val RISE_SECONDS = 0.42f
private const val SETTLE_SECONDS = 0.38f
private val SPEEDS = floatArrayOf(7.1f, 9.3f, 6.2f)
private val PHASES = floatArrayOf(0f, 1.9f, 3.7f)
private val SCRIM = Color.Black.copy(alpha = 0.45f)

/**
 * Where a page draws its playing song's moving bars: above its list, outside the content the
 * frosted header and dock blur (frostedBackdropSource), so a moving bar never blurs the glass again.
 *
 * Each bar is a tiny render node whose outline is the bar's shape. A step changes only those
 * outlines, so the phone repaints just around the bars. A Compose layer won't do: it doesn't tell
 * Android that its changes stay inside its edges, and every step repainted the whole screen.
 */
internal class PlayingBarsLayer {
    internal class Spot(val bounds: Rect, val color: Color)
    internal val spots = mutableStateMapOf<Any, Spot>()
    internal var origin = Offset.Zero
    // Plain, not state: a step is shown through [onStep], never by drawing the page again.
    internal var seconds = 0f
        private set
    private var risen = 0f
    // How much of their height the bars have: 0 is three dots. Eased at both ends.
    internal val rise get() = risen * risen * (3 - 2 * risen)
    // How many marks are on the page now (see [PlayingMark]).
    internal var shown = 0
    internal var onStep: (() -> Unit)? = null
    private val turn = Mutex()

    /** Moves the bars while [playing], until cancelled; otherwise lets them settle, then stops.
     * Several marks on a page share one run. */
    internal suspend fun move(playing: Boolean) = turn.withLock {
        var last = -1L
        while (playing || risen > 0f) {
            withFrameNanos { now ->
                if (last >= 0) {
                    val passed = (now - last) / 1_000_000_000f
                    seconds += passed
                    risen = (risen + if (playing) passed / RISE_SECONDS else -passed / SETTLE_SECONDS).coerceIn(0f, 1f)
                }
                last = now
                onStep?.invoke()
            }
            // Rising and settling are short and run on every frame of the screen.
            if (risen == 1f) delay(STEP_WAIT_MS)
        }
    }

    /** Up or settled at once, for bars nobody sees change. */
    internal fun rest(playing: Boolean) {
        val to = if (playing) 1f else 0f
        if (risen == to) return
        risen = to
        onStep?.invoke()
    }
}

internal val LocalPlayingBarsLayer = staticCompositionLocalOf<PlayingBarsLayer?> { null }

/** Put left of the page's frostedBackdropSource: the bars are drawn above the content. */
internal fun Modifier.playingBarsLayer(layer: PlayingBarsLayer): Modifier =
    onGloballyPositioned { layer.origin = it.positionInRoot() }
        .graphicsLayer()
        .then(PlayingBarsElement(layer))
        .graphicsLayer()

private data class PlayingBarsElement(val bars: PlayingBarsLayer) : ModifierNodeElement<PlayingBarsNode>() {
    override fun create() = PlayingBarsNode(bars)
    override fun update(node: PlayingBarsNode) = node.follow(bars)
}

private class PlayingBarsNode(private var bars: PlayingBarsLayer) : Modifier.Node(), DrawModifierNode,
    CompositionLocalConsumerModifierNode {
    private val marks = HashMap<Any, BarNodes>()
    private val step: () -> Unit = ::step

    override fun onAttach() { bars.onStep = step }

    override fun onDetach() {
        if (bars.onStep === step) bars.onStep = null
        marks.clear()
    }

    fun follow(next: PlayingBarsLayer) {
        if (next === bars) return
        if (bars.onStep === step) bars.onStep = null
        bars = next
        bars.onStep = step
    }

    // Only when a mark appears, moves or goes: a step doesn't come through here (before Android 10
    // it does, with the bars drawn in place).
    override fun ContentDrawScope.draw() {
        drawContent()
        val spots = bars.spots
        marks.keys.retainAll(spots.keys)
        val canvas = drawContext.canvas.nativeCanvas
        for ((key, spot) in spots) {
            val at = spot.bounds.topLeft - bars.origin
            if (Build.VERSION.SDK_INT >= 29 && canvas.isHardwareAccelerated) {
                marks.getOrPut(key) { BarNodes() }.draw(canvas, at, spot.bounds.size, spot.color, bars.seconds, bars.rise)
            } else translate(at.x, at.y) { drawPlayingBars(bars.seconds, bars.rise, spot.color, spot.bounds.size) }
        }
    }

    private fun step() {
        if (bars.spots.isEmpty()) return
        if (Build.VERSION.SDK_INT < 29 || marks.isEmpty() || marks.values.any { !it.drawn }) {
            invalidateDraw()
            return
        }
        marks.values.forEach { it.shape(bars.seconds, bars.rise) }
        // Shows the changed outlines without drawing the page again, the way Compose itself shows
        // a layer that only moved.
        val view = currentValueOf(LocalView)
        view.parent?.onDescendantInvalidated(view, view)
    }
}

private fun barWidth(area: Size) = area.minDimension * 0.1f
private fun barGap(area: Size) = barWidth(area) * 0.9f
private fun barsStart(area: Size) = (area.width - 3 * barWidth(area) - 2 * barGap(area)) / 2

/** Half the height of bar [i] at [seconds], [rise] of the way up: each grows from the middle of [area]. */
private fun barHalf(i: Int, seconds: Float, rise: Float, area: Size): Float {
    val level = 0.3f + 0.7f * (0.5f + 0.5f * sin(seconds * SPEEDS[i] + PHASES[i]))
    return maxOf(area.minDimension * 0.22f * level * rise, barWidth(area) / 2)
}

private fun DrawScope.drawPlayingBars(seconds: Float, rise: Float, color: Color, area: Size) {
    val width = barWidth(area)
    for (i in 0..2) {
        val half = barHalf(i, seconds, rise, area)
        drawRoundRect(color, Offset(barsStart(area) + i * (width + barGap(area)), area.height / 2 - half),
            Size(width, half * 2), CornerRadius(width / 2))
    }
}

/** One mark's three bars: each node is filled with the colour and cut to the bar by its outline. */
@RequiresApi(29)
private class BarNodes {
    private val nodes = List(3) {
        RenderNode("Playing bar").apply {
            // Both: the outline is the bar, and the bounds are what keep a step's repaint small.
            clipToBounds = true
            clipToOutline = true
            pivotX = 0f
            pivotY = 0f
            scaleX = 1f / FINE
            scaleY = 1f / FINE
        }
    }
    private val outline = Outline()
    private var area = Size.Zero
    private var color = Color.Unspecified

    /** False once Android has thrown the bars' drawing away (it may, off screen). */
    val drawn get() = nodes.all { it.hasDisplayList() }

    fun draw(canvas: android.graphics.Canvas, topLeft: Offset, area: Size, color: Color, seconds: Float, rise: Float) {
        if (area != this.area || color != this.color || !drawn) {
            this.area = area
            this.color = color
            val width = ceil(barWidth(area) * FINE).toInt().coerceAtLeast(1)
            val height = ceil(area.height * FINE).toInt().coerceAtLeast(1)
            nodes.forEach {
                it.setPosition(0, 0, width, height)
                it.beginRecording().drawColor(color.toArgb())
                it.endRecording()
            }
        }
        nodes.forEachIndexed { i, node ->
            node.translationX = topLeft.x + barsStart(area) + i * (barWidth(area) + barGap(area))
            node.translationY = topLeft.y
        }
        shape(seconds, rise)
        nodes.forEach { canvas.drawRenderNode(it) }
    }

    /** The bars as they stand at [seconds], [rise] of the way up. */
    fun shape(seconds: Float, rise: Float) {
        val middle = area.height / 2
        val width = (barWidth(area) * FINE).roundToInt()
        nodes.forEachIndexed { i, node ->
            val half = barHalf(i, seconds, rise, area)
            outline.setRoundRect(0, ((middle - half) * FINE).roundToInt(), width, ((middle + half) * FINE).roundToInt(), width / 2f)
            node.setOutline(outline)
        }
    }
}

/**
 * The playing song's mark in a row: [scrim] shades the artwork under the bars (null: bars alone,
 * in place of a track number). The bars move only while [playing], while the row is composed (on
 * screen) and while the full player isn't covering the list; paused, they settle into three dots.
 */
@Composable
internal fun BoxScope.PlayingMark(playing: Boolean, color: Color, scrim: Shape?) {
    val page = LocalPlayingBarsLayer.current
    val layer = page ?: remember { PlayingBarsLayer() }
    val shaded = if (scrim != null) Modifier.matchParentSize().clip(scrim).background(SCRIM) else Modifier.matchParentSize()
    val key = remember { Any() }
    DisposableEffect(layer) {
        // The first mark on the page comes up as it should stand; only a play or a pause moves it.
        if (layer.shown++ == 0) layer.rest(playing)
        onDispose { layer.shown--; layer.spots.remove(key) }
    }
    Box(shaded.then(if (page == null) Modifier.playingBarsLayer(layer) else Modifier).onGloballyPositioned {
        val bounds = Rect(it.positionInRoot(), it.size.toSize())
        if (layer.spots[key]?.bounds != bounds) layer.spots[key] = PlayingBarsLayer.Spot(bounds, color)
    })
    val covered = SystemBarsState.playerOpen
    LaunchedEffect(layer, playing, covered) { if (covered) layer.rest(playing) else layer.move(playing) }
}

/** [PlayingMark] for a big cover: a small square in its top corner, so the artwork stays clear. */
@Composable
internal fun BoxScope.PlayingBadge(playing: Boolean, inset: Dp = 8.dp) {
    Box(Modifier.align(Alignment.TopEnd).padding(inset).size(30.dp)) {
        PlayingMark(playing, Color.White, RoundedCornerShape(8.dp))
    }
}
