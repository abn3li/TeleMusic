package com.abn3li.telemusic.ui.navigation

import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.unit.toSize
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import com.abn3li.telemusic.ui.theme.LocalPalette
import kotlin.math.ceil
import java.util.Random

private val FrostedBlurRadius = 24.dp

/** Fade only the material over artwork, leaving the header's controls fully visible. The glass
 * is whole by 70% of the way, before the bar's small title fades in, so the title never sits on
 * the page's own big title and details still showing through a half-faded bar. */
@Composable
internal fun BoxScope.FrostedHeaderBackground(backdrop: FrostedBackdrop, progress: () -> Float) {
    Box(
        Modifier.matchParentSize()
            .graphicsLayer { alpha = (progress() / 0.7f).coerceIn(0f, 1f) }
            .frostedSurface(backdrop, shape = RectangleShape, drawBorder = false)
    )
    // Below the bar its colour thins out over a short strip, so what scrolls under it softens
    // into the glass instead of being cut along a hard line.
    val palette = LocalPalette.current
    val light = palette.isLight
    val glass = palette.glassTint ?: if (light) Color(0xFFF7F7F9) else Color(0xFF0D0D0F)
    val edge = remember(glass, light) {
        androidx.compose.ui.graphics.Brush.verticalGradient(
            listOf(glass.copy(alpha = if (light) 0.73f else 0.8f), glass.copy(alpha = 0f))
        )
    }
    Box(
        Modifier.align(androidx.compose.ui.Alignment.BottomStart).fillMaxWidth().height(FrostedEdge)
            .graphicsLayer {
                translationY = size.height
                alpha = (progress() / 0.7f).coerceIn(0f, 1f)
            }
            .drawWithCache { onDrawBehind { drawRect(edge) } }
    )
}

private val FrostedEdge = 18.dp

/** The page is recorded once; each small glass surface reads the same display list. */
internal class FrostedBackdrop {
    val source = if (Build.VERSION.SDK_INT >= 31) NativeFrostedSource() else null
    // State, so the glass follows a page sliding in or out (it moves; its picture doesn't change).
    var position by mutableStateOf(Offset.Zero)
    var ready by mutableStateOf(false)
}

/** Headers and the dock sample the page's content, never a picture containing the headers. */
internal class FrostedBackdropHost {
    private val pages = mutableListOf<FrostedBackdrop>()
    var active by mutableStateOf<FrostedBackdrop?>(null)
        private set
    // The page under [active]: seen beside it while it slides in or out.
    var below by mutableStateOf<FrostedBackdrop?>(null)
        private set

    fun attach(backdrop: FrostedBackdrop) {
        pages.remove(backdrop)
        pages.add(backdrop)
        update()
    }

    fun detach(backdrop: FrostedBackdrop) {
        pages.remove(backdrop)
        update()
    }

    private fun update() {
        active = pages.lastOrNull()
        below = pages.getOrNull(pages.size - 2)
    }
}

internal val LocalFrostedBackdropHost = staticCompositionLocalOf<FrostedBackdropHost?> { null }
internal val LocalFrostedDockVisible = staticCompositionLocalOf { false }

@Composable
internal fun rememberFrostedBackdrop(): FrostedBackdrop {
    val backdrop = remember { FrostedBackdrop() }
    val host = LocalFrostedBackdropHost.current
    DisposableEffect(backdrop, host) {
        host?.attach(backdrop)
        onDispose {
            host?.detach(backdrop)
            if (Build.VERSION.SDK_INT >= 31) backdrop.source?.node?.discardDisplayList()
        }
    }
    return backdrop
}

internal fun Modifier.frostedBackdropSource(backdrop: FrostedBackdrop, background: Color): Modifier =
    onGloballyPositioned { backdrop.position = it.positionInRoot() }
        .drawWithContent {
            val source = backdrop.source
            if (Build.VERSION.SDK_INT >= 31 && source != null && drawContext.canvas.nativeCanvas.isHardwareAccelerated) {
                source.record(this, background)
                // A fading header may be recorded before the page's first draw. Invalidate its
                // initial solid fallback once, so the cached layer starts sampling the page.
                if (!backdrop.ready) backdrop.ready = true
            } else {
                drawContent()
            }
        }

@RequiresApi(31)
internal class NativeFrostedSource {
    val node = RenderNode("Page backdrop")
    var background = Color.Black
        private set

    fun record(scope: ContentDrawScope, background: Color) = with(scope) {
        this@NativeFrostedSource.background = background
        val width = size.width.toInt().coerceAtLeast(1)
        val height = size.height.toInt().coerceAtLeast(1)
        node.setPosition(0, 0, width, height)
        val destination = drawContext.canvas
        val recording = node.beginRecording(width, height)
        try {
            drawContext.canvas = Canvas(recording)
            // A real page colour keeps transparent gaps from turning the glass into sharp text.
            drawRect(background)
            drawContent()
        } finally {
            drawContext.canvas = destination
            node.endRecording()
        }
        destination.nativeCanvas.drawRenderNode(node)
    }
}

@Composable
internal fun Modifier.frostedSurface(
    backdrop: FrostedBackdrop,
    shape: Shape = RoundedCornerShape(percent = 50),
    drawBorder: Boolean = true,
    // Over the blur; null keeps the bar's denser veil.
    tintAlpha: Float? = null,
    // A lighter material of its own (the pinned account circle): its veil, its solid stand-in
    // when there's nothing to blur yet, and its edge.
    glass: FrostedGlass? = null
): Modifier {
    val palette = LocalPalette.current
    val light = palette.isLight
    var position by remember { mutableStateOf(Offset.Zero) }
    val surface = remember { if (Build.VERSION.SDK_INT >= 31) NativeFrostedSurface() else null }
    DisposableEffect(surface) {
        onDispose { if (Build.VERSION.SDK_INT >= 31) surface?.node?.discardDisplayList() }
    }
    return onGloballyPositioned { position = it.positionInRoot() }
        .clip(shape)
        .drawWithCache {
            val border = Stroke(0.5.dp.toPx())
            val tint = glass?.tint ?: palette.glassTint ?: if (light) Color(0xFFF7F7F9) else Color(0xFF0D0D0F)
            onDrawWithContent {
                val source = backdrop.source
                val canvas = drawContext.canvas.nativeCanvas
                val sampled = backdrop.ready && Build.VERSION.SDK_INT >= 31 && surface != null && source != null &&
                    source.node.hasDisplayList() && canvas.isHardwareAccelerated
                if (sampled) {
                    surface!!.draw(this, source!!, position - backdrop.position)
                    // Add grain at display resolution. Upscaling the blur must not enlarge its dots.
                    drawRect(FrostedGrain.brush)
                }
                when {
                    sampled && glass != null -> drawRect(glass.tint)
                    sampled -> drawRect(tint.copy(alpha = tintAlpha ?: if (light) 0.73f else 0.8f))
                    glass != null -> drawRect(glass.solid)
                    else -> drawRect(tint)
                }
                if (drawBorder) {
                    drawRoundRect(glass?.edge ?: Color.White.copy(alpha = 0.10f), cornerRadius = CornerRadius(size.height / 2f), style = border)
                }
                drawContent()
            }
        }
}

/** A frosted material lighter than the bars': [tint] over the blur, [solid] without one, [edge] around it. */
internal class FrostedGlass(val tint: Color, val solid: Color, val edge: Color)

/** The dock's own glass, with a clearer edge: on a bare page the edge is what shows the circle. */
internal fun pinnedGlass(light: Boolean): FrostedGlass {
    val tint = if (light) Color(0xFFF7F7F9) else Color(0xFF0D0D0F)
    return FrostedGlass(tint.copy(alpha = DockGlassTint(light)), tint,
        if (light) Color.Black.copy(alpha = 0.08f) else Color.White.copy(alpha = 0.26f))
}

/** Capsules (the dock's player and tabs) that share one frosted material - see [frostedCapsuleGroup]. */
internal class FrostedCapsules {
    val bounds = mutableStateMapOf<Int, Rect>()
    // While true (the dock moving with the player) the glass is not blurred again: the blur
    // already made is drawn moved, grown and faded with each capsule ([moves]) - the same
    // glass throughout, so nothing is swapped (or flashes) when the movement ends.
    var moving: () -> Boolean = { false }
    val moves = mutableMapOf<Int, () -> CapsuleMove>()
}

/** Where a capsule is drawn while it moves: shifted by [dx] and [dy], faded, or at [grown] with
 * [corner] instead of its own place and round ends. */
internal class CapsuleMove(
    val dx: Float = 0f, val dy: Float = 0f, val alpha: Float = 1f,
    val grown: Rect? = null, val corner: Float = 0f
)

/** One of [capsules]: its place in the group, so the group's material shows inside it. */
@Composable
internal fun Modifier.frostedCapsule(capsules: FrostedCapsules, id: Int): Modifier {
    DisposableEffect(capsules, id) { onDispose { capsules.bounds.remove(id) } }
    return onPlaced { coordinates ->
        // Its resting place only: mid-movement this position already includes the capsule's own
        // shift, which the group adds again ([CapsuleMove]) - the glass then ran ahead of it.
        if (capsules.moving()) return@onPlaced
        val rect = Rect(coordinates.positionInParent(), coordinates.size.toSize())
        if (capsules.bounds[id] != rect) capsules.bounds[id] = rect
    }.clip(RoundedCornerShape(percent = 50))
}

/**
 * The frosted material for several capsules at once: the page behind them is blurred once for
 * the whole group, then shown only inside each capsule ([frostedCapsule] on the children) -
 * half the work of blurring each capsule on its own, every frame the page behind changes.
 */
@Composable
internal fun Modifier.frostedCapsuleGroup(backdrop: FrostedBackdrop, capsules: FrostedCapsules, below: FrostedBackdrop? = null): Modifier {
    val light = LocalPalette.current.isLight
    var position by remember { mutableStateOf(Offset.Zero) }
    val surface = remember { if (Build.VERSION.SDK_INT >= 31) NativeFrostedSurface() else null }
    DisposableEffect(surface) {
        onDispose { if (Build.VERSION.SDK_INT >= 31) surface?.discard() }
    }
    return onGloballyPositioned { position = it.positionInRoot() }
        .drawWithCache {
            // The capsule outlines change on layout, not with every scrolled pixel behind them.
            val shapes = capsules.bounds.values.toList()
            val path = Path().apply {
                shapes.forEach { addRoundRect(RoundRect(it, CornerRadius(it.height / 2f))) }
            }
            val border = Stroke(0.5.dp.toPx())
            val tint = if (light) Color(0xFFF7F7F9) else Color(0xFF0D0D0F)
            onDrawWithContent {
                if (capsules.moving()) {
                    drawMovingCapsules(capsules, surface, light)
                    drawContent()
                    return@onDrawWithContent
                }
                if (shapes.isNotEmpty()) {
                    val canvas = drawContext.canvas.nativeCanvas
                    val top = backdrop.drawnSource()
                    val under = below?.drawnSource()
                    val sampled = Build.VERSION.SDK_INT >= 31 && surface != null && (top != null || under != null) &&
                        canvas.isHardwareAccelerated
                    clipPath(path) {
                        if (sampled) {
                            surface!!.draw(this, top, position - backdrop.position, under, position - (below?.position ?: Offset.Zero))
                            drawRect(FrostedGrain.brush)
                        }
                        drawRect(tint.copy(alpha = if (sampled) DockGlassTint(light) else 1f))
                    }
                    shapes.forEach {
                        drawRoundRect(Color.White.copy(alpha = DockGlassEdge), topLeft = it.topLeft, size = it.size,
                            cornerRadius = CornerRadius(it.height / 2f), style = border)
                    }
                }
                drawContent()
            }
        }
}

// The dock is clearer glass than the headers: more of the page shows through its blur, with a
// brighter edge to hold its shape. Light glass stays whiter, or dark artwork under it turns it
// grey and the grey labels on it fade.
internal fun DockGlassTint(light: Boolean) = if (light) 0.72f else 0.58f
private const val DockGlassEdge = 0.16f

/** The page's picture, once it has one to sample. */
private fun FrostedBackdrop.drawnSource(): NativeFrostedSource? =
    source?.takeIf { ready && Build.VERSION.SDK_INT >= 31 && it.node.hasDisplayList() }

/** The capsules mid-movement: the blur last made, moved and faded with each one - not made again. */
private fun DrawScope.drawMovingCapsules(capsules: FrostedCapsules, surface: NativeFrostedSurface?, light: Boolean) {
    val tint = if (light) Color(0xFFF7F7F9) else Color(0xFF0D0D0F)
    val recorded = Build.VERSION.SDK_INT >= 31 && surface != null && surface.hasRecording()
    val shown = capsules.bounds.mapNotNull { (id, resting) ->
        val move = capsules.moves[id]?.invoke() ?: CapsuleMove()
        if (move.alpha <= 0.001f) null else resting to move
    }
    // Drawn in every frame of the movement, even with every capsule faded out: a picture the
    // screen stops drawing is thrown away, and the capsules then came back as plain black until
    // the glass was made again - a flash as the player finished closing. Not the finished blur
    // here: under the open player that one would be made again whenever the page changes.
    if (recorded && shown.isEmpty()) clipRect(0f, 0f, 0f, 0f) { surface!!.drawRecorded(this) }
    val border = Stroke(0.5.dp.toPx())
    for ((resting, move) in shown) {
        val rect = move.grown ?: resting
        val corner = CornerRadius(if (move.grown != null) move.corner else rect.height / 2f)
        withTransform({ translate(move.dx, move.dy) }) {
            val outline = Path().apply { addRoundRect(RoundRect(rect, corner)) }
            clipPath(outline) {
                drawIntoCanvas { canvas ->
                    // One capsule's glass faded as a whole (an offscreen layer, only while it fades).
                    val fading = move.alpha < 1f
                    if (fading) canvas.saveLayer(rect, androidx.compose.ui.graphics.Paint().apply { alpha = move.alpha })
                    if (recorded) {
                        surface!!.drawFinished(this)
                        drawRect(FrostedGrain.brush)
                    }
                    drawRect(tint.copy(alpha = if (recorded) DockGlassTint(light) else 1f))
                    if (fading) canvas.restore()
                }
            }
            drawRoundRect(Color.White.copy(alpha = DockGlassEdge * move.alpha), topLeft = rect.topLeft, size = rect.size,
                cornerRadius = corner, style = border)
        }
    }
}

@RequiresApi(31)
internal class NativeFrostedSurface {
    val node = RenderNode("Frosted surface")
    private var effectWidth = 0
    private var effectHeight = 0
    private var effectDensity = 0f
    private var blurEffect: RenderEffect? = null
    // How the last recording maps back onto the surface (see drawRecorded).
    private var recordedPadding = 0f
    private var recordedScale = 1f
    private var recordedSource: NativeFrostedSource? = null
    private var recordedPosition = Offset.Unspecified
    private var recordedUnder: NativeFrostedSource? = null
    private var recordedUnderPosition = Offset.Unspecified
    private var recordedBackground = Color.Unspecified

    // The finished blur as a plain picture (see drawFinished).
    private var finished: RenderNode? = null

    fun hasRecording(): Boolean = node.hasDisplayList()

    fun discard() {
        node.discardDisplayList()
        finished?.discardDisplayList()
    }

    /** The blur as last recorded, drawn again without recording it. */
    fun drawRecorded(scope: DrawScope) = scope.place(node)

    /**
     * The blur as last recorded, from a picture of it already finished: for drawing it several
     * times, or through a clip that moves. Android keeps a blur only for the clip it was drawn
     * through, so [node] itself is blurred again for every new one - each capsule, each frame.
     */
    fun drawFinished(scope: DrawScope) {
        val picture = finished ?: RenderNode("Finished glass").also {
            it.setUseCompositingLayer(true, null)
            finished = it
        }
        // It holds the live blur, so a page that changes under it still shows. Recorded once a
        // movement: Android discards it when it is no longer drawn.
        if (!picture.hasDisplayList() || picture.width != node.width || picture.height != node.height) {
            picture.setPosition(0, 0, node.width, node.height)
            val recording = picture.beginRecording(node.width, node.height)
            try {
                recording.drawRenderNode(node)
            } finally {
                picture.endRecording()
            }
        }
        scope.place(picture)
    }

    /** [picture], recorded small and with a margin, over the surface at its real size. */
    private fun DrawScope.place(picture: RenderNode) {
        val canvas = drawContext.canvas.nativeCanvas
        canvas.save()
        try {
            canvas.translate(-recordedPadding, -recordedPadding)
            canvas.scale(1f / recordedScale, 1f / recordedScale)
            canvas.drawRenderNode(picture)
        } finally {
            canvas.restore()
        }
    }

    fun draw(scope: DrawScope, source: NativeFrostedSource, position: Offset) = draw(scope, source, position, null, Offset.Zero)

    /** Samples [source] - and [under] where [source] doesn't reach, as when it slides in over it. */
    fun draw(scope: DrawScope, source: NativeFrostedSource?, position: Offset, under: NativeFrostedSource?, underPosition: Offset) = with(scope) {
        // Nine times fewer pixels than a full-resolution effect, confined to these small pills.
        val scale = 0.33f
        // Enough of the neighbourhood that the edge does not turn into a streak (the blur's sigma is
        // about 0.6 of its radius, so 1.5 radii covers ~2.5 sigma) - a wider margin only added
        // pixels to blur on every frame.
        val padding = FrostedBlurRadius.toPx() * 1.5f
        val width = ceil((size.width + padding * 2) * scale).toInt().coerceAtLeast(1)
        val height = ceil((size.height + padding * 2) * scale).toInt().coerceAtLeast(1)
        val geometryChanged = width != effectWidth || height != effectHeight || density != effectDensity
        if (geometryChanged) {
            node.setPosition(0, 0, width, height)
            if (blurEffect == null || density != effectDensity) {
                val radius = FrostedBlurRadius.toPx() * scale
                blurEffect = RenderEffect.createBlurEffect(radius, radius, Shader.TileMode.CLAMP)
            }
            node.setRenderEffect(blurEffect!!)
            effectWidth = width
            effectHeight = height
            effectDensity = density
        }
        // A display list holds a live reference to its child RenderNode. Scrolling updates the
        // page node; the sampling commands stay the same until this surface moves or resizes.
        // Check hasDisplayList too: Android can discard a layer while it is off screen.
        // Once the top page covers this surface, the one under it can't be seen.
        val covers = source != null && position.x >= 0f && position.y >= 0f &&
            position.x + size.width <= source.node.width && position.y + size.height <= source.node.height
        val shownUnder = if (covers) null else under
        val background = (source ?: under)!!.background
        if (geometryChanged || recordedSource !== source || recordedPosition != position ||
            recordedUnder !== shownUnder || (shownUnder != null && recordedUnderPosition != underPosition) ||
            recordedBackground != background || !node.hasDisplayList()) {
            val recording = node.beginRecording(width, height)
            try {
                recording.drawColor(background.toArgb())
                recording.scale(scale, scale)
                recording.translate(padding, padding)
                for ((page, at) in listOf(shownUnder to underPosition, source to position)) {
                    if (page == null) continue
                    recording.save()
                    recording.translate(-at.x, -at.y)
                    recording.clipRect(at.x - padding, at.y - padding, at.x + size.width + padding, at.y + size.height + padding)
                    recording.drawRenderNode(page.node)
                    recording.restore()
                }
            } finally {
                node.endRecording()
            }
            recordedSource = source
            recordedPosition = position
            recordedUnder = shownUnder
            recordedUnderPosition = underPosition
            recordedBackground = background
            recordedPadding = padding
            recordedScale = scale
        }
        drawRecorded(this)
    }
}

/** Fine, faint grain softens banding without black/white speckles. Generated once and shared. */
private object FrostedGrain {
    val brush by lazy {
        val random = Random(41L)
        val pixels = IntArray(128 * 128) {
            val value = (128 + random.nextGaussian() * 18).toInt().coerceIn(96, 160)
            (12 shl 24) or (value shl 16) or (value shl 8) or value
        }
        val texture = Bitmap.createBitmap(pixels, 128, 128, Bitmap.Config.ARGB_8888)
        val shader = BitmapShader(texture, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        ShaderBrush(shader)
    }
}

