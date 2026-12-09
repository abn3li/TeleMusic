package com.abn3li.telemusic.ui.library

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * A page's first song rows rising into place one after another as it opens. One clock runs once
 * (under a second), started by the first row to appear and read only while drawing: nothing
 * recomposes, and nothing runs afterwards, when scrolling or when coming back to the page.
 */
internal class RowEntrance(
    val clock: Animatable<Float, AnimationVector1D>,
    private var started: Boolean,
    private val scope: CoroutineScope,
    private val onStarted: () -> Unit
) {
    fun play() {
        if (started) return
        started = true
        onStarted()
        // The page's scope, not the row's: the row that started it may scroll away mid-way.
        scope.launch { clock.animateTo(ENTRANCE_TOTAL_MS, tween(ENTRANCE_TOTAL_MS.toInt(), easing = LinearEasing)) }
    }
}

internal val LocalRowEntrance = staticCompositionLocalOf<RowEntrance?> { null }

private const val ENTRANCE_ROWS = 10
private const val ENTRANCE_STEP_MS = 40f
private const val ENTRANCE_ROW_MS = 420f
private const val ENTRANCE_TOTAL_MS = (ENTRANCE_ROWS - 1) * ENTRANCE_STEP_MS + ENTRANCE_ROW_MS
private val EntranceEasing = CubicBezierEasing(0.2f, 0.9f, 0.3f, 1f)

/** One per page; a page seen before starts finished. */
@Composable
internal fun rememberRowEntrance(): RowEntrance {
    var played by rememberSaveable { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    return remember { RowEntrance(Animatable(if (played) ENTRANCE_TOTAL_MS else 0f), played, scope) { played = true } }
}

/** Row [index]'s part of the page's entrance: faded and lowered a little until its turn. */
@Composable
internal fun Modifier.rowEntrance(index: Int): Modifier {
    val entrance = LocalRowEntrance.current
    if (entrance == null || index >= ENTRANCE_ROWS) return this
    LaunchedEffect(entrance) { entrance.play() }
    return graphicsLayer {
        val t = ((entrance.clock.value - index * ENTRANCE_STEP_MS) / ENTRANCE_ROW_MS).coerceIn(0f, 1f)
        val e = EntranceEasing.transform(t)
        alpha = e
        translationY = (1f - e) * 10.dp.toPx()
    }
}
