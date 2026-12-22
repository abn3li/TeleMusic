package com.abn3li.telemusic.ui.library

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.abn3li.telemusic.ui.theme.ink

/** The light's place, 0 to 1, shared by the blocks of one [SkeletonGroup]. */
private val LocalSkeletonSweep = staticCompositionLocalOf<State<Float>?> { null }

@Composable
private fun rememberSweep(): State<Float> = rememberInfiniteTransition(label = "skeleton").animateFloat(
    0f, 1f, infiniteRepeatable(tween(1300, easing = LinearEasing), RepeatMode.Restart), label = "sweep"
)

/** Placeholders shown together: one sweep moves the light over all of them, so a screen full of
 * blocks costs one animation instead of one each. */
@Composable
internal fun SkeletonGroup(content: @Composable () -> Unit) {
    if (LocalSkeletonSweep.current != null) content()
    else CompositionLocalProvider(LocalSkeletonSweep provides rememberSweep(), content = content)
}

/**
 * A grey block in the shape of what's still loading, with a soft light sweeping across it. The
 * sweep is read only while drawing, so nothing recomposes while it moves, and it stops the
 * moment the real content replaces the placeholder.
 */
@Composable
internal fun SkeletonBlock(modifier: Modifier, shape: Shape = RoundedCornerShape(6.dp)) {
    val base = ink.copy(alpha = 0.07f)
    val light = ink.copy(alpha = 0.14f)
    val sweep = LocalSkeletonSweep.current ?: rememberSweep()
    Box(
        modifier.clip(shape).drawWithCache {
            val span = size.width.coerceAtLeast(1f)
            onDrawBehind {
                val x = -span + sweep.value * span * 3f
                drawRect(Brush.linearGradient(listOf(base, light, base), Offset(x - span, 0f), Offset(x, 0f)))
            }
        }
    )
}

/** Song rows still loading: the same 64 dp rows, 52 dp artwork and margins as the rows that
 * replace them, so nothing moves when they arrive. */
@Composable
internal fun SkeletonSongRows(count: Int = 6, art: Dp = 52.dp, round: Boolean = false, modifier: Modifier = Modifier) = SkeletonGroup {
    val widths = floatArrayOf(0.62f, 0.48f, 0.7f, 0.55f, 0.4f, 0.66f, 0.5f, 0.58f)
    Column(modifier.fillMaxWidth().semantics { contentDescription = "Loading" }) {
        repeat(count) { i ->
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(start = 16.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                SkeletonBlock(Modifier.size(art), if (round) CircleShape else RoundedCornerShape(8.dp))
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    SkeletonBlock(Modifier.fillMaxWidth(widths[i % widths.size]).height(13.dp), RoundedCornerShape(4.dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(widths[(i + 3) % widths.size] * 0.6f).height(11.dp), RoundedCornerShape(4.dp))
                }
            }
        }
    }
}

/** A shelf still loading: its header in the section header's own place (24 dp above, a 48 dp row,
 * 8 dp below) and a row of [tile] covers [gap] apart, the sizes of the shelf that replaces it. */
@Composable
internal fun SkeletonShelf(tile: Dp = 140.dp, gap: Dp = 12.dp, modifier: Modifier = Modifier) = SkeletonGroup {
    Column(modifier.fillMaxWidth().semantics { contentDescription = "Loading" }) {
        Box(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp).heightIn(min = 48.dp),
            contentAlignment = Alignment.CenterStart) {
            SkeletonBlock(Modifier.width(150.dp).height(22.dp))
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(gap)) {
            repeat(3) {
                Column(Modifier.width(tile)) {
                    SkeletonBlock(Modifier.size(tile), RoundedCornerShape(12.dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.8f).height(12.dp), RoundedCornerShape(4.dp))
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(Modifier.fillMaxWidth(0.55f).height(10.dp), RoundedCornerShape(4.dp))
                }
            }
        }
    }
}

/** Lyrics still being looked for: lines in the size and place of the ones that replace them.
 * [moving] is false while the page is off screen, so nothing is animated for it. */
@Composable
internal fun SkeletonLyrics(moving: Boolean, modifier: Modifier = Modifier) {
    val lines = @Composable {
        Column(modifier.fillMaxWidth().semantics { contentDescription = "Searching lyrics" }, verticalArrangement = Arrangement.spacedBy(32.dp)) {
            for (verse in LyricLineWidths) Column(verticalArrangement = Arrangement.spacedBy(15.dp)) {
                for (width in verse) SkeletonBlock(Modifier.fillMaxWidth(width).height(26.dp), RoundedCornerShape(9.dp))
            }
        }
    }
    if (moving) SkeletonGroup(lines)
    else CompositionLocalProvider(LocalSkeletonSweep provides StillSweep, content = lines)
}

private val LyricLineWidths = listOf(listOf(0.82f, 0.58f), listOf(0.9f, 0.74f, 0.4f), listOf(0.78f), listOf(0.86f, 0.5f))
private val StillSweep: State<Float> = mutableFloatStateOf(0f)

/** Square tiles three to a row, still loading (a mood's playlists). */
@Composable
internal fun SkeletonTileRows(rows: Int = 2, modifier: Modifier = Modifier) = SkeletonGroup {
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        repeat(rows) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                repeat(3) { SkeletonBlock(Modifier.weight(1f).aspectRatio(1f), RoundedCornerShape(12.dp)) }
            }
        }
    }
}
