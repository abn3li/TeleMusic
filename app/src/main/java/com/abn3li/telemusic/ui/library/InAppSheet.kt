package com.abn3li.telemusic.ui.library

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.TweenSpec
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.MutatorMutex
import androidx.compose.foundation.gestures.DragScope
import androidx.compose.foundation.gestures.DraggableState
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

// The sheet's slide (open, close, and settling after a drag) and its scrim's fade.
private val SlideSpec = tween<Float>(durationMillis = 300, easing = FastOutSlowInEasing)
// How far a drag must take it, or how fast it must be let go, to close it.
private val CloseDistance = 56.dp
private val CloseSpeed = 125.dp // per second

/** Where an [InAppSheet] is. Its open sheet sits at the bottom; [drop] is how far below that it is. */
@Stable
internal class InAppSheetState {
    internal var drop by mutableFloatStateOf(Float.NaN) // px; NaN until the sheet is first measured
        private set
    internal var height by mutableIntStateOf(0)
        private set
    private var settledOpen by mutableStateOf(false)
    private var animTarget by mutableStateOf<Boolean?>(null)
    private val mutex = MutatorMutex()

    /** Open, and not settled closed: it can be dragged. */
    val isVisible: Boolean get() = settledOpen
    internal val isAnimating: Boolean get() = animTarget != null
    /** Where it's headed: an animation's end, or during a drag the other end from where it was. */
    internal val targetOpen: Boolean get() {
        animTarget?.let { return it }
        val offset = drop
        if (offset.isNaN()) return false
        val currentAt = if (settledOpen) 0f else height.toFloat()
        return when {
            offset == currentAt -> settledOpen
            currentAt < offset -> false
            else -> true
        }
    }

    internal fun onMeasured(newHeight: Int) {
        val wasClosed = drop.isNaN() || (!settledOpen && animTarget == null && drop >= height)
        height = newHeight
        if (wasClosed) drop = newHeight.toFloat()
    }

    internal fun dispatchRawDelta(delta: Float): Float {
        val old = drop
        if (old.isNaN()) return 0f
        val new = (old + delta).coerceIn(0f, height.toFloat())
        drop = new
        return new - old
    }

    private suspend fun animateTo(open: Boolean) {
        snapshotFlow { drop }.first { !it.isNaN() }
        mutex.mutate {
            animTarget = open
            try {
                animate(drop, if (open) 0f else height.toFloat(), animationSpec = SlideSpec) { value, _ -> drop = value }
                settledOpen = open
            } finally {
                animTarget = null
            }
        }
    }

    suspend fun show() = animateTo(true)
    suspend fun hide() = animateTo(false)

    /** After a drag or fling: open or closed, by how far it went and how fast it was let go. */
    internal suspend fun settle(velocity: Float, closeDistance: Float, closeSpeed: Float) {
        val offset = drop
        if (offset.isNaN()) return
        val current = settledOpen
        val currentAt = if (current) 0f else height.toFloat()
        val open = when {
            currentAt == offset -> current
            currentAt < offset -> if (velocity >= closeSpeed) false else if (offset < currentAt + closeDistance) current else false
            else -> if (velocity <= -closeSpeed) true else if (offset > currentAt - closeDistance) current else true
        }
        animateTo(open)
    }

    // A drag takes over from a running slide.
    internal val draggableState = object : DraggableState {
        private val dragScope = object : DragScope {
            override fun dragBy(pixels: Float) { dispatchRawDelta(pixels) }
        }
        override suspend fun drag(dragPriority: MutatePriority, block: suspend DragScope.() -> Unit) =
            mutex.mutate(dragPriority) { dragScope.block() }
        override fun dispatchRawDelta(delta: Float) { this@InAppSheetState.dispatchRawDelta(delta) }
    }
}

@Composable
internal fun rememberInAppSheetState(): InAppSheetState = remember { InAppSheetState() }

/**
 * A modal bottom sheet drawn in the app's own window, the same as the Material sheet it replaces
 * - its slide, scrim, drags and flings - without the window that sheet built on every open and
 * took down on every close (a stutter each time). Back, or a tap above it, slides it away first.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InAppSheet(
    onDismissRequest: () -> Unit,
    containerColor: Color,
    contentColor: Color,
    sheetState: InAppSheetState = rememberInAppSheetState(),
    shape: Shape = BottomSheetDefaults.ExpandedShape,
    scrimColor: Color = BottomSheetDefaults.ScrimColor,
    dragHandle: (@Composable () -> Unit)? = { BottomSheetDefaults.DragHandle() },
    content: @Composable ColumnScope.() -> Unit
) {
    val scope = rememberCoroutineScope()
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val animateToDismiss: () -> Unit = {
        scope.launch { sheetState.hide() }.invokeOnCompletion { if (!sheetState.isVisible) latestDismiss() }
    }
    val density = LocalDensity.current
    val closeDistance = with(density) { CloseDistance.toPx() }
    val closeSpeed = with(density) { CloseSpeed.toPx() }
    val settleToDismiss: (Float) -> Unit = { velocity ->
        scope.launch { sheetState.settle(velocity, closeDistance, closeSpeed) }
            .invokeOnCompletion { if (!sheetState.isVisible) latestDismiss() }
    }
    LaunchedEffect(sheetState) { sheetState.show() }

    ContextMenuLayer(
        onDismissRequest = animateToDismiss,
        motion = SheetMotion,
        // Already slid away: nothing left to fade.
        keepForExit = { !sheetState.drop.isNaN() && sheetState.drop < sheetState.height }
    ) {
        val leaving = LocalLayerLeaving.current
        Box(Modifier.fillMaxSize().imePadding()) {
            val visible = sheetState.targetOpen
            val alpha by animateFloatAsState(if (visible) 1f else 0f, TweenSpec(), label = "sheetScrim")
            val latestToDismiss by rememberUpdatedState(animateToDismiss)
            // While it's up nothing under it takes touches, as under the window it replaces.
            Canvas(
                Modifier.fillMaxSize().then(
                    when {
                        leaving -> Modifier
                        visible -> Modifier.pointerInput(Unit) { detectTapGestures { latestToDismiss() } }
                        else -> Modifier.pointerInput(Unit) {}
                    }
                )
            ) { drawRect(scrimColor, alpha = alpha.coerceIn(0f, 1f)) }

            val latestSettle by rememberUpdatedState(settleToDismiss)
            val connection = remember(sheetState) { SheetScrollConnection(sheetState) { latestSettle(it) } }
            Surface(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .widthIn(max = BottomSheetDefaults.SheetMaxWidth)
                    .fillMaxWidth()
                    .onSizeChanged { sheetState.onMeasured(it.height) }
                    .layout { measurable, constraints ->
                        val placeable = measurable.measure(constraints)
                        layout(placeable.width, placeable.height) {
                            val drop = sheetState.drop
                            placeable.place(0, if (drop.isNaN()) placeable.height else drop.roundToInt())
                        }
                    }
                    .nestedScroll(connection)
                    .draggable(
                        state = sheetState.draggableState,
                        orientation = Orientation.Vertical,
                        enabled = sheetState.isVisible && !leaving,
                        startDragImmediately = sheetState.isAnimating,
                        onDragStopped = { settleToDismiss(it) }
                    ),
                shape = shape,
                color = containerColor,
                contentColor = contentColor,
                tonalElevation = BottomSheetDefaults.Elevation
            ) {
                Column(Modifier.fillMaxWidth()) {
                    if (dragHandle != null) Box(Modifier.align(Alignment.CenterHorizontally)) { dragHandle() }
                    content()
                }
            }
        }
    }
}

/** A list in the sheet scrolls first; what it can't use of a drag or fling moves the sheet. */
private class SheetScrollConnection(
    private val state: InAppSheetState,
    private val onFling: (Float) -> Unit
) : NestedScrollConnection {
    override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
        val delta = available.y
        return if (delta < 0 && source == NestedScrollSource.UserInput) Offset(0f, state.dispatchRawDelta(delta)) else Offset.Zero
    }

    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset =
        if (source == NestedScrollSource.UserInput) Offset(0f, state.dispatchRawDelta(available.y)) else Offset.Zero

    override suspend fun onPreFling(available: Velocity): Velocity {
        val velocity = available.y
        val drop = state.drop
        return if (velocity < 0 && !drop.isNaN() && drop > 0f) {
            onFling(velocity)
            available
        } else Velocity.Zero
    }

    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
        onFling(available.y)
        return available
    }
}
