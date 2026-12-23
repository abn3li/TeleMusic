package com.abn3li.telemusic.ui.nowplaying

import com.abn3li.telemusic.ui.theme.SoftIconButton as IconButton

import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlin.math.abs
import androidx.compose.ui.layout.layout
import androidx.compose.ui.zIndex
import com.abn3li.telemusic.ui.theme.SystemBarsState
import androidx.compose.runtime.SideEffect
import com.abn3li.telemusic.ui.theme.DarkPlayerTheme
import com.abn3li.telemusic.data.local.listArtwork
import com.abn3li.telemusic.data.browse.fullSizeArtwork
import com.abn3li.telemusic.ui.library.AppAlert
import com.abn3li.telemusic.ui.library.AlertAction
import com.abn3li.telemusic.ui.library.AlertTextField
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.drawBehind
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import com.abn3li.telemusic.ui.library.LibraryMenuDivider
import com.abn3li.telemusic.ui.library.LibraryMenuItem
import com.abn3li.telemusic.ui.library.LibraryFloatingMenu
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.settings.PlayerEffects
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt
import com.abn3li.telemusic.ui.theme.SmallIcons
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.library.StarMark

/** The artwork's move between the big cover and the small header on the Lyrics/Queue pages. */
private val ARTWORK_MORPH_SPEC = spring<Float>(dampingRatio = 0.86f, stiffness = 360f)
private val EaseOutQuart = CubicBezierEasing(0.25f, 1f, 0.5f, 1f)
private const val CONTROLS_AUTO_HIDE_MS = 2500L

private fun lerpFloat(start: Float, stop: Float, fraction: Float) = start + (stop - start) * fraction

/** With an animated cover playing, the moving still cover fades in over it from here to fully
 * open, instead of replacing it in one frame (the clip and the still picture differ). */
private const val CLIP_HANDOFF = 0.85f

/** The flying cover's way from the mini player to the top of the open player: held back at first,
 * then ahead of the panel, so it fills the panel instead of trailing in it. */
private fun coverFlight(e: Float): Float = (1f - (1f - e) * (1f - e)) * easeInOut(e / 0.3f)

/** The way to the small cover of the Lyrics and Queue pages: it leaves the panel only near the
 * mini player. */
private fun thumbnailFlight(e: Float): Float = easeInOut(e / 0.35f)

/** Comes and goes with the player's movement, by [fade]. */
@Composable
private fun Modifier.movementFade(fade: PlayerTransition.() -> Float): Modifier {
    val transition = LocalPlayerTransition.current ?: return this
    return graphicsLayer {
        alpha = transition.fade()
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }
}

/** The player's panel inside its full-size layer: [left]..[right], from [top] down to [height],
 * with [corner] rounding - all in the layer's own pixels. */
private class PlayerCardShape(
    private val left: Float,
    private val right: Float,
    private val height: Float,
    private val corner: Float,
    private val top: Float = 0f
) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(left, top, right, height, CornerRadius(corner)))
}

/**
 * A title that scrolls once when it's too long, dissolving at both ends instead of being cut. The
 * text starts [fade] inside the scrolling strip, which reaches that far out to the left, so a
 * resting title sits where it always did and is whole; only text that has scrolled past its
 * starting edge, or runs off the far one, fades. Waits before moving so the start can be read.
 */
@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.softEdgedMarquee(fade: Dp = 16.dp): Modifier = this
    .layout { measurable, constraints ->
        val reach = fade.roundToPx()
        val widest = if (constraints.hasBoundedWidth) constraints.maxWidth + reach else constraints.maxWidth
        val placeable = measurable.measure(constraints.copy(maxWidth = widest))
        layout((placeable.width - reach).coerceAtLeast(0), placeable.height) { placeable.placeRelative(-reach, 0) }
    }
    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
    .drawWithCache {
        val edge = (fade.toPx() / size.width).coerceIn(0f, 0.5f)
        val mask = Brush.horizontalGradient(
            0f to Color.Transparent, edge to Color.Black, 1f - edge to Color.Black, 1f to Color.Transparent
        )
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }
    .basicMarquee(iterations = 1, initialDelayMillis = 1800)
    .padding(horizontal = fade)

// How much of the cover shows down its height: solid, then an S-curve to nothing. Straight lines
// between a few stops left a visible edge where the fade stopped, so it eases out to flat instead.
private const val COVER_FADE_START = 0.75f
private val CoverFadeCurve: List<Pair<Float, Float>> = listOf(0f to 1f) + List(13) { i ->
    val t = i / 12f
    (COVER_FADE_START + (1f - COVER_FADE_START) * t) to 1f - t * t * t * (t * (t * 6f - 15f) + 10f)
}

/**
 * Persistent player overlay, mounted once at the navigation root. The mini player and the full
 * player are both always composed; opening/closing is a graphicsLayer transform driven by one
 * Animatable, so expanding never pays a first-composition cost mid-animation.
 */
@Composable
fun PlayerSheetOverlay(
    viewModel: NowPlayingViewModel,
    // The movement, shared with the page behind and the dock (see PlayerTransition).
    transition: PlayerTransition,
    onOpenArtist: (String) -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    // The mini player (the dock): state, open, its modifier.
    miniPlayerContent: @Composable (NowPlayingUiState, () -> Unit, Modifier) -> Unit,
    modifier: Modifier = Modifier
) = BoxWithConstraints(modifier.fillMaxSize()) {
    val stableState by viewModel.stableUiState.collectAsState()
    val coroutineScope = rememberCoroutineScope()

    val expansionFraction = transition.expansion
    var isExpanded by remember { mutableStateOf(false) }

    val parentHeightPx = constraints.maxHeight.toFloat()
    transition.window = Size(constraints.maxWidth.toFloat(), parentHeightPx)

    // [velocity] (of the expansion, per second) when a finger let go: the movement carries on at
    // that speed. Turned around mid-movement (a tap or Back while it runs), it carries the speed
    // it had into the new direction instead of stopping dead first.
    fun expand(velocity: Float = expansionFraction.velocity) {
        isExpanded = true
        coroutineScope.launch { expansionFraction.animateTo(1f, playerSpring(transition.travel()), velocity) }
    }
    fun collapse(velocity: Float = expansionFraction.velocity) {
        isExpanded = false
        coroutineScope.launch { expansionFraction.animateTo(0f, playerSpring(transition.travel()), velocity) }
    }

    key(isExpanded) {
        BackHandler(enabled = isExpanded) { collapse() }
    }

    // A finger moves the panel one to one, up out of the mini player or down from open. Let go, a
    // flick decides by its direction and anything slower by which half it was left in.
    val density = LocalDensity.current
    val flick = with(density) { 400.dp.toPx() }
    val pull = remember { PlayerPull() }
    SideEffect {
        transition.dragBy = { dy, atMs ->
            pull.add(dy, atMs)
            coroutineScope.launch {
                expansionFraction.snapTo((expansionFraction.value - dy / transition.travel()).coerceIn(0f, 1f))
            }
        }
        transition.dragEnd = {
            val speed = pull.finish()
            val open = if (abs(speed) >= flick) speed < 0f else expansionFraction.value > 0.5f
            val velocity = -speed / transition.travel()
            if (open) expand(velocity) else collapse(velocity)
        }
    }

    val sheetCorner = with(density) { 22.dp.toPx() }
    val miniArtLeft = with(density) { 12.dp.toPx() }
    val miniArtSide = with(density) { 40.dp.toPx() }
    val miniArtCorner = with(density) { 8.dp.toPx() }
    // The cover flies to the big cover, or to the small one beside the title on Lyrics and Queue.
    // The record page has neither: there the mini player's cover fades with its row.
    var coverTarget by remember { mutableStateOf<CoverTarget?>(CoverTarget.BIG) }
    val artwork = stableState.song?.displayArtwork?.takeIf { it.isNotEmpty() }
    val fullArtwork = remember(artwork) { artwork?.let { fullSizeArtwork(it) } }
    // Its picture is there (the full one, or the mini player's own standing in while it loads).
    var flyingReady by remember(fullArtwork) { mutableStateOf(false) }
    SideEffect { transition.coverReady = flyingReady && fullArtwork != null && coverTarget != null }
    // An animated cover playing on the open player: it stays in view near the open end while the
    // still cover fades in over it.
    var clipOnCover by remember { mutableStateOf(false) }
    val ownCoverHidden = { transition.coverFlying() && !(clipOnCover && expansionFraction.value > CLIP_HANDOFF) }
    // The player is dark in both themes: the system bars follow it while it's open.
    SideEffect { SystemBarsState.playerOpen = isExpanded }
    LaunchedEffect(isExpanded) { com.abn3li.telemusic.crash.CrashTrail.set("Player", if (isExpanded) "open" else "closed") }

    // The mini player's row rides on the panel until it has faded. Flips twice a movement, not
    // every frame.
    val dockOver by remember { derivedStateOf { expansionFraction.value < PlayerTransition.ROW_GONE } }

    DarkPlayerTheme {
    CompositionLocalProvider(LocalPlayerTransition provides transition) {
    NowPlayingContent(
        state = stableState,
        viewModel = viewModel,
        expansionFraction = expansionFraction,
        isExpanded = isExpanded,
        onCollapse = { collapse() },
        onOpenArtist = { artist -> collapse(); onOpenArtist(artist) },
        onOpenAlbum = { album -> collapse(); onOpenAlbum(album) },
        coverFlying = ownCoverHidden,
        onCoverTarget = { coverTarget = it },
        onClipOnCover = { clipOnCover = it },
        onCoverHeight = { transition.coverHeightPx = it },
        modifier = Modifier
            .zIndex(if (dockOver) 0f else 1f)
            .fillMaxSize()
            .offset {
                // Parked off-screen while collapsed so it never intercepts touches meant for the
                // screen underneath.
                if (expansionFraction.value <= 0f) IntOffset(0, parentHeightPx.roundToInt() + 100) else IntOffset.Zero
            }
            .graphicsLayer {
                // The whole player is one layer, laid out full size, so every frame shows a
                // finished player. It is seen through the panel, and rides with its top edge.
                // Closed, it is not drawn at all: its background is larger than the screen, and
                // reached up over the page from where the player is parked.
                if (expansionFraction.value <= 0f) { alpha = 0f; return@graphicsLayer }
                if (!transition.moving()) return@graphicsLayer
                val panel = transition.panel()
                // Within the mini player's glass while that covers it, so no dark line shows
                // around light glass.
                val inset = transition.glass(false)
                translationY = panel.top
                shape = PlayerCardShape(
                    left = panel.left + inset,
                    right = panel.right - inset,
                    height = panel.height - inset,
                    corner = transition.corner(sheetCorner),
                    top = inset
                )
                clip = true
            }
    )
    }

    // The cover on its way between the mini player and the open player: both hide their own while
    // it flies. Same picture, same fade, so taking over from it doesn't show.
    if (artwork != null && fullArtwork != null) {
        val context = LocalContext.current
        val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
        val shadeHeight = statusBar + 54.dp
        val request = remember(fullArtwork, context) {
            ImageRequest.Builder(context)
                .data(fullArtwork)
                .memoryCacheKey(fullArtwork)
                .diskCacheKey(fullArtwork)
                .placeholderMemoryCacheKey(artwork)
                // In flight it only ever sharpens; a fade would show through the moving card.
                .crossfade(false)
                .build()
        }
        val coverHeight = with(density) {
            transition.coverHeightPx.takeIf { it > 0f }?.toDp() ?: (maxWidth * 1.22f)
        }
        // Lyrics and Queue: the small cover's place in the player (below the grabber).
        val thumbnail = with(density) {
            Rect(Offset(ThumbnailLeft.toPx(), (statusBar + GrabberHeight + ThumbnailTop).toPx()),
                Size(ThumbnailSide.toPx(), ThumbnailSide.toPx()))
        }
        val thumbnailCorner = with(density) { ThumbnailCorner.toPx() }
        // Where the cover is within the panel, this frame.
        fun flight(coverHeightPx: Float): Rect {
            val e = expansionFraction.value
            val big = coverTarget != CoverTarget.SMALL
            val target = if (big) Rect(0f, 0f, transition.window.width, coverHeightPx) else thumbnail
            val a = if (big) coverFlight(e) else thumbnailFlight(e)
            // It rises a little ahead of its growing, so it climbs to the panel's top instead of
            // hanging low in it.
            val rise = if (big) a + (1f - a) * a * 0.25f else a
            val mini = transition.miniBounds
            val left = lerpFloat(mini.left + miniArtLeft, target.left, a)
            val top = lerpFloat(mini.top + (mini.height - miniArtSide) / 2f - transition.panel(e).top, target.top, rise)
                .coerceAtLeast(0f)
            return Rect(Offset(left, top),
                Size(lerpFloat(miniArtSide, target.width, a), lerpFloat(miniArtSide, target.height, a)))
        }
        // How much of a big cover it has become: its fade into the background, its square corners.
        fun grownIn(): Float = if (coverTarget == CoverTarget.SMALL) 0f else easeInOut((expansionFraction.value - 0.05f) / 0.55f)
        Box(
            Modifier
                .zIndex(2f)
                .fillMaxSize()
                .graphicsLayer {
                    // Kept inside the panel, whose corners it fills.
                    if (!transition.coverFlying()) { alpha = 0f; return@graphicsLayer }
                    val panel = transition.panel()
                    translationY = panel.top
                    shape = PlayerCardShape(panel.left, panel.right, panel.height, transition.corner(sheetCorner))
                    clip = true
                }
        ) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(coverHeight)
                .graphicsLayer {
                    if (!transition.coverFlying()) return@graphicsLayer
                    val e = expansionFraction.value
                    val at = flight(size.height)
                    val scale = at.width / size.width
                    alpha = if (clipOnCover) ((1f - e) / (1f - CLIP_HANDOFF)).coerceIn(0f, 1f) else 1f
                    transformOrigin = TransformOrigin(0f, 0f)
                    scaleX = scale
                    scaleY = scale
                    translationX = at.left
                    translationY = at.top
                    val corner = if (coverTarget == CoverTarget.SMALL) thumbnailCorner else miniArtCorner * (1f - grownIn())
                    shape = PlayerCardShape(0f, size.width, at.height / scale, lerpFloat(miniArtCorner, corner, e) / scale)
                    clip = true
                    // Offscreen, so the fade below can cut the picture's own alpha.
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    // The cover's fade, grown in with the cover: none on the thumbnail.
                    val shown = grownIn()
                    if (shown <= 0f) return@drawWithContent
                    val at = flight(size.height)
                    drawRect(
                        Brush.verticalGradient(
                            colorStops = Array(CoverFadeCurve.size) { i ->
                                val (position, shade) = CoverFadeCurve[i]
                                position to Color.Black.copy(alpha = lerpFloat(1f, shade, shown))
                            },
                            startY = 0f, endY = at.height / (at.width / size.width)
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
                .background(Color(0xFF2A2A2E))
        ) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                alignment = Alignment.TopCenter,
                onLoading = { if (it.painter != null) flyingReady = true },
                onSuccess = { flyingReady = true },
                onError = { flyingReady = false },
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        // Zoomed only as far as the shown part needs: on the first frame it is the
                        // thumbnail's own picture, uncropped, and the crop comes in as it grows.
                        if (!transition.coverFlying()) return@graphicsLayer
                        val at = flight(size.height)
                        val shown = at.height / (at.width / size.width)
                        // A box wider than tall (a frame mid-grow, or the phone turned) would put
                        // the lower bound above 1; capped so the range is never empty.
                        val zoom = (shown / size.height).coerceIn((size.width / size.height).coerceAtMost(1f), 1f)
                        transformOrigin = TransformOrigin(0.5f, 0f)
                        scaleX = zoom
                        scaleY = zoom
                    }
            )
            // The same shade under the status bar as the player's own cover, grown in with it,
            // so nothing darkens in one frame when that one takes over.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(shadeHeight)
                    .graphicsLayer { alpha = grownIn() }
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent)))
            )
        }
        }
    }
    }

    miniPlayerContent(stableState, { expand() }, Modifier.align(Alignment.BottomCenter))
}

/** Which of the open player's covers the mini player's flies into. */
private enum class CoverTarget { BIG, SMALL }

private val GrabberHeight = 30.dp
// The small cover beside the title on Lyrics and Queue, below the grabber.
private val ThumbnailSide = 62.dp
private val ThumbnailLeft = 26.dp
private val ThumbnailTop = 10.dp
private val ThumbnailCorner = 7.dp

/** One pull of the player by a finger. */
private class PlayerPull {
    private val tracker = VelocityTracker()
    private var startedAt = -1L
    private var lastAt = 0L
    private var moved = 0f

    fun add(dy: Float, atMs: Long) {
        if (startedAt < 0L) { startedAt = atMs; tracker.resetTracking() }
        lastAt = atMs
        moved += dy
        // The distance pulled, not the finger's place: what it holds moves with it.
        tracker.addPosition(atMs, Offset(0f, moved))
    }

    /** Lets go: its speed in pixels a second (down positive) as the finger lifted, or over the
     * whole pull if that was faster - a short quick flick can lift with no speed at its end. */
    fun finish(): Float {
        val seconds = (lastAt - startedAt) / 1000f
        val average = if (startedAt >= 0L && seconds > 0f) moved / seconds else 0f
        val lifting = if (startedAt >= 0L) tracker.calculateVelocity().y else 0f
        startedAt = -1L
        moved = 0f
        return if (abs(average) > abs(lifting)) average else lifting
    }
}

@Composable
private fun NowPlayingContent(
    state: NowPlayingUiState,
    viewModel: NowPlayingViewModel,
    expansionFraction: Animatable<Float, *>,
    isExpanded: Boolean,
    onCollapse: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    // The cover is flying on its own, and hidden here.
    coverFlying: () -> Boolean,
    onCoverTarget: (CoverTarget?) -> Unit,
    onClipOnCover: (Boolean) -> Unit,
    onCoverHeight: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val transition = checkNotNull(LocalPlayerTransition.current)
    val effects by (context.applicationContext as TgMusicApp).settingsStore.playerEffects.collectAsState()

    val playerVisible by remember { derivedStateOf { expansionFraction.value > 0f } }
    var page by rememberSaveable { mutableStateOf(PlayerPage.ARTWORK) }
    val vinyl = effects.vinylPlayer && page == PlayerPage.ARTWORK
    SideEffect { onCoverTarget(if (page != PlayerPage.ARTWORK) CoverTarget.SMALL else if (vinyl) null else CoverTarget.BIG) }
    var showControls by remember { mutableStateOf(true) }
    var lastInteractionMs by remember { mutableLongStateOf(0L) }
    var showManualLyricsDialog by remember { mutableStateOf(false) }
    var showLyricsSourceDialog by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var overflowSong by remember { mutableStateOf<SongEntity?>(null) }

    val visualsActive = playerVisible
    // The moving background rests while a clip plays: two moving layers would cost twice.
    var clipShowing by remember { mutableStateOf(false) }
    SideEffect { onClipOnCover(clipShowing && page == PlayerPage.ARTWORK) }
    // The record shows no clip; one that was playing on the cover is gone with it.
    LaunchedEffect(vinyl) { if (vinyl) clipShowing = false }

    LaunchedEffect(state.song?.telegramMessageId) { showQuality = false }

    val onInteraction: () -> Unit = {
        lastInteractionMs = SystemClock.uptimeMillis()
        showControls = true
    }

    key(page, isExpanded) {
        BackHandler(enabled = isExpanded && page != PlayerPage.ARTWORK) { page = PlayerPage.ARTWORK }
    }

    // Back to the cover once the sheet has fully closed (not mid-slide, which would morph the
    // artwork while it's still visible).
    LaunchedEffect(isExpanded) {
        if (isExpanded) return@LaunchedEffect
        snapshotFlow { expansionFraction.value }.first { it <= 0f }
        page = PlayerPage.ARTWORK
        showControls = true
        showQuality = false
    }

    // On the Lyrics page the controls step aside after a few seconds without a touch, as long as
    // music is playing - a tap anywhere on the lyrics brings them back.
    LaunchedEffect(page, lastInteractionMs, state.isPlaying, isExpanded) {
        if (page == PlayerPage.LYRICS && state.isPlaying && isExpanded) {
            delay(CONTROLS_AUTO_HIDE_MS)
            showControls = false
        } else {
            showControls = true
        }
    }

    // The open player (any page - the cover page shows the line being sung) looks once for a song
    // that has no lyrics yet: the saved ones on the phone first, then the internet. Never with
    // the player closed or the app in the background, so songs passing by unseen cost nothing.
    LaunchedEffect(state.song?.telegramMessageId, isExpanded) {
        val song = state.song ?: return@LaunchedEffect
        if (isExpanded && song.lyricsPlain.isNullOrBlank() && song.lyricsSynced.isNullOrBlank()) {
            viewModel.fetchLyricsOnDemand()
        }
    }

    // Vertical drag-to-dismiss, attached only to the grabber, the header and the cover - never the
    // lyrics/queue lists (those scroll) or the controls (a drag there fighting a button tap is what
    // caused accidental pauses before).
    val dismissDrag = Modifier.pointerInput(transition) {
        detectVerticalDragGestures(
            onDragEnd = { transition.dragEnd() },
            onDragCancel = { transition.dragEnd() },
            onVerticalDrag = { change, dy ->
                change.consume()
                transition.dragBy(dy, change.uptimeMillis)
            }
        )
    }
    // The grabber comes in only once the player is all the way open, and goes at the first move.
    val moving by remember { derivedStateOf { expansionFraction.value < 1f } }
    val grabber = animateFloatAsState(if (moving) 0f else 1f,
        if (moving) tween(90) else tween(280, delayMillis = 40), label = "grabber")

    Box(modifier) {
        Box(
            Modifier
                .fillMaxSize()
                // Absorbs taps on empty space so they never fall through to the screen behind.
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
        ) {
            FloatingArtworkBackground(
                artwork = state.song?.displayArtwork,
                animate = isExpanded && visualsActive && state.isPlaying && effects.animatedBackground && !clipShowing,
                dim = if (page == PlayerPage.LYRICS) 0.2f else 0.36f,
                plain = { transition.plain() }
            )

            Column(
                Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
            ) {
                Box(
                    Modifier
                        .zIndex(1f)
                        .fillMaxWidth()
                        .height(GrabberHeight)
                        .then(dismissDrag)
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onCollapse),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .graphicsLayer { alpha = grabber.value }
                            .size(width = 36.dp, height = 5.dp)
                            .clip(RoundedCornerShape(2.5.dp))
                            .background(Color.White.copy(alpha = 0.6f))
                    )
                }

                if (vinyl) {
                    VinylPlayerPage(
                        state = state,
                        viewModel = viewModel,
                        active = isExpanded && visualsActive,
                        overflowOpen = overflowSong != null,
                        coveredBySheet = overflowSong != null || showQuality ||
                            showLyricsSourceDialog || showManualLyricsDialog,
                        dismissDrag = dismissDrag,
                        onInteraction = onInteraction,
                        onOpenOverflow = { overflowSong = state.song },
                        onLyrics = { onInteraction(); page = PlayerPage.LYRICS },
                        onQueue = { onInteraction(); page = PlayerPage.QUEUE },
                        onOpenArtist = onOpenArtist,
                        onOpenAlbum = onOpenAlbum,
                        qualityStatus = {
                            state.song?.let { song ->
                                QualityUpgradeButton(song, active = isExpanded && visualsActive,
                                    onClick = { onInteraction(); showQuality = true })
                            }
                        },
                        modifier = Modifier.weight(1f).fillMaxWidth().movementFade { content() }
                    )
                } else {
                PlayerPageArea(
                    state = state,
                    viewModel = viewModel,
                    page = page,
                    effects = effects,
                    isExpanded = isExpanded,
                    visualsActive = visualsActive,
                    dismissDrag = dismissDrag,
                    overflowOpen = overflowSong != null,
                    coveredBySheet = overflowSong != null || showQuality ||
                        showLyricsSourceDialog || showManualLyricsDialog,
                    onPageChange = { page = it },
                    onInteraction = onInteraction,
                    onOpenOverflow = { overflowSong = state.song },
                    onOpenManualSearch = { showManualLyricsDialog = true },
                    onOpenLyricsSource = { showLyricsSourceDialog = true },
                    onCollapse = onCollapse,
                    onOpenArtist = onOpenArtist,
                    onOpenAlbum = onOpenAlbum,
                    onClipShowing = { clipShowing = it },
                    coverHidden = coverFlying,
                    onCoverHeight = onCoverHeight,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                )

                AnimatedVisibility(
                    visible = showControls,
                    modifier = Modifier.movementFade { content() },
                    enter = fadeIn(tween(260)) + expandVertically(tween(320, easing = EaseOutQuart), expandFrom = Alignment.Top),
                    exit = fadeOut(tween(200)) + shrinkVertically(tween(320, easing = EaseOutQuart), shrinkTowards = Alignment.Top)
                ) {
                    // The controls take their new height at once, so the page above them is laid
                    // out a single time; the seek bar then glides from where it was to where it
                    // now belongs as a layer move.
                    val seekBarSlide = remember { Animatable(0f) }
                    val controlsHeight = remember { intArrayOf(0) }
                    val slideScope = rememberCoroutineScope()
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .onSizeChanged { size ->
                                val before = controlsHeight[0]
                                controlsHeight[0] = size.height
                                if (before != 0 && before != size.height) {
                                    // Undispatched: the bar is already offset when this frame draws.
                                    slideScope.launch(start = CoroutineStart.UNDISPATCHED) {
                                        seekBarSlide.snapTo(seekBarSlide.value + (size.height - before))
                                        seekBarSlide.animateTo(0f, tween(320, easing = EaseOutQuart))
                                    }
                                }
                            }
                            .padding(horizontal = 26.dp)
                            .padding(top = 6.dp)
                    ) {
                        // Queue and Lyrics swap the full controls for one compact row, so their
                        // lists get the room the volume, times and second row take on the cover.
                        val compact = page != PlayerPage.ARTWORK
                        val onLyrics = {
                            onInteraction()
                            page = if (page == PlayerPage.LYRICS) PlayerPage.ARTWORK else PlayerPage.LYRICS
                        }
                        val onQueue = {
                            onInteraction()
                            page = if (page == PlayerPage.QUEUE) PlayerPage.ARTWORK else PlayerPage.QUEUE
                        }
                        val onPrevious = { onInteraction(); viewModel.previousSong() }
                        val onPlayPause = { onInteraction(); viewModel.togglePlayPause() }
                        val onNext = { onInteraction(); viewModel.nextSong() }
                        PlayerScrubber(viewModel = viewModel, active = visualsActive, onInteraction = onInteraction,
                            qualityStatus = {
                                state.song?.let { song ->
                                    QualityUpgradeButton(song, active = isExpanded && visualsActive,
                                        onClick = { onInteraction(); showQuality = true })
                                }
                            },
                            modifier = Modifier.graphicsLayer { translationY = seekBarSlide.value },
                            compact = compact)
                        AnimatedContent(
                            targetState = compact,
                            transitionSpec = {
                                // The outgoing buttons fade where they stand and are gone before
                                // the incoming ones show, so the two sets never sit on each other.
                                (fadeIn(tween(200, delayMillis = 110)) togetherWith fadeOut(tween(120)))
                                    .using(SizeTransform(clip = false) { _, _ -> snap() })
                            },
                            // Both sets hang from the bottom edge, which is the one that stays put.
                            contentAlignment = Alignment.BottomCenter,
                            label = "playerControls"
                        ) { isCompact ->
                            if (isCompact) {
                                CompactControlsRow(
                                    state = state,
                                    visualsActive = visualsActive,
                                    page = page,
                                    onLyrics = onLyrics,
                                    onPrevious = onPrevious,
                                    onPlayPause = onPlayPause,
                                    onNext = onNext,
                                    onQueue = onQueue,
                                    modifier = Modifier.padding(top = 4.dp, bottom = 14.dp)
                                )
                            } else {
                                Column(Modifier.padding(bottom = 36.dp)) {
                                    TransportRow(
                                        state = state,
                                        visualsActive = visualsActive,
                                        onPrevious = onPrevious,
                                        onPlayPause = onPlayPause,
                                        onNext = onNext,
                                        modifier = Modifier.padding(vertical = 6.dp)
                                    )
                                    VolumeRow(onInteraction = onInteraction)
                                    Spacer(Modifier.height(8.dp))
                                    PlayerBottomRow(
                                        page = page,
                                        onLyrics = onLyrics,
                                        onQueue = onQueue,
                                        // 26 dp of content margin + 8 dp here puts the three actions on the same
                                        // columns as Previous / Play / Next above them.
                                        modifier = Modifier.padding(horizontal = 8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                }
            }
        }

        // The mini player's glass edge, lingering on the panel as it grows. A layer of its own, so
        // only this line is drawn again each frame.
        Box(Modifier.fillMaxSize().graphicsLayer { }.drawBehind {
            if (!transition.moving() || transition.edge() <= 0f) return@drawBehind
            val panel = transition.panel()
            val line = 0.5.dp.toPx()
            drawRoundRect(
                Color.White.copy(alpha = 0.16f * transition.edge()),
                topLeft = Offset(panel.left + line / 2f, line / 2f),
                size = Size(panel.width - line, panel.height - line),
                cornerRadius = CornerRadius(transition.corner(22.dp.toPx())),
                style = Stroke(line)
            )
        })

        // The ••• menu's dim, drawn here over the whole player - up through the status bar.
        val menuDim by animateFloatAsState(if (overflowSong != null) 0.32f else 0f, tween(250), label = "menuDim")
        if (menuDim > 0f) Box(Modifier.fillMaxSize().drawBehind { drawRect(Color.Black, alpha = menuDim) })

        state.song?.takeIf { showQuality && isExpanded }?.let { song ->
            QualityUpgradeSheet(song, onDismiss = { showQuality = false; onInteraction() })
        }

        overflowSong?.let { song ->
            NowPlayingOverflowSheet(
                song = song,
                viewModel = viewModel,
                isDownloading = state.isDownloading,
                onDismiss = { overflowSong = null },
                onDownload = { (context.applicationContext as TgMusicApp).downloadGate.run { viewModel.downloadCurrentSong() } },
                onOpenArtist = onOpenArtist,
                onOpenAlbum = onOpenAlbum
            )
        }

        // Manual Custom Lyrics Search Dialog
        if (showManualLyricsDialog && state.song != null) {
            var customTitle by remember { mutableStateOf(state.song.title) }
            var customArtist by remember { mutableStateOf(state.song.artist) }

            AppAlert(
                title = "Search Lyrics",
                message = "Type the exact song title and artist to search every lyrics source.",
                onDismiss = { showManualLyricsDialog = false },
                actions = listOf(
                    AlertAction("Cancel") { showManualLyricsDialog = false },
                    AlertAction("Search", bold = true, enabled = customTitle.isNotBlank()) {
                        showManualLyricsDialog = false
                        viewModel.fetchLyricsCustom(customTitle, customArtist)
                    }
                )
            ) {
                AlertTextField(customTitle, { customTitle = it }, "Song title")
                Spacer(Modifier.height(8.dp))
                AlertTextField(customArtist, { customArtist = it }, "Artist")
            }
        }

        if (showLyricsSourceDialog && state.song != null) {
            LyricsSourceSheet(viewModel = viewModel, song = state.song, onDismiss = { showLyricsSourceDialog = false })
        }
    }
}

/**
 * Everything between the grabber and the controls. The Artwork page shows the full-width cover;
 * Lyrics and Queue fade it out for a small thumbnail beside the title. Only layer alphas change
 * on the switch, so nothing is laid out or drawn again.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PlayerPageArea(
    state: NowPlayingUiState,
    viewModel: NowPlayingViewModel,
    page: PlayerPage,
    effects: PlayerEffects,
    isExpanded: Boolean,
    visualsActive: Boolean,
    dismissDrag: Modifier,
    overflowOpen: Boolean,
    // A sheet or dialog is over the player, hiding the lyric line under the cover.
    coveredBySheet: Boolean,
    onPageChange: (PlayerPage) -> Unit,
    onInteraction: () -> Unit,
    onOpenOverflow: () -> Unit,
    onOpenManualSearch: () -> Unit,
    onOpenLyricsSource: () -> Unit,
    // Closes the player before a suggestion's menu opens an artist or album page.
    onCollapse: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    onClipShowing: (Boolean) -> Unit,
    // The player is growing out of the mini player with its own flying copy of the cover.
    coverHidden: () -> Boolean,
    onCoverHeight: (Float) -> Unit,
    modifier: Modifier = Modifier
    // On the artwork page, a drag anywhere (not just on the cover/title) closes the player.
    // Lyrics and queue keep only the header, since their lists scroll.
) = BoxWithConstraints(modifier.then(if (page == PlayerPage.ARTWORK) dismissDrag else Modifier)) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val song = state.song

    val morph = animateFloatAsState(
        targetValue = if (page == PlayerPage.ARTWORK) 0f else 1f,
        animationSpec = ARTWORK_MORPH_SPEC,
        label = "artworkMorph"
    )
    val showCoverTitle by remember { derivedStateOf { morph.value < 0.99f } }
    val showHeaderTitle by remember { derivedStateOf { morph.value > 0.01f } }

    // The title and everything under it share one side margin.
    val horizontalPadding = 26.dp
    // The cover fills the screen's width from its very top (behind the status bar and the
    // grabber, [coverLift] above this area) and has faded out into the player's colours by the
    // title, which sits just above the controls. It runs right down to the
    // title so no empty band separates them: a square cover is shown up to 1.22 times taller than
    // wide, on a very tall screen the band comes back rather than trimming the sides further.
    val coverLift = WindowInsets.statusBars.asPaddingValues().calculateTopPadding() + GrabberHeight
    // Lyrics and Queue make this area taller. The cover and title keep the place they had on the
    // cover page while they fade, instead of following the new height down the screen.
    val coverPageHeight = remember { arrayOf(maxHeight) }
    if (page == PlayerPage.ARTWORK) coverPageHeight[0] = maxHeight
    val titleTop = (coverPageHeight[0] - 96.dp).coerceAtLeast(8.dp)
    val coverHeight = minOf(maxWidth * 1.22f, coverLift + titleTop).coerceAtLeast(160.dp)
    val coverHeightPx = with(LocalDensity.current) { coverHeight.toPx() }
    SideEffect { onCoverHeight(coverHeightPx) }
    val smallSide = ThumbnailSide
    val smallLeft = ThumbnailLeft
    val smallTop = ThumbnailTop

    val swipeThresholdPx = with(LocalDensity.current) { 72.dp.toPx() }
    var swipeOffset by remember { mutableFloatStateOf(0f) }
    val swipeSettle = animateFloatAsState(
        targetValue = swipeOffset,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "coverSwipe"
    )
    val latestState by rememberUpdatedState(state)

    // The big cover is fetched at 1200 px where the host allows it (YouTube Music, iTunes, Deezer,
    // YouTube video frames - see fullSizeArtwork); everywhere else keeps the saved link.
    val fullArtwork = remember(song?.displayArtwork) { fullSizeArtwork(song?.displayArtwork) }
    // The last cover shown stays up while the next one loads, then fades into it: a skip used to
    // show the grey note until the new picture arrived.
    val lastCover = remember { arrayOfNulls<String>(1) }
    val artworkRequest = remember(fullArtwork, context) {
        ImageRequest.Builder(context)
            .data(fullArtwork)
            .crossfade(300)
            .memoryCacheKey(fullArtwork)
            .diskCacheKey(fullArtwork)
            .apply { lastCover[0]?.takeIf { it != fullArtwork }?.let { placeholderMemoryCacheKey(it) } }
            .build()
    }

    // Lyrics / Queue body, below the small header. Going back to the cover makes this area
    // shorter at once; the body keeps the height it had while it fades, so its list neither
    // shifts nor loses its lower part on the way out.
    val listPageHeight = remember { arrayOf(maxHeight) }
    if (page != PlayerPage.ARTWORK) listPageHeight[0] = maxHeight
    val bodyHeight = if (page == PlayerPage.ARTWORK) maxOf(listPageHeight[0], maxHeight) else maxHeight
    Box(
        Modifier
            .fillMaxWidth()
            .wrapContentHeight(Alignment.Top, unbounded = true)
            .height(bodyHeight)
            .padding(top = smallTop + smallSide + 8.dp)
            .movementFade { content() }
            .graphicsLayer { alpha = morph.value }
    ) {
        Crossfade(targetState = page, animationSpec = tween(280), label = "playerPageBody") { shown ->
            when (shown) {
                PlayerPage.LYRICS -> LyricsPage(
                    state = state,
                    viewModel = viewModel,
                    effects = effects,
                    active = isExpanded && visualsActive,
                    onOpenManualSearch = onOpenManualSearch,
                    onOpenLyricsSource = onOpenLyricsSource,
                    onUserInteraction = onInteraction
                )
                PlayerPage.QUEUE -> QueuePage(state = state, viewModel = viewModel, onOpenPage = onCollapse)
                PlayerPage.ARTWORK -> Spacer(Modifier.fillMaxSize())
            }
        }
    }

    if (showCoverTitle) {
        Row(
            Modifier
                .fillMaxWidth()
                .zIndex(1f)
                .padding(top = titleTop)
                .padding(horizontal = horizontalPadding)
                .movementFade { title() }
                .graphicsLayer { alpha = (1f - morph.value * 2f).coerceIn(0f, 1f) }
                .then(dismissDrag),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 14.dp)) {
                Text(
                    text = song?.title ?: "Not Playing",
                    color = Color.White,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    // A long title scrolls once, then rests: the scroll redraws the whole screen
                    // every frame (~45% CPU while it runs), so it shouldn't repeat.
                    modifier = if (isExpanded && visualsActive) Modifier.softEdgedMarquee() else Modifier
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ArtistNameButton(song?.artist.orEmpty(), song?.album, 18.sp, onOpenArtist, onOpenAlbum, Modifier.weight(1f))
                }
                state.errorMessage?.let { error ->
                    Text(
                        text = error,
                        color = Color(0xFFFF8A80),
                        fontSize = 12.sp,
                        maxLines = 2,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
            }
            // Past the side margin by the space inside the button, so the ••• itself ends where the
            // seek bar does.
            Box(Modifier.offset(x = 9.dp)) {
                PlayerActionButtons(
                    isFavorite = song?.isFavorite == true,
                    songId = song?.telegramMessageId,
                    overflowOpen = overflowOpen,
                    onFavorite = { viewModel.toggleFavorite() },
                    onOverflow = onOpenOverflow,
                    plain = true
                )
            }
        }
    }

    // The line being sung, between the title and the seek bar (saved synced lyrics only - it
    // never searches on its own). Tapping it opens Lyrics.
    if (showCoverTitle && state.lyricLines.isNotEmpty()) {
        CurrentLyricLine(
            lines = state.lyricLines,
            viewModel = viewModel,
            // Rests while a sheet hides it: its word sweep would redraw every frame unseen.
            active = isExpanded && visualsActive && page == PlayerPage.ARTWORK && !coveredBySheet,
            isPlaying = state.isPlaying,
            onClick = { onInteraction(); onPageChange(PlayerPage.LYRICS) },
            modifier = Modifier
                .zIndex(1f)
                // Right on top of the seek bar, lined up with its left and right ends (26dp).
                .padding(top = titleTop + 70.dp)
                .padding(horizontal = 26.dp)
                .fillMaxWidth()
                .height(26.dp)
                .movementFade { content() }
                .graphicsLayer { alpha = (1f - morph.value * 2f).coerceIn(0f, 1f) }
        )
    }

    if (showHeaderTitle) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = smallTop, start = smallLeft + smallSide + 14.dp, end = 26.dp)
                .height(smallSide)
                .movementFade { title() }
                .graphicsLayer { alpha = ((morph.value - 0.5f) * 2f).coerceIn(0f, 1f) }
                .then(dismissDrag),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 12.dp)) {
                Text(
                    text = song?.title ?: "Not Playing",
                    color = Color.White,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                ArtistNameButton(song?.artist.orEmpty(), song?.album, 14.5.sp, onOpenArtist, onOpenAlbum)
            }
            PlayerActionButtons(
                isFavorite = song?.isFavorite == true,
                songId = song?.telegramMessageId,
                overflowOpen = overflowOpen,
                onFavorite = { viewModel.toggleFavorite() },
                onOverflow = onOpenOverflow
            )
        }
    }

    val onCover = page == PlayerPage.ARTWORK
    val animatedCover = rememberAnimatedCover(
        song = song,
        wanted = effects.animatedCovers && isExpanded && visualsActive && onCover,
        allowMobileData = effects.animatedCoversOnMobileData
    )
    val hasArtwork = !song?.displayArtwork.isNullOrEmpty()
    // The large size missing (an old video has no 1280 px frame) or offline and not saved: the
    // saved link, then the small list thumbnail - each beats a blank.
    var coverFailures by remember(fullArtwork) { mutableIntStateOf(0) }
    val coverModel: Any? = when (coverFailures) {
        0 -> artworkRequest
        1 -> song?.displayArtwork
        else -> song?.listArtwork
    }

    // The full-width cover, drawn first so the title sits on top of its fade. Lyrics and Queue
    // fade it out. Moving and fading it are layer changes only - the faded picture itself is
    // drawn again only when the artwork changes.
    val transition = LocalPlayerTransition.current
    if (showCoverTitle) {
        Box(
            Modifier
                .offset(y = -coverLift)
                .fillMaxWidth()
                .height(coverHeight)
                .graphicsLayer {
                    alpha = if (coverHidden()) 0f else (1f - morph.value * 1.6f).coerceIn(0f, 1f) * (transition?.content() ?: 1f)
                    translationX = swipeSettle.value
                    // Offscreen, so the fade below can cut the picture's own alpha.
                    compositingStrategy = CompositingStrategy.Offscreen
                }
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            colorStops = Array(CoverFadeCurve.size) { i ->
                                val (position, shade) = CoverFadeCurve[i]
                                position to Color.Black.copy(alpha = shade)
                            },
                            startY = 0f, endY = size.height
                        ),
                        blendMode = BlendMode.DstIn
                    )
                }
                .pointerInput(onCover) {
                    if (!onCover) return@pointerInput
                    var total = 0f
                    detectHorizontalDragGestures(
                        onDragStart = { total = 0f },
                        onDragCancel = { swipeOffset = 0f },
                        onDragEnd = {
                            when {
                                total <= -swipeThresholdPx && latestState.hasNext -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.nextSong()
                                }
                                total >= swipeThresholdPx && latestState.hasPrevious -> {
                                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    viewModel.previousSong()
                                }
                            }
                            swipeOffset = 0f
                        },
                        onHorizontalDrag = { change, delta ->
                            change.consume()
                            total += delta
                            swipeOffset = total * 0.35f
                        }
                    )
                }
                .then(if (onCover) dismissDrag else Modifier)
                .background(Color(0xFF2A2A2E)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                TileIcons.Note,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxSize(0.3f)
            )
            if (hasArtwork) {
                AsyncImage(
                    model = coverModel,
                    contentDescription = "Album artwork",
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = { if (coverModel === artworkRequest) lastCover[0] = fullArtwork },
                    onError = { coverFailures++ }
                )
            }
            AnimatedCoverLayer(
                cover = animatedCover,
                playing = state.isPlaying,
                onShowing = onClipShowing,
                modifier = Modifier.fillMaxSize()
            )
            // A soft shade under the status bar, so its clock and icons read on a bright cover.
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .height(coverLift + 24.dp)
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent)))
            )
        }
    }

    // Lyrics and Queue: the cover as a small thumbnail beside the title; tapping it goes back.
    if (showHeaderTitle) {
        Box(
            Modifier
                .offset(x = smallLeft, y = smallTop)
                .size(smallSide)
                .graphicsLayer {
                    val t = morph.value
                    alpha = if (coverHidden()) 0f else ((t - 0.3f) / 0.7f).coerceIn(0f, 1f) * (transition?.content() ?: 1f)
                    val scale = lerpFloat(0.85f, 1f, t)
                    scaleX = scale
                    scaleY = scale
                    shape = RoundedCornerShape(ThumbnailCorner)
                    clip = true
                    shadowElevation = 4.dp.toPx()
                }
                .pointerInput(Unit) { detectTapGestures { onPageChange(PlayerPage.ARTWORK) } }
                .background(Color(0xFF2A2A2E)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                TileIcons.Note,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.35f),
                modifier = Modifier.fillMaxSize(0.4f)
            )
            if (hasArtwork) {
                AsyncImage(
                    model = coverModel,
                    contentDescription = "Album artwork",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = { coverFailures++ }
                )
            }
        }
    }
}

/**
 * The artist's name under the title: a tap opens a small menu under it, to go to the artist's
 * page (the first one named, when there are several) or the album's.
 */
@Composable
internal fun ArtistNameButton(
    artist: String,
    album: String?,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var open by remember { mutableStateOf(false) }
    var heightPx by remember { mutableStateOf(0) }
    val density = LocalDensity.current
    val highlight by animateFloatAsState(if (open) 0.12f else 0f, tween(160), label = "artistHighlight")
    Box(modifier) {
        Text(
            text = artist,
            color = Color.White.copy(alpha = 0.55f),
            fontSize = fontSize,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                // The tap area and highlight reach 6dp past the name; the name itself stays put.
                .offset(x = (-6).dp)
                .clip(RoundedCornerShape(7.dp))
                .drawBehind { if (highlight > 0f) drawRect(Color.White, alpha = highlight) }
                .clickable(
                    enabled = artist.isNotBlank(),
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { open = true }
                .padding(horizontal = 6.dp)
                .onSizeChanged { heightPx = it.height }
        )
        LibraryFloatingMenu(
            expanded = open,
            onDismiss = { open = false },
            alignStart = true,
            offsetYPx = heightPx + with(density) { 6.dp.roundToPx() }
        ) {
            LibraryMenuItem("Go to Artist", SmallIcons.Person) {
                open = false
                onOpenArtist(artist.split(',', '&', ';').first().trim().ifEmpty { artist })
            }
            album?.takeIf { it.isNotBlank() }?.let { name ->
                LibraryMenuDivider()
                LibraryMenuItem("Go to Album", SmallIcons.Album) {
                    open = false
                    onOpenAlbum(name)
                }
            }
        }
    }
}

@Composable
private fun PlayerActionButtons(
    isFavorite: Boolean,
    songId: Long?,
    overflowOpen: Boolean,
    onFavorite: () -> Unit,
    onOverflow: () -> Unit,
    // On the cover's fade: bare icons, no circles behind them.
    plain: Boolean = false
) {
    val haptics = LocalHapticFeedback.current
    val sleepTimer = (LocalContext.current.applicationContext as TgMusicApp).sleepTimer
    val timerOn = sleepTimer.state.collectAsState().value != com.abn3li.telemusic.playback.SleepTimer.State.Off
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (plain) 14.dp else 12.dp)) {
        if (timerOn) CircleActionButton(
            icon = TileIcons.Moon,
            contentDescription = "Sleep timer on",
            inverted = false,
            plain = plain,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOverflow()
            }
        )
        CircleActionButton(
            icon = if (isFavorite) PlayerIcons.StarFilled else PlayerIcons.Star,
            contentDescription = if (isFavorite) "Remove from favorites" else "Add to favorites",
            inverted = false,
            plain = plain,
            star = isFavorite to songId,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onFavorite()
            }
        )
        CircleActionButton(
            icon = PlayerIcons.More,
            contentDescription = "More options",
            inverted = overflowOpen,
            plain = plain,
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onOverflow()
            }
        )
    }
}

@Composable
private fun CircleActionButton(
    icon: ImageVector,
    contentDescription: String,
    inverted: Boolean,
    plain: Boolean = false,
    // The favorite button: whether it's on, and for which song.
    star: Pair<Boolean, Long?>? = null,
    onClick: () -> Unit
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction)
    val background by animateColorAsState(
        when {
            inverted -> Color.White.copy(alpha = 0.92f)
            plain -> Color.Transparent
            else -> Color.White.copy(alpha = 0.14f)
        },
        tween(300),
        label = "circleActionBg"
    )
    val tint by animateColorAsState(if (inverted) Color.Black else Color.White, tween(300), label = "circleActionTint")
    Box(
        Modifier
            .size(if (plain) 36.dp else 32.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(background)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val glyph = if (plain && !inverted) 26.dp else 20.dp
        if (star != null) StarMark(star.first, star.second, contentDescription, tint, glyph)
        else Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(glyph))
    }
}

/** Spring press-down scale shared by the player's buttons. */
@Composable
internal fun rememberPressScale(interactionSource: InteractionSource): Float {
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.85f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessHigh),
        label = "sharedPressScale"
    )
    return scale
}


/** Size on disk for the Song Info popup - handles both a real filesystem path and a referenced
 * local import's own content:// URI. Zero (shown as "Streaming") if the path is missing/unreadable rather than
 * a real size. */
internal fun localFileSizeBytes(context: Context, path: String): Long = try {
    if (path.startsWith("content://")) {
        context.contentResolver.openAssetFileDescriptor(Uri.parse(path), "r")?.use { it.length } ?: 0L
    } else {
        File(path).takeIf { it.exists() }?.length() ?: 0L
    }
} catch (_: Exception) {
    0L
}

internal fun formatMs(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}
