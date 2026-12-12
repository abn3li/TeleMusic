package com.abn3li.telemusic.ui.library

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Easing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import com.abn3li.telemusic.ui.theme.SystemBarsState
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max

/**
 * How a layer comes and goes. Alerts and sheets used to be windows of their own, and Android
 * moved those windows in and out; a layer copies that motion (and an alert's dim behind it),
 * so moving them into the app's window looks the same.
 */
internal class LayerMotion(
    val enterShift: Density.() -> Float, val enterMoveMs: Int, val enterMoveEasing: Easing,
    val enterFadeMs: Int, val enterFadeEasing: Easing,
    val exitShift: Density.() -> Float, val exitMoveMs: Int, val exitMoveEasing: Easing,
    val exitFadeMs: Int, val exitFadeEasing: Easing,
    /** Black over everything behind, faded in and out with the layer. */
    val dim: Float = 0f
) {
    val enterMs get() = max(enterMoveMs, enterFadeMs)
    val exitMs get() = max(exitMoveMs, exitFadeMs)
}

private val Standard = CubicBezierEasing(0.2f, 0f, 0f, 1f)
private val StandardAccelerate = CubicBezierEasing(0.3f, 0f, 1f, 1f)
private val SineOut80 = CubicBezierEasing(0.17f, 0.17f, 0.2f, 1f)
private val AccelerateDecelerate = Easing { (cos((it + 1) * PI) / 2 + 0.5).toFloat() }

/** A centred alert: rises 20 dp as it fades in, lifts 10 dp as it fades out, over a 60% dim. */
internal val AlertMotion = LayerMotion(
    enterShift = { 20.dp.toPx() }, enterMoveMs = 220, enterMoveEasing = Standard,
    enterFadeMs = 220, enterFadeEasing = Standard,
    exitShift = { -10.dp.toPx() }, exitMoveMs = 150, exitMoveEasing = StandardAccelerate,
    exitFadeMs = 150, exitFadeEasing = StandardAccelerate,
    dim = 0.6f
)

/** A bottom sheet's layer: 100 px up and in on top of the sheet's own slide, and the same way out. */
internal val SheetMotion = LayerMotion(
    enterShift = { 100f }, enterMoveMs = 300, enterMoveEasing = SineOut80,
    enterFadeMs = 150, enterFadeEasing = SineOut80,
    exitShift = { 100f }, exitMoveMs = 300, exitMoveEasing = SineOut80,
    exitFadeMs = 100, exitFadeEasing = AccelerateDecelerate
)

/** True while a layer plays its way out: it should take no more touches or actions. */
internal val LocalLayerLeaving = compositionLocalOf { false }

private class Layer(val motion: LayerMotion?) {
    var locals by mutableStateOf<CompositionLocalContext?>(null)
    var dismiss: () -> Unit = {}
    var content: @Composable () -> Unit = {}
    var keepForExit: () -> Boolean = { true }
    var leaving by mutableStateOf(false)
    val fade = Animatable(if (motion == null) 1f else 0f)
    val shift = Animatable(0f)
    val dim = Animatable(0f)
}

private class MenuHostState {
    // Bottom to top. A layer opened from another one (an alert from a menu) goes over it.
    val layers = mutableStateListOf<Layer>()
    fun show(layer: Layer) { if (!layer.leaving && layer !in layers) layers.add(layer) }
    fun release(layer: Layer) {
        if (layer !in layers) return
        if (layer.motion != null && layer.keepForExit()) layer.leaving = true else layers.remove(layer)
    }
}

private val LocalMenuHost = staticCompositionLocalOf<MenuHostState?> { null }

/** Long-press menus, alerts and sheets draw over the app inside its own window. A window of
 * their own had to be built on every open and taken down on every close (a stutter each time),
 * and while a Popup window exists Compose checks where it is on screen every frame - ~120
 * wakeups a second with no menu up. */
@Composable
internal fun ContextMenuHost(content: @Composable () -> Unit) {
    val state = remember { MenuHostState() }
    // The status bar's colour isn't drawn by the app, so an alert's dim reaches it this way.
    LaunchedEffect(state) {
        snapshotFlow { state.layers.maxOfOrNull { it.dim.value } ?: 0f }
            .collect { SystemBarsState.layerDim = it }
    }
    CompositionLocalProvider(LocalMenuHost provides state) {
        content()
        for (layer in state.layers) key(layer) { MenuLayer(state, layer) }
    }
}

@Composable
private fun MenuLayer(state: MenuHostState, layer: Layer) {
    val motion = layer.motion
    BackHandler(enabled = !layer.leaving) { layer.dismiss() }
    // The menu covers the page: put away a keyboard left up by a search field under it.
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(Unit) { keyboard?.hide() }
    // Typing in it when it goes: the keyboard goes down with it, as with a window closing.
    var typingInside by remember { mutableStateOf(false) }
    LaunchedEffect(layer.leaving) { if (layer.leaving && typingInside) keyboard?.hide() }
    if (motion != null) {
        val density = LocalDensity.current
        LaunchedEffect(layer.leaving) {
            if (!layer.leaving) {
                launch {
                    layer.shift.snapTo(motion.enterShift(density))
                    layer.shift.animateTo(0f, tween(motion.enterMoveMs, easing = motion.enterMoveEasing))
                }
                launch { layer.fade.animateTo(1f, tween(motion.enterFadeMs, easing = motion.enterFadeEasing)) }
                if (motion.dim > 0f) launch { layer.dim.animateTo(motion.dim, tween(motion.enterMs, easing = LinearEasing)) }
            } else {
                coroutineScope {
                    launch { layer.shift.animateTo(motion.exitShift(density), tween(motion.exitMoveMs, easing = motion.exitMoveEasing)) }
                    launch { layer.fade.animateTo(0f, tween(motion.exitFadeMs, easing = motion.exitFadeEasing)) }
                    if (motion.dim > 0f) launch { layer.dim.animateTo(0f, tween(motion.exitMs, easing = LinearEasing)) }
                }
                state.layers.remove(layer)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (motion != null && motion.dim > 0f) {
            Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = layer.dim.value) })
        }
        Box(
            (if (motion == null) Modifier.fillMaxSize()
            else Modifier.fillMaxSize().graphicsLayer { alpha = layer.fade.value; translationY = layer.shift.value })
                .onFocusChanged { typingInside = it.hasFocus }
        ) {
            val locals = layer.locals ?: return@Box
            // Keep the originating page's palette, editing actions and player insets - but not
            // its row's pin: a focused field in the menu would pin a row that can be disposed
            // under it, and the pin would then be released twice.
            CompositionLocalProvider(locals) {
                CompositionLocalProvider(LocalPinnableContainer provides null, LocalLayerLeaving provides layer.leaving) {
                    layer.content()
                }
            }
        }
        // On its way out it takes no more touches, so nothing in it runs twice.
        if (layer.leaving) Box(Modifier.fillMaxSize().pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
            }
        })
    }
}

/**
 * Shows [content] over the whole app until this leaves the composition. With a [motion] it comes
 * in and goes out the way that motion says; it keeps showing its last content while it goes,
 * unless [keepForExit] says there's nothing left to see.
 */
@Composable
internal fun ContextMenuLayer(
    onDismissRequest: () -> Unit,
    motion: LayerMotion? = null,
    keepForExit: () -> Boolean = { true },
    content: @Composable () -> Unit
) {
    val state = LocalMenuHost.current
    if (state == null) {
        Popup(popupPositionProvider = WindowOriginPosition, onDismissRequest = onDismissRequest,
            properties = PopupProperties(focusable = true), content = content)
        return
    }
    val locals = currentCompositionLocalContext
    val latestContent by rememberUpdatedState(content)
    val latestDismiss by rememberUpdatedState(onDismissRequest)
    val latestKeep by rememberUpdatedState(keepForExit)
    val layer = remember {
        Layer(motion).apply {
            dismiss = { latestDismiss() }
            this.content = { latestContent() }
            this.keepForExit = { latestKeep() }
        }
    }
    SideEffect {
        layer.locals = locals
        state.show(layer)
    }
    DisposableEffect(state, layer) { onDispose { state.release(layer) } }
}
