package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationSpec
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.util.lerp

/**
 * The player's open/close movement. The mini player and the open player are one panel: it stands
 * on the mini player at 0 and fills the screen at 1, and everything that moves with it (its
 * content, the flying cover, the tabs it pushes away, the page darkening behind) is worked out
 * from [expansion] alone, so a tap, a finger and a close all take the same path.
 *
 * Read while drawing or placing only: a frame of the movement recomposes nothing.
 */
@Stable
class PlayerTransition {
    // Bounded: a hard flick settles at the end instead of running past it.
    val expansion: Animatable<Float, AnimationVector1D> = Animatable(0f).apply { updateBounds(0f, 1f) }

    /** Where the mini player rests, in root pixels. Empty when there is none (then the player
     * slides up from the bottom edge instead). */
    var miniBounds: Rect = Rect.Zero

    /** The whole screen the open player fills. */
    var window: Size = Size.Zero

    /** The open player's cover height in pixels (it fills the width from the top of the screen). */
    var coverHeightPx by mutableFloatStateOf(0f)

    /** Whether the open player shows a cover the mini player's can fly into, with its picture there. */
    var coverReady by mutableStateOf(false)

    /** A finger pulling the player, up out of the mini player or down from open: pixels moved
     * (down positive) and when, then letting go. Set by the player. */
    var dragBy: (dy: Float, atMs: Long) -> Unit = { _, _ -> }
    var dragEnd: () -> Unit = {}

    /** Between the mini player and fully open. */
    fun moving(): Boolean = expansion.value.let { it > 0f && it < 1f }

    /** The page behind takes no touches. Closing, it has them back as soon as the player looks
     * closed: the movement's last few pixels take almost as long as the rest of it. */
    fun coversPage(): Boolean = moving() && (expansion.value > LOOKS_CLOSED || expansion.targetValue > 0f)

    /** The flying cover is on its way: both players' own covers stand aside for it. */
    fun coverFlying(): Boolean = moving() && coverReady

    /** How far the panel's top edge travels, in pixels: a finger moves it one to one. */
    fun travel(): Float = if (hasMini()) miniBounds.top else window.height.coerceAtLeast(1f)

    private fun hasMini() = !miniBounds.isEmpty && miniBounds.top > 1f

    /** The panel at [e], in root pixels. Its top and bottom move evenly; its sides reach the
     * screen's a little sooner. */
    fun panel(e: Float = expansion.value): Rect {
        if (!hasMini()) return Rect(0f, window.height * (1f - e), window.width, window.height * (2f - e))
        val wide = (e / WIDE_AT).coerceIn(0f, 1f).let { 1f - (1f - it) * (1f - it) }
        return Rect(
            left = lerp(miniBounds.left, 0f, wide),
            top = lerp(miniBounds.top, 0f, e),
            right = lerp(miniBounds.right, window.width, wide),
            bottom = lerp(miniBounds.bottom, window.height, e)
        )
    }

    /** The panel's corners at [e]: the mini player's round ends open out into a sheet's
     * ([sheetCorner]), square only as it covers the screen. */
    fun corner(sheetCorner: Float, e: Float = expansion.value): Float {
        val sheet = sheetCorner * (e / WIDE_AT).coerceIn(0f, 1f) * (1f - ((e - 0.9f) / 0.1f).coerceIn(0f, 1f))
        return if (hasMini()) maxOf(miniBounds.height / 2f * (1f - e), sheet) else sheet
    }

    // In the order they happen on the way up (and backwards on the way down).

    /** The mini player's glass, gone almost at once as the panel turns solid. A light theme's
     * glass goes sooner: halfway between it and the dark player is only a muddy grey. */
    fun glass(light: Boolean): Float = 1f - (expansion.value / (if (light) 0.05f else 0.06f)).coerceIn(0f, 1f)

    /** The mini player's own row, riding on the panel. */
    fun row(light: Boolean): Float = 1f - (expansion.value / (if (light) 0.1f else ROW_GONE)).coerceIn(0f, 1f)

    /** The glass edge, lingering after the glass. */
    fun edge(): Float = 1f - ((expansion.value - 0.06f) / 0.4f).coerceIn(0f, 1f)

    /** The panel's one plain colour, giving way to the blurred cover. */
    fun plain(): Float = 1f - easeInOut(expansion.value / 0.5f)

    /** The open player's title, over its background before the rest. */
    fun title(): Float = ((expansion.value - 0.2f) / 0.15f).coerceIn(0f, 1f)

    /** Everything else in the open player. */
    fun content(): Float = ((expansion.value - 0.15f) / 0.45f).coerceIn(0f, 1f)

    companion object {
        /** From here up the mini player's row is gone and the player is drawn over the dock. */
        const val ROW_GONE = 0.2f
        private const val WIDE_AT = 0.8f
        private const val LOOKS_CLOSED = 0.03f
    }
}

/** Opening, closing and letting go all run on this: it never bounces, leaves briskly and spends
 * most of its time settling. It stops within half a pixel of the end of a [travel] in pixels;
 * the usual cut-off, a hundredth of the way, was a visible jump of twenty. */
internal fun playerSpring(travel: Float): AnimationSpec<Float> =
    spring(Spring.DampingRatioNoBouncy, stiffness = 150f, visibilityThreshold = 0.5f / travel.coerceAtLeast(1f))

internal fun easeInOut(x: Float): Float = x.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }

/** The movement, for the open player's parts that come and go with it. */
val LocalPlayerTransition = staticCompositionLocalOf<PlayerTransition?> { null }
