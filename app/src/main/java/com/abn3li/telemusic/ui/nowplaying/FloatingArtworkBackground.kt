package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.CompositingStrategy
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.LruCache
import androidx.compose.animation.Crossfade
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.ImageShader
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

private const val BACKDROP_SIZE_PX = 96
private const val KEN_BURNS_STEP_MS = 9_000
// Minimum gap between drift updates: on a 120Hz screen that's every second frame (60fps), on
// a 60Hz screen every frame. Just under 1/60s so a frame arriving a hair early still counts.
private const val KEN_BURNS_FRAME_NANOS = 15_500_000L

// How far past the screen's edges the backdrop is painted, as a part of its size: at the far end of
// the drift a corner of the screen reaches just outside the picture (6% at most).
private const val BACKDROP_REACH = 0.25f

/** The blurred artwork, its one average colour, and whether nothing shows through it. */
private class Backdrop(val image: ImageBitmap, val tone: Color, val opaque: Boolean)

private val backdropCache = LruCache<String, Backdrop>(8)

/**
 * Full-screen "floating light" backdrop: the artwork, saturated and heavily blurred, drifting
 * slowly in a Ken Burns pan/zoom/rotate behind the player.
 *
 * The blur is done once per song on a tiny 96px copy on the CPU, so each frame the GPU only
 * scales one small texture - no per-frame RenderEffect. The drift only runs while [animate] is
 * true (player expanded and playing); when it turns false the coroutine is cancelled and the
 * image simply holds its current position.
 */
@OptIn(ExperimentalAnimationApi::class)
@Composable
fun FloatingArtworkBackground(
    artwork: String?,
    animate: Boolean,
    dim: Float,
    // How much of the artwork's plain colour lies over its blur (as the player opens and closes).
    plain: () -> Float,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var backdrop by remember { mutableStateOf(artwork?.let { backdropCache.get(it) }) }

    LaunchedEffect(artwork) {
        if (artwork.isNullOrEmpty()) {
            backdrop = null
            return@LaunchedEffect
        }
        backdropCache.get(artwork)?.let { backdrop = it; return@LaunchedEffect }
        val built = withContext(Dispatchers.IO) { buildBackdrop(context, artwork) } ?: return@LaunchedEffect
        backdropCache.put(artwork, built)
        backdrop = built
    }

    var scale by remember { mutableFloatStateOf(1.6f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }
    var rotation by remember { mutableFloatStateOf(0f) }

    // Driven at a steady ~60fps instead of every display frame (up to 120Hz): 30fps looked
    // choppy, while 120 would repaint the whole screen twice as often for no visible gain. It
    // skips whole frames rather than sleeping between them - a fixed delay() plus the wait for
    // the next frame alternated 16ms and 25ms steps (~44fps), which read as stutter, and a
    // shorter sleep to skip the in-between frame measured worse still (half the frames late).
    // Frames it skips change no state, so they draw nothing. withFrameNanos suspends while the app is in
    // the background, so this stops there on its own.
    // Nothing to drift without a cover: a song with no artwork used to run this loop anyway.
    val hasBackdrop = backdrop != null
    LaunchedEffect(animate, hasBackdrop) {
        if (!animate || !hasBackdrop) return@LaunchedEffect
        while (true) {
            val from = floatArrayOf(scale, offsetX, offsetY, rotation)
            val to = floatArrayOf(
                1.5f + Random.nextFloat() * 0.5f,
                Random.nextFloat() * 0.3f - 0.15f,
                Random.nextFloat() * 0.24f - 0.12f,
                Random.nextFloat() * 16f - 8f
            )
            val startNanos = withFrameNanos { it }
            var lastUpdate = startNanos
            var fraction = 0f
            while (fraction < 1f) {
                val now = withFrameNanos { it }
                if (now - lastUpdate < KEN_BURNS_FRAME_NANOS) continue
                lastUpdate = now
                fraction = ((now - startNanos) / 1_000_000f / KEN_BURNS_STEP_MS).coerceIn(0f, 1f)
                val eased = FastOutSlowInEasing.transform(fraction)
                scale = from[0] + (to[0] - from[0]) * eased
                offsetX = from[1] + (to[1] - from[1]) * eased
                offsetY = from[2] + (to[2] - from[2]) * eased
                rotation = from[3] + (to[3] - from[3]) * eased
            }
        }
    }

    val animatedDim by animateFloatAsState(targetValue = dim, animationSpec = tween(350), label = "backdropDim")

    val change = updateTransition(backdrop, label = "backdropCrossfade")
    Box(
        modifier
            .fillMaxSize()
            .drawWithCache {
                val page = Brush.verticalGradient(listOf(Color(0xFF2A2A2E), Color(0xFF0B0B0C)))
                onDrawBehind {
                    // Only without a backdrop, or while one fades in: a settled one covers all of
                    // this, and the whole screen was painted twice on every frame.
                    val covered = change.targetState?.opaque == true &&
                        change.currentState === change.targetState && !change.isRunning
                    if (!covered) drawRect(page, colorFilter = dimmed(animatedDim))
                }
            }
    ) {
        change.Crossfade(animationSpec = tween(700)) { shown ->
            if (shown != null) {
                Box(Modifier.fillMaxSize()
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                        translationX = offsetX * size.width
                        translationY = offsetY * size.height
                        rotationZ = rotation
                    }
                    .drawWithCache {
                        // The artwork filling the screen, its edges carried on past it.
                        val picture = ShaderBrush(ImageShader(shown.image))
                        val fit = maxOf(size.width / shown.image.width, size.height / shown.image.height)
                        val left = (size.width - shown.image.width * fit) / 2f
                        val top = (size.height - shown.image.height * fit) / 2f
                        val reach = Offset(size.width * BACKDROP_REACH, size.height * BACKDROP_REACH)
                        val from = Offset((-reach.x - left) / fit, (-reach.y - top) / fit)
                        val area = Size((size.width + 2 * reach.x) / fit, (size.height + 2 * reach.y) / fit)
                        onDrawBehind {
                            withTransform({ translate(left, top); scale(fit, fit, Offset.Zero) }) {
                                drawRect(picture, from, area, colorFilter = dimmed(animatedDim))
                            }
                        }
                    })
            }
        }
        val tone = backdrop?.tone ?: Color(0xFF1A1A1C)
        Box(Modifier.fillMaxSize()
            .graphicsLayer { alpha = plain(); compositingStrategy = CompositingStrategy.ModulateAlpha }
            .drawBehind { drawRect(tone, colorFilter = dimmed(animatedDim)) })
    }
}

/** Darkened as if under a black of this [dim], in the picture's own drawing: a see-through black
 * over it blended the whole screen once more on every frame. */
private fun dimmed(dim: Float): ColorFilter = (1f - dim).let { ColorFilter.tint(Color(it, it, it), BlendMode.Modulate) }

private suspend fun buildBackdrop(context: Context, artwork: String): Backdrop? =
    buildBlurredArtwork(context, artwork, BACKDROP_SIZE_PX, blurRadius = 3, blurPasses = 2)

/** [artwork] at [sizePx] square, saturated, slightly darkened and box-blurred [blurPasses] times
 * at [blurRadius] (repeated box blurs approximate a gaussian) - on the CPU, once. */
private suspend fun buildBlurredArtwork(
    context: Context,
    artwork: String,
    sizePx: Int,
    blurRadius: Int,
    blurPasses: Int
): Backdrop? {
    val request = ImageRequest.Builder(context)
        .data(artwork)
        .size(sizePx * 2)
        .allowHardware(false)
        .build()
    val result = context.imageLoader.execute(request) as? SuccessResult ?: return null
    val source = result.drawable.toBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)

    val graded = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    Canvas(graded).apply {
        val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(1.9f) })
        }
        drawBitmap(source, 0f, 0f, paint)
        drawColor(0x4D000000)
    }

    val pixels = IntArray(sizePx * sizePx)
    graded.getPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    repeat(blurPasses) { boxBlur(pixels, sizePx, sizePx, radius = blurRadius) }
    graded.setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
    var r = 0; var g = 0; var b = 0
    for (p in pixels) { r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF }
    return Backdrop(graded.asImageBitmap(), Color(r / pixels.size, g / pixels.size, b / pixels.size),
        // A cover with see-through parts still needs the page's colour under it.
        opaque = pixels.all { it ushr 24 >= 254 })
}

// Separable box blur (horizontal then vertical pass) with edge clamping. Repeated passes of this
// approximate a gaussian; on a 96x96 image it costs well under a millisecond.
private fun boxBlur(pixels: IntArray, width: Int, height: Int, radius: Int) {
    val temp = IntArray(pixels.size)
    blurPass(pixels, temp, width, height, radius, horizontal = true)
    blurPass(temp, pixels, width, height, radius, horizontal = false)
}

private fun blurPass(src: IntArray, dst: IntArray, width: Int, height: Int, radius: Int, horizontal: Boolean) {
    val lineCount = if (horizontal) height else width
    val lineLength = if (horizontal) width else height
    val window = radius * 2 + 1
    for (line in 0 until lineCount) {
        var a = 0; var r = 0; var g = 0; var b = 0
        fun pixelAt(i: Int): Int {
            val clamped = i.coerceIn(0, lineLength - 1)
            return if (horizontal) src[line * width + clamped] else src[clamped * width + line]
        }
        for (i in -radius..radius) {
            val p = pixelAt(i)
            a += p ushr 24; r += (p shr 16) and 0xFF; g += (p shr 8) and 0xFF; b += p and 0xFF
        }
        for (i in 0 until lineLength) {
            val out = ((a / window) shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (b / window)
            if (horizontal) dst[line * width + i] = out else dst[i * width + line] = out
            val leaving = pixelAt(i - radius)
            val entering = pixelAt(i + radius + 1)
            a += (entering ushr 24) - (leaving ushr 24)
            r += ((entering shr 16) and 0xFF) - ((leaving shr 16) and 0xFF)
            g += ((entering shr 8) and 0xFF) - ((leaving shr 8) and 0xFF)
            b += (entering and 0xFF) - (leaving and 0xFF)
        }
    }
}
