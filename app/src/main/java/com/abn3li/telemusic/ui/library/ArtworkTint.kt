package com.abn3li.telemusic.ui.library

import android.graphics.Bitmap
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.abn3li.telemusic.ui.theme.AppPalette
import com.abn3li.telemusic.ui.theme.DarkPalette
import com.abn3li.telemusic.ui.theme.LocalPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The colour an album, playlist or artist page takes from its artwork: the
 * artwork's main colour, deepened so white text reads on it. Worked out once per artwork from a
 * tiny copy and kept on the phone, so every later visit opens on it.
 */
internal object ArtworkTints {
    private val cache = LruCache<String, Int>(96)
    private var saved: android.content.SharedPreferences? = null

    /** Starts reading the kept colours, so they're there when the first page opens. */
    fun init(context: android.content.Context) {
        saved = context.getSharedPreferences("artwork_tints", android.content.Context.MODE_PRIVATE)
    }

    private fun keyOf(urls: List<String>) = urls.joinToString("|") { pictureId(it) }

    fun cached(urls: List<String>): Color? {
        if (urls.isEmpty()) return null
        val key = keyOf(urls)
        val argb = cache.get(key) ?: saved?.takeIf { it.contains(key) }?.getInt(key, 0)?.also { cache.put(key, it) }
        return argb?.let { Color(it) }
    }

    private fun keep(key: String, argb: Int, save: Boolean = true) {
        cache.put(key, argb)
        val prefs = saved?.takeIf { save } ?: return
        // Full: started over. Each colour is worked out again the next time its page opens.
        val full = prefs.all.size >= MAX_SAVED
        prefs.edit().apply { if (full) clear() }.putInt(key, argb).apply()
    }

    private const val MAX_SAVED = 1500

    // The artwork a page was opened from (its Library tile), by whether it's an artist and its
    // title: a YouTube page takes its colour from it at once, before its own artwork has loaded.
    // Artist and title together, so an artist and their self-titled album don't share one.
    private val hints = LruCache<String, List<String>>(64)

    private fun hintKey(artist: Boolean, title: String) = (if (artist) "artist:" else "page:") + title.lowercase()

    /** The artwork of the tile just tapped: always the latest, so another page with the same title
     * (two playlists called "Chill", two artists of one name) never opens with this one's picture.
     * No artwork on the tile: what was kept for that title goes too. */
    fun hint(artist: Boolean, title: String, urls: List<String>) {
        val shown = urls.filter { it.isNotEmpty() }
        val key = hintKey(artist, title)
        if (shown.isNotEmpty()) hints.put(key, shown) else hints.remove(key)
    }

    /** The page's own artwork, once loaded: the next visit starts on the colour it ended on. */
    fun settle(artist: Boolean, title: String, url: String) {
        if (url.isNotEmpty()) hints.put(hintKey(artist, title), listOf(url))
    }

    fun hintFor(artist: Boolean, title: String): List<String>? = hints.get(hintKey(artist, title))

    /** [url]'s colour ahead of its page, from [small] (a smaller copy of it) when there is one. */
    suspend fun warm(context: android.content.Context, url: String, small: String?) {
        if (cached(listOf(url)) != null) return
        val color = small?.let { of(context, listOf(it)) } ?: of(context, listOf(url)) ?: return
        keep(keyOf(listOf(url)), color.toArgb())
    }

    suspend fun of(context: android.content.Context, urls: List<String>): Color? {
        if (urls.isEmpty()) return null
        cached(urls)?.let { return it }
        val key = keyOf(urls)
        val bitmaps = urls.take(4).mapNotNull { url ->
            val request = ImageRequest.Builder(context).data(url).size(32).allowHardware(false).build()
            (context.imageLoader.execute(request) as? SuccessResult)?.drawable?.toBitmap(32, 32, Bitmap.Config.ARGB_8888)
        }
        if (bitmaps.isEmpty()) return null
        val argb = withContext(Dispatchers.Default) { pageColorOf(bitmaps) }
        // With a cover missing it's only a stand-in: not kept for later visits.
        keep(key, argb, save = bitmaps.size == urls.take(4).size)
        return Color(argb)
    }

    /** The artwork's strongest colour: colourful pixels are grouped by hue and the heaviest
     * group wins, so a cover with red and blue gives red or blue, not the brown between them.
     * Mostly grey artwork keeps its plain average. Then set to a depth where white text stays clear. */
    private fun pageColorOf(bitmaps: List<Bitmap>): Int {
        val bins = 18
        val binR = DoubleArray(bins); val binG = DoubleArray(bins); val binB = DoubleArray(bins); val binW = DoubleArray(bins)
        var plainR = 0.0; var plainG = 0.0; var plainB = 0.0; var count = 0
        val hsl = FloatArray(3)
        for (bitmap in bitmaps) {
            val pixels = IntArray(bitmap.width * bitmap.height)
            bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
            for (p in pixels) {
                if ((p ushr 24) < 200) continue
                val pr = (p shr 16) and 0xFF; val pg = (p shr 8) and 0xFF; val pb = p and 0xFF
                plainR += pr; plainG += pg; plainB += pb; count++
                ColorUtils.RGBToHSL(pr, pg, pb, hsl)
                if (hsl[1] < 0.18f || hsl[2] < 0.10f || hsl[2] > 0.92f) continue
                val w = hsl[1] * hsl[1] * (1.0 - kotlin.math.abs(hsl[2] - 0.5) * 1.4)
                val bin = ((hsl[0] / 360f) * bins).toInt().coerceIn(0, bins - 1)
                binR[bin] += pr * w; binG[bin] += pg * w; binB[bin] += pb * w; binW[bin] += w
            }
        }
        // A hue's weight counts its neighbours a little, so a colour split across two bins still wins.
        var best = -1; var bestScore = 0.0; var total = 0.0
        for (i in 0 until bins) {
            total += binW[i]
            val score = binW[i] + 0.5 * (binW[(i + 1) % bins] + binW[(i + bins - 1) % bins])
            if (score > bestScore) { bestScore = score; best = i }
        }
        // How much colour the artwork has: plenty (a bold cover), a little (a soft photo - blonde
        // hair, skin, a warm room), or none (black and white).
        val colour = if (count > 0) total / count else 0.0
        val colourful = colour > 0.03
        val soft = !colourful && colour > 0.003
        val (fr, fg, fb) = when {
            (colourful || soft) && best >= 0 && binW[best] > 0.0 -> Triple(binR[best] / binW[best], binG[best] / binW[best], binB[best] / binW[best])
            count > 0 -> Triple(plainR / count, plainG / count, plainB / count)
            else -> Triple(40.0, 40.0, 46.0)
        }
        ColorUtils.RGBToHSL(fr.toInt(), fg.toInt(), fb.toInt(), hsl)
        hsl[1] = when {
            colourful -> hsl[1].coerceIn(0.38f, 0.68f)
            soft -> hsl[1].coerceIn(0.24f, 0.40f)
            else -> hsl[1].coerceAtMost(0.12f)
        }
        hsl[2] = hsl[2].coerceIn(0.17f, 0.28f)
        return ColorUtils.HSLToColor(hsl)
    }
}

/** The dark palette on a page coloured [tint]: cards, dividers and text sit on that colour. */
internal fun tintedPalette(tint: Color): AppPalette = DarkPalette.copy(
    background = tint,
    // Solid, not see-through white: menus and cards are drawn in these over other content.
    field = Color.White.copy(alpha = 0.10f).compositeOver(tint),
    raised = Color.White.copy(alpha = 0.16f).compositeOver(tint),
    hairline = Color.White.copy(alpha = 0.15f),
    groupedBackground = tint,
    groupedCard = Color.White.copy(alpha = 0.10f).compositeOver(tint),
    glassTint = tint,
)

/** One name for a picture whatever size its link asks for; a file on the phone also by when it was
 * written, as a new picture can take the same name. */
internal fun pictureId(url: String): String = when {
    "googleusercontent.com" in url -> url.substringBefore('=')
    url.startsWith("/") -> url + ":" + java.io.File(url).lastModified()
    else -> com.abn3li.telemusic.data.browse.fullSizeArtwork(url) ?: url
}

/** The one colour a page has for as long as it's open, and when it's come back to. */
@androidx.compose.runtime.Stable
internal class PageTint(argb: Int?) {
    var color by androidx.compose.runtime.mutableStateOf(argb?.let { Color(it) })
}

@Composable
internal fun rememberPageTint(): PageTint = androidx.compose.runtime.saveable.rememberSaveable(
    saver = androidx.compose.runtime.saveable.Saver<PageTint, Int>(save = { it.color?.toArgb() }, restore = { PageTint(it) })
) { PageTint(null) }

/** Set by a page drawn in two parts (while loading, then loaded), so both have the same colour. */
internal val LocalPageTint = androidx.compose.runtime.compositionLocalOf<PageTint?> { null }

/** The cover the user chose for the page: choosing another is the one thing that recolours it. */
internal val LocalChosenCover = androidx.compose.runtime.compositionLocalOf<String?> { null }

/** False while the page's colour is being worked out: its picture waits, so both fade in together. */
internal val LocalPictureReady = androidx.compose.runtime.compositionLocalOf { true }

/**
 * Runs [content] on the colour of the artwork at [urls], with [tinted] telling it whether the page
 * is coloured yet. The first colour known stays, whatever artwork comes after it. No artwork: the
 * theme's own page.
 */
@Composable
internal fun ArtworkTintedPage(urls: List<String>, fallback: List<String> = emptyList(), content: @Composable (tinted: Boolean) -> Unit) {
    val context = LocalContext.current
    val key = remember(urls, fallback) { urls.filter { it.isNotEmpty() }.ifEmpty { fallback.filter { it.isNotEmpty() } } }
    val page = LocalPageTint.current ?: rememberPageTint()
    // Starts on what's known: this artwork's colour, else the one the page was opened with.
    remember(page) {
        if (page.color == null) page.color = ArtworkTints.cached(key) ?: ArtworkTints.cached(fallback.filter { it.isNotEmpty() })
        page
    }
    val chosen = LocalChosenCover.current
    val lastChosen = remember { arrayOf(chosen) }
    var tried by remember(key) { androidx.compose.runtime.mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(key, chosen) {
        val changed = chosen != null && lastChosen[0] != null && chosen != lastChosen[0]
        if (chosen != null) lastChosen[0] = chosen
        if (key.isEmpty()) return@LaunchedEffect
        // A picture is never held back for long.
        val limit = launch { kotlinx.coroutines.delay(2500); tried = true }
        val color = runCatching { ArtworkTints.of(context, key) }.getOrNull()
        if (color != null && (page.color == null || changed)) page.color = color
        limit.cancel()
        tried = true
    }
    val base = LocalPalette.current
    val opened = remember { android.os.SystemClock.uptimeMillis() }
    val tint = remember { androidx.compose.animation.Animatable(page.color ?: base.background) }
    val target = page.color ?: base.background
    androidx.compose.runtime.LaunchedEffect(target) {
        // Known a moment after the page opened: put straight on, as a fade that short reads as a flash.
        if (android.os.SystemClock.uptimeMillis() - opened < 100) tint.snapTo(target)
        else tint.animateTo(target, tween(320))
    }
    val shown = tint.value
    val tinted = page.color != null
    // One call site either way, so the page keeps its state (scroll, search) when the colour arrives.
    val palette = remember(shown, tinted, base) { if (tinted) tintedPalette(shown) else base }
    // The page's big artwork first: song thumbnails wait until it's in, or a moment at most.
    val gate = remember { ArtworkGate() }
    androidx.compose.runtime.LaunchedEffect(key) {
        if (gate.open) return@LaunchedEffect
        // No big artwork (yet): nothing to wait for. A page whose picture comes with its data
        // loads its rows with that data anyway.
        if (key.isNotEmpty()) kotlinx.coroutines.withTimeoutOrNull(2000) {
            context.imageLoader.execute(ImageRequest.Builder(context).data(key.first()).size(720).build())
        }
        gate.open = true
    }
    CompositionLocalProvider(LocalPalette provides palette, LocalArtworkGate provides gate,
        LocalPictureReady provides (tinted || tried)) { content(tinted) }
}

/** Fades this out as it nears the top bar ([barBottom], on screen), so a page's big title and
 * buttons never slide under Back and the menu. Only the layer's alpha changes as the page scrolls. */
@Composable
internal fun Modifier.fadeBeforeBar(
    barBottom: MutableFloatState,
    // How far down the item it starts counting from, and over how much it fades: a tall cover
    // that starts right under the bar fades from its middle, not its top edge.
    from: androidx.compose.ui.unit.Dp = 0.dp,
    over: androidx.compose.ui.unit.Dp = 48.dp
): Modifier {
    val top = remember { mutableFloatStateOf(Float.MAX_VALUE) }
    val density = LocalDensity.current
    val lead = with(density) { from.toPx() }
    val range = with(density) { over.toPx() }
    return onGloballyPositioned { top.floatValue = it.positionInRoot().y + lead }
        .graphicsLayer { alpha = ((top.floatValue - barBottom.floatValue) / range).coerceIn(0f, 1f) }
}

/** For a big cover: it slides on under the glass top bar ([barBottom]) and fades as it goes - half
 * of it under the bar is half as bright, gone when its bottom reaches the bar - so the bar is glass
 * over the cover from the start. Only drawing changes as the page scrolls. */
@Composable
internal fun Modifier.slideUnderBar(
    barBottom: MutableFloatState,
    // The cover's shadow and rounded shape, drawn by the same layer that fades it: a separate
    // shadow inside a fading layer gets cut to a square, a dark box at the rounded corners.
    elevation: androidx.compose.ui.unit.Dp = 0.dp,
    shape: androidx.compose.ui.graphics.Shape = androidx.compose.ui.graphics.RectangleShape
): Modifier {
    val top = remember { mutableFloatStateOf(Float.MAX_VALUE) }
    return onGloballyPositioned { top.floatValue = it.positionInRoot().y }
        .graphicsLayer {
            val hidden = (barBottom.floatValue - top.floatValue).coerceAtLeast(0f)
            alpha = if (size.height <= 0f) 1f else (1f - hidden / size.height).coerceIn(0f, 1f)
            shadowElevation = elevation.toPx()
            this.shape = shape
            clip = shape != androidx.compose.ui.graphics.RectangleShape
        }
}

/**
 * Song artwork on a page waits for the page's own big artwork: that loads first, the rows'
 * thumbnails after it. Null outside such a page: artwork loads at once.
 */
internal class ArtworkGate { var open by androidx.compose.runtime.mutableStateOf(false) }

internal val LocalArtworkGate = androidx.compose.runtime.staticCompositionLocalOf<ArtworkGate?> { null }

/** Behind a top-bar button over a photo: a dark wash under a light one, so the disc shows on a
 * black photo (lighter than it) and on a white one (darker than it) alike. [collapse] 1 is the
 * filled-in bar, where the disc is the theme's [ink] at 8%. */
internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawBarDisc(collapse: Float, ink: Color) {
    val over = 1f - collapse.coerceIn(0f, 1f)
    if (over > 0f) {
        drawRect(Color.Black.copy(alpha = 0.24f * over))
        drawRect(Color.White.copy(alpha = 0.14f * over))
    }
    if (over < 1f) drawRect(ink.copy(alpha = 0.08f * (1f - over)))
}

/** This colour at another lightness, its hue and saturation kept: the lighter top and deeper
 * bottom of a playlist page's fade. */
internal fun Color.atLightness(lightness: (Float) -> Float): Color {
    val hsl = FloatArray(3)
    ColorUtils.colorToHSL(android.graphics.Color.argb((alpha * 255).toInt(), (red * 255).toInt(), (green * 255).toInt(), (blue * 255).toInt()), hsl)
    hsl[2] = lightness(hsl[2]).coerceIn(0f, 1f)
    return Color(ColorUtils.HSLToColor(hsl))
}
