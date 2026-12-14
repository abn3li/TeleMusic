package com.abn3li.telemusic.ui.nowplaying

import com.abn3li.telemusic.ui.theme.appFontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.animation.togetherWith
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.AnimatedContent
import com.abn3li.telemusic.ui.library.CalmSpinner
import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import com.abn3li.telemusic.data.local.displayArtwork
import androidx.compose.material.icons.rounded.IosShare
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.abn3li.telemusic.ui.theme.SoftButton as Button
import androidx.compose.material3.ButtonDefaults
import com.abn3li.telemusic.ui.theme.SoftTonalButton as FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.material3.LocalTextStyle
import com.abn3li.telemusic.data.settings.PlayerEffects
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private val LyricEasing = CubicBezierEasing(0.2f, 0f, 0f, 1f)
// Lines after the one being moved to start a little later, up to this many steps.
private const val STAGGER_STEPS = 3
private const val STAGGER_FRACTION = 0.06f
// The page starts moving to the next line this long before it's sung.
private const val LEAD_MIN_MS = 350L
private const val LEAD_MAX_MS = 500L
private const val RESUME_FOLLOW_DELAY_MS = 1600L
private const val INTRO_COUNTDOWN_MIN_MS = 3000L

/**
 * The Lyrics page body: synced lyrics with the follow animation, or the
 * plain/empty/loading states. [onUserInteraction] keeps the player controls visible.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
internal fun LyricsPage(
    state: NowPlayingUiState,
    viewModel: NowPlayingViewModel,
    effects: PlayerEffects,
    active: Boolean,
    onOpenManualSearch: () -> Unit,
    onOpenLyricsSource: () -> Unit,
    onUserInteraction: () -> Unit,
    modifier: Modifier = Modifier
) {
    val song = state.song
    val translation by viewModel.translation.collectAsState()
    val translationEnabled by viewModel.translationEnabled.collectAsState()
    val context = androidx.compose.ui.platform.LocalContext.current
    // On screen only while the app is in front too: with the app in the background or the screen
    // locked, the lyrics page left open translates nothing.
    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(active, lifecycleOwner) {
        val lifecycle = lifecycleOwner.lifecycle
        fun update() = viewModel.setLyricsVisible(active && lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED))
        val observer = androidx.lifecycle.LifecycleEventObserver { _, _ -> update() }
        lifecycle.addObserver(observer)
        update()
        onDispose {
            lifecycle.removeObserver(observer)
            viewModel.setLyricsVisible(false)
        }
    }
    LaunchedEffect(translation.failed) {
        if (translation.failed) android.widget.Toast.makeText(context, "Couldn't translate the lyrics", android.widget.Toast.LENGTH_SHORT).show()
    }
    val translations = translation.lines.takeIf { translation.on }.orEmpty()
    val hasLyrics = !state.isFetchingLyrics && (state.lyricLines.isNotEmpty() || !song?.lyricsPlain.isNullOrBlank())

    // Lines picked to share (a long-press starts picking), by their place in the lyrics shown.
    val shownLines = remember(state.lyricLines, song?.lyricsPlain) {
        state.lyricLines.map { it.text }.ifEmpty { song?.lyricsPlain?.lines().orEmpty() }
    }
    var selection by remember(song?.telegramMessageId, shownLines) { mutableStateOf<Set<Int>?>(null) }
    var shareCard by remember { mutableStateOf<LyricsShareCard?>(null) }
    val haptics = LocalHapticFeedback.current
    androidx.activity.compose.BackHandler(selection != null) { selection = null }
    fun startSelection(index: Int) {
        if (selection != null || shownLines.getOrNull(index).isNullOrBlank()) return
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        selection = setOf(index)
    }
    fun toggleSelection(index: Int) {
        val current = selection ?: return
        if (shownLines.getOrNull(index).isNullOrBlank()) return
        val next = when {
            index in current -> current - index
            current.size >= LYRICS_SHARE_MAX_LINES -> {
                android.widget.Toast.makeText(context, "Up to $LYRICS_SHARE_MAX_LINES lines", android.widget.Toast.LENGTH_SHORT).show()
                current
            }
            else -> current + index
        }
        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        selection = next.ifEmpty { null }
    }

    Box(modifier.fillMaxSize()) {
        when {
            state.isFetchingLyrics -> Column(
                Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                if (active) CalmSpinner(color = Color.White.copy(alpha = 0.8f), strokeWidth = 2.5.dp)
                else Spacer(Modifier.size(48.dp))
                Spacer(Modifier.height(14.dp))
                Text("Searching lyrics…", color = Color.White.copy(alpha = 0.6f), fontSize = 15.sp)
            }

            state.lyricLines.isNotEmpty() -> SyncedLyrics(
                lines = state.lyricLines,
                translations = translations,
                viewModel = viewModel,
                effects = effects,
                active = active,
                selection = selection,
                onLongPressLine = ::startSelection,
                onSelectLine = ::toggleSelection,
                onOpenLyricsSource = onOpenLyricsSource,
                onUserInteraction = onUserInteraction
            )

            !song?.lyricsPlain.isNullOrBlank() -> Column(
                Modifier
                    .fillMaxSize()
                    .lyricsLayer()
                    .verticalScroll(rememberScrollState())
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onUserInteraction)
                    .padding(horizontal = 28.dp, vertical = 36.dp)
            ) {
                shownLines.forEachIndexed { index, line ->
                    val selected = selection?.let { index in it }
                    Text(
                        line,
                        color = Color.White.copy(alpha = when (selected) { null -> 0.85f; true -> 1f; false -> 0.3f }),
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 34.sp,
                        style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                        modifier = Modifier.fillMaxWidth().combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onLongClick = { startSelection(index) },
                            onClick = { if (selection != null) toggleSelection(index) else onUserInteraction() }
                        )
                    )
                    translations[line.trim()]?.let { translated ->
                        Text(translated, color = Color.White.copy(alpha = 0.55f), fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            lineHeight = 21.sp, style = TranslationStyle.copy(fontFamily = appFontFamily), modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp))
                    }
                }
                LyricsSourceButton(onOpenLyricsSource, Modifier.padding(top = 28.dp))
                Spacer(Modifier.height(120.dp))
            }

            else -> Column(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(androidx.compose.material.icons.Icons.Outlined.ChatBubbleOutline, contentDescription = null,
                    tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(40.dp))
                Spacer(Modifier.height(14.dp))
                Text("No lyrics for this song", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Try again, or search with a different title and artist.",
                    color = Color.White.copy(alpha = 0.55f),
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(18.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(
                        onClick = { viewModel.retryLyrics() },
                        colors = ButtonDefaults.filledTonalButtonColors(
                            containerColor = Color.White.copy(alpha = 0.14f),
                            contentColor = Color.White
                        )
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Retry")
                    }
                    Button(
                        onClick = onOpenManualSearch,
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black)
                    ) {
                        Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Search")
                    }
                }
            }
        }
        selection?.let { picked ->
            ShareSelectionBar(
                count = picked.size,
                onCancel = { selection = null },
                onShare = {
                    val current = song ?: return@ShareSelectionBar
                    val lines = picked.sorted().map { shownLines[it].trim() }
                    shareCard = LyricsShareCard(
                        lines = lines,
                        translations = lines.map { translations[it] },
                        title = current.title,
                        artist = current.artist,
                        artwork = current.displayArtwork
                    )
                }
            )
        }
        shareCard?.let { LyricsShareDialog(it, onDismiss = { shareCard = null }) }
        // Rides down with the page when the controls step aside, and stays.
        if (hasLyrics && translationEnabled && selection == null) TranslateButton(
            on = translation.on,
            loading = translation.loading,
            onClick = viewModel::toggleTranslation,
            modifier = Modifier.align(Alignment.BottomEnd).padding(end = 18.dp, bottom = 14.dp)
        )
    }
}

/** While picking lines to share: Cancel and Share side by side at the bottom, clear of the lyrics. */
@Composable
private fun androidx.compose.foundation.layout.BoxScope.ShareSelectionBar(count: Int, onCancel: () -> Unit, onShare: () -> Unit) {
    Row(
        Modifier.align(Alignment.BottomCenter).padding(bottom = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.height(46.dp).clip(CircleShape).background(Color(0xCC1C1C1E))
                .clickable(onClick = onCancel).padding(horizontal = 20.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("Cancel", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Medium)
        }
        Row(
            Modifier.height(46.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.92f))
                .clickable(onClick = onShare).padding(horizontal = 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(Icons.Rounded.IosShare, contentDescription = null, tint = Color.Black, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(if (count == 1) "Share 1 Line" else "Share $count Lines", color = Color.Black, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Under a lyric line: its translation, in its own direction (Arabic right to left) whatever the
 * line's own. */
private val TranslationStyle = androidx.compose.ui.text.TextStyle(textDirection = androidx.compose.ui.text.style.TextDirection.Content)

/** The Translate button: a small disc, solid white while on - like the player's other active
 * buttons - and a spinner while translating. */
@Composable
private fun TranslateButton(on: Boolean, loading: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val haptics = LocalHapticFeedback.current
    val fill by androidx.compose.animation.animateColorAsState(
        if (on) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.12f), tween(200), label = "translateFill")
    val ink by androidx.compose.animation.animateColorAsState(
        if (on) Color.Black else Color.White.copy(alpha = 0.85f), tween(200), label = "translateInk")
    // 48dp to touch, the disc inside it smaller.
    Box(
        modifier
            .size(48.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
            .semantics { contentDescription = if (on) "Hide translation" else "Translate lyrics" },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(fill), contentAlignment = Alignment.Center) {
            if (loading) CalmSpinner(Modifier.size(15.dp), color = ink, strokeWidth = 2.dp)
            else Icon(Icons.Rounded.Translate, contentDescription = null, tint = ink, modifier = Modifier.size(18.dp))
        }
    }
}

/**
 * One move of the page to a new line: the list scrolls by [delta] over [durationMs]; lines after
 * [focus] (in the direction of the move) follow a little later, the further the later, so the
 * lines below ripple into place.
 */
private class FollowRun(val delta: Float, val focus: Int, val startNanos: Long, val durationMs: Float) {
    fun offsetAt(index: Int, nowNanos: Long): Float {
        val behind = if (delta >= 0f) index - focus else focus - index
        val lag = behind.coerceIn(0, STAGGER_STEPS) * STAGGER_FRACTION * durationMs
        if (lag <= 0f) return 0f
        val elapsed = (nowNanos - startNanos) / 1_000_000f
        return delta * (LineEasing.transform((elapsed / durationMs).coerceIn(0f, 1f)) -
            LineEasing.transform(((elapsed - lag) / durationMs).coerceIn(0f, 1f)))
    }

    fun isFinished(nowNanos: Long): Boolean =
        (nowNanos - startNanos) / 1_000_000f > durationMs * (1f + STAGGER_STEPS * STAGGER_FRACTION)
}

@Stable
private class LyricFollow {
    var run by mutableStateOf<FollowRun?>(null)
    var frameNanos by mutableLongStateOf(0L)

    fun offsetFor(index: Int): Float = run?.offsetAt(index, frameNanos) ?: 0f
}

/** How long before the line after [index] the page starts moving to it: the quiet gap before it,
 * kept between [LEAD_MIN_MS] and [LEAD_MAX_MS]. */
private fun leadBefore(lines: List<LyricLine>, index: Int): Long {
    val line = lines.getOrNull(index) ?: return LEAD_MIN_MS
    val next = lines.getOrNull(index + 1) ?: return LEAD_MIN_MS
    val sungUntil = line.words.lastOrNull()?.timeMs ?: line.timeMs
    return (next.timeMs - sungUntil).coerceIn(LEAD_MIN_MS, LEAD_MAX_MS)
}

@Composable
private fun SyncedLyrics(
    lines: List<LyricLine>,
    translations: Map<String, String>,
    viewModel: NowPlayingViewModel,
    effects: PlayerEffects,
    active: Boolean,
    selection: Set<Int>?,
    onLongPressLine: (Int) -> Unit,
    onSelectLine: (Int) -> Unit,
    onOpenLyricsSource: () -> Unit,
    onUserInteraction: () -> Unit
) {
    val selecting = selection != null
    val progressState = viewModel.playbackProgress.collectAsStateWhileActive(active)
    // The letter-by-letter sweep runs smoothly between the player's position updates only while
    // the music plays and the lyrics are visible; covered or paused, it holds still.
    val isPlaying = viewModel.stableUiState.collectAsState().value.isPlaying && active
    // One clock for the whole page: where the song is, running on its own frames between the
    // player's reports and steered by them. The line being sung, the sweep and the moving words
    // all read it, so they always agree with each other.
    val playhead = remember(lines) { mutableLongStateOf(progressState.value.currentPositionMs) }
    // The line being sung, set along with the clock and only when it changes. Worked out from the
    // clock where it's read instead, every line on the page was checked again on every frame.
    var activeIndex by remember(lines) { mutableIntStateOf(lines.indexOfLast { it.timeMs <= playhead.longValue }) }
    fun moveTo(positionMs: Long) {
        playhead.longValue = positionMs
        activeIndex = lines.indexOfLast { it.timeMs <= positionMs }
    }
    // The player's latest report: position, when it was read, and its jump count.
    val reported = remember { longArrayOf(0L, 0L, 0L) }
    LaunchedEffect(lines, progressState, isPlaying) {
        snapshotFlow { progressState.value }.collect { report ->
            val jumped = report.jumps.toLong() != reported[2]
            reported[0] = report.currentPositionMs
            reported[1] = report.sampledAtNanos.takeIf { it > 0L } ?: System.nanoTime()
            reported[2] = report.jumps.toLong()
            // Paused: the page holds still, moving only for a seek (or to catch up).
            if (!isPlaying && (jumped || report.currentPositionMs > playhead.longValue)) {
                moveTo(report.currentPositionMs)
            }
        }
    }
    LaunchedEffect(lines, isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        val steer = LyricPlayhead()
        while (true) {
            withFrameNanos { now ->
                moveTo(steer.frame(now, reported[0], reported[1], reported[2], playhead.longValue))
            }
        }
    }
    val listState = rememberLazyListState()
    val follow = remember(lines) { LyricFollow() }
    // The line the page moves to: the next one, a moment before it's sung.
    var focusIndex by remember(lines) { mutableStateOf(-1) }
    var focusSpanMs by remember(lines) { mutableStateOf(LEAD_MAX_MS) }
    var autoFollow by remember { mutableStateOf(true) }
    // The page opens already resting on the line being sung; only later lines glide into place.
    val opened = remember(lines) { booleanArrayOf(false) }
    val latestOnInteraction by rememberUpdatedState(onUserInteraction)
    val haptics = LocalHapticFeedback.current

    // A drag pauses auto-follow; it resumes once the fling has settled plus a short grace period.
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collectLatest { interaction ->
            when (interaction) {
                is DragInteraction.Start -> {
                    autoFollow = false
                    latestOnInteraction()
                }
                is DragInteraction.Stop, is DragInteraction.Cancel -> {
                    snapshotFlow { listState.isScrollInProgress }.first { !it }
                    delay(RESUME_FOLLOW_DELAY_MS)
                    autoFollow = true
                }
            }
        }
    }

    // Drives the ripple's frames only while a move is still settling, then stops.
    LaunchedEffect(follow, active) {
        if (!active) return@LaunchedEffect
        snapshotFlow { follow.run }.collectLatest { run ->
            if (run == null) return@collectLatest
            while (follow.run === run) {
                withFrameNanos { now ->
                    follow.frameNanos = now
                    if (run.isFinished(now)) follow.run = null
                }
            }
        }
    }

    // Moves the focus to the line being sung, then - while playing - to the next one a moment
    // before it starts, so the page is already there when it's sung.
    LaunchedEffect(lines, activeIndex, isPlaying) {
        if (focusIndex < activeIndex || focusIndex > activeIndex + 1) {
            focusSpanMs = LEAD_MAX_MS
            focusIndex = activeIndex
        }
        val next = lines.getOrNull(activeIndex + 1) ?: return@LaunchedEffect
        if (!isPlaying) return@LaunchedEffect
        val lead = leadBefore(lines, activeIndex)
        repeat(3) {
            val wait = next.timeMs - lead - playhead.longValue
            if (wait > 30) delay(wait)
        }
        focusSpanMs = lead
        focusIndex = activeIndex + 1
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val anchorPx = with(density) { (maxHeight * 0.14f).toPx() }
        val topSpacer = maxHeight * 0.14f

        // Holds still while lines are being picked; follows again after.
        LaunchedEffect(focusIndex, autoFollow, active, selecting) {
            if (!active || !autoFollow || selecting || focusIndex < 0) return@LaunchedEffect
            val itemIndex = focusIndex + 1
            if (!opened[0]) {
                opened[0] = true
                follow.run = null
                listState.scrollToItem(itemIndex, -anchorPx.toInt())
                return@LaunchedEffect
            }
            val target = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.index == itemIndex }
            if (target == null) {
                follow.run = null
                listState.animateScrollToItem(itemIndex, -anchorPx.toInt())
                return@LaunchedEffect
            }
            val delta = target.offset - anchorPx
            if (abs(delta) < 1f) return@LaunchedEffect
            val span = focusSpanMs.toInt()
            follow.run = FollowRun(delta, focusIndex, System.nanoTime().also { follow.frameNanos = it }, span.toFloat())
            listState.animateScrollBy(delta, tween(span, easing = LineEasing))
        }

        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .lyricsLayer()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onUserInteraction)
        ) {
            item(key = "lyrics_intro") {
                Box(Modifier.fillMaxWidth().height(topSpacer), contentAlignment = Alignment.BottomStart) {
                    val firstTime = lines.first().timeMs
                    if (activeIndex < 0 && firstTime >= INTRO_COUNTDOWN_MIN_MS) {
                        CountdownDots(
                            clock = playhead,
                            isPlaying = isPlaying,
                            startMs = 0L,
                            endMs = firstTime,
                            modifier = Modifier.padding(start = 28.dp, bottom = 8.dp)
                        )
                    }
                }
            }
            itemsIndexed(lines, key = { index, line -> "${index}_${line.timeMs}" }) { index, line ->
                val isActive = index == activeIndex
                val distance = if (activeIndex < 0) index + 1 else abs(index - activeIndex)
                Box(Modifier.graphicsLayer { translationY = follow.offsetFor(index) }) {
                    if (line.text.isBlank()) {
                        // A break keeps the same height whether its dots show or not: growing and
                        // shrinking, it shifted every line under it just as the page settled.
                        Box(Modifier.padding(start = 28.dp, top = 8.dp, bottom = 8.dp).height(13.dp), contentAlignment = Alignment.CenterStart) {
                            androidx.compose.animation.AnimatedVisibility(
                                visible = isActive,
                                enter = fadeIn(tween(LINE_SETTLE_MS, easing = LineEasing)),
                                exit = fadeOut(tween(LINE_SETTLE_MS, easing = LineEasing))
                            ) {
                                val endMs = lines.getOrNull(index + 1)?.timeMs ?: (line.timeMs + 5000L)
                                CountdownDots(
                                    clock = playhead,
                                    isPlaying = isPlaying,
                                    startMs = line.timeMs,
                                    endMs = endMs
                                )
                            }
                        }
                    } else Column {
                        val parts = remember(line) { splitBacking(line) }
                        val next = lines.getOrNull(index + 1)
                        // The line just sung keeps its words up (and its held word's glow fading)
                        // as it moves away, instead of dropping them the moment the next starts.
                        val moving = isActive || (effects.lyricsWordMotion && activeIndex >= 0 && index == activeIndex - 1)
                        LyricLineText(
                            text = parts.main.text,
                            sweep = if (moving && !selecting) sweepTiming(parts.main, next) else null,
                            progressState = progressState,
                            isPlaying = isPlaying,
                            isActive = isActive,
                            distance = distance,
                            blurEnabled = autoFollow && effects.lyricsBlur && !selecting,
                            selected = selection?.let { index in it },
                            onLongClick = { onLongPressLine(index) },
                            onClick = {
                                if (selecting) {
                                    onSelectLine(index)
                                    return@LyricLineText
                                }
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                latestOnInteraction()
                                autoFollow = true
                                viewModel.seekTo(line.timeMs)
                            },
                            motion = effects.lyricsWordMotion,
                            clock = playhead
                        )
                        parts.backing?.let { backing ->
                            LyricLineText(
                                text = backing.text,
                                sweep = if (moving && !selecting) sweepTiming(backing, next) else null,
                                progressState = progressState,
                                isPlaying = isPlaying,
                                isActive = isActive,
                                distance = distance,
                                blurEnabled = autoFollow && effects.lyricsBlur && !selecting,
                                    selected = selection?.let { index in it },
                                onLongClick = { onLongPressLine(index) },
                                onClick = {
                                    if (selecting) {
                                        onSelectLine(index)
                                        return@LyricLineText
                                    }
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    latestOnInteraction()
                                    autoFollow = true
                                    viewModel.seekTo(line.timeMs)
                                },
                                backing = true,
                                clock = playhead,
                                modifier = Modifier.offset(y = (-2).dp)
                            )
                        }
                        translations[line.text.trim()]?.let { translated ->
                            TranslationLine(translated, selection?.let { index in it } ?: isActive, distance,
                                blurEnabled = autoFollow && effects.lyricsBlur && !selecting)
                        }
                    }
                }
            }
            item(key = "lyrics_source") { LyricsSourceButton(onOpenLyricsSource, Modifier.padding(start = 28.dp, top = 36.dp)) }
            item(key = "lyrics_tail") { Spacer(Modifier.height(maxHeight * 0.8f)) }
        }
    }
}

/** "Change lyrics source" at the end of the lyrics - opens the source picker. */
@Composable
private fun LyricsSourceButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.SwapHoriz, contentDescription = null, tint = Color.White.copy(alpha = 0.55f), modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Change lyrics source", color = Color.White.copy(alpha = 0.55f), fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

/**
 * How far the active line's letter-by-letter sweep is at any moment: at each point's time, that
 * many characters are sung, and in between it moves evenly - one point per timed word. A data class, so an equal one
 * built on the next recomposition doesn't restart the sweep.
 */
private data class SweepTiming(val points: List<WordMark>) {
    fun charsAt(positionMs: Long): Float {
        val first = points.first()
        if (positionMs <= first.timeMs) return first.chars.toFloat()
        for (i in 0 until points.lastIndex) {
            val a = points[i]
            val b = points[i + 1]
            if (positionMs < b.timeMs) {
                val span = (b.timeMs - a.timeMs).coerceAtLeast(1L)
                return a.chars + (b.chars - a.chars) * ((positionMs - a.timeMs).toFloat() / span)
            }
        }
        return points.last().chars.toFloat()
    }
}

private val GLOW_ROOM = 12.dp
private val LINE_PADDING_H = 28.dp
private val LINE_PADDING_V = 10.dp

/**
 * Lets what follows (laid out [room] taller than the line, on both ends) reach [room] past the
 * line's own top and bottom without taking up that space - so a layer there can be big enough
 * for the glow while the lines stay spaced as before.
 */
private fun Modifier.glowRoom(room: Dp): Modifier = layout { measurable, constraints ->
    val extra = room.roundToPx()
    val placeable = measurable.measure(constraints.offset(vertical = 2 * extra))
    layout(placeable.width, (placeable.height - 2 * extra).coerceAtLeast(0)) {
        placeable.place(0, -extra)
    }
}

// How unsung letters of the line being sung look: dim, but a little brighter than the lines around it.
private const val UNSUNG_ALPHA = 0.30f
// Width of the soft edge ahead of the sweep, where sung turns into unsung.
private val SWEEP_EDGE = 12.dp

/**
 * Only lyrics timed word by word sweep, exactly with the singing. Lyrics that only
 * say when each LINE starts have none: the whole line lights up at once, as before. A word-timed
 * line whose last word has no end time finishes at a normal singing pace, a little before the
 * next line.
 */
private fun sweepTiming(line: LyricLine, next: LyricLine?): SweepTiming? {
    if (line.words.isEmpty()) return null
    val length = line.text.length
    val latestEnd = (next?.timeMs ?: Long.MAX_VALUE) - 150L
    val points = line.words.toMutableList()
    if (points.first().chars > 0) points.add(0, WordMark(minOf(line.timeMs, points.first().timeMs), 0))
    val last = points.last()
    if (last.chars < length) {
        val paced = ((length - last.chars) * 80L).coerceAtLeast(300L)
        points += WordMark(last.timeMs + paced.coerceAtMost(latestEnd - last.timeMs).coerceAtLeast(100L), length)
    }
    return SweepTiming(points)
}

/** A line with its backing vocals - the parts in brackets - taken out to show under it. */
private class LineParts(val main: LyricLine, val backing: LyricLine?)

/**
 * Splits the bracketed parts out of [line]: the rest is the line, the brackets (joined by a
 * space) its backing vocals, each with its own word timing. A line that's all brackets, or has
 * none, stays as it is.
 */
private fun splitBacking(line: LyricLine): LineParts {
    val text = line.text
    if ('(' !in text) return LineParts(line, null)
    val main = StringBuilder()
    val back = StringBuilder()
    val mainAt = IntArray(text.length + 1)
    val backAt = IntArray(text.length + 1)
    var depth = 0
    for (i in text.indices) {
        val c = text[i]
        if (c == '(' && depth == 0 && back.isNotEmpty() && !back.last().isWhitespace()) back.append(' ')
        mainAt[i] = main.length
        backAt[i] = back.length
        when {
            c == '(' -> { depth++; back.append(c) }
            c == ')' && depth > 0 -> { depth--; back.append(c) }
            depth > 0 -> back.append(c)
            c.isWhitespace() -> if (main.isNotEmpty() && !main.last().isWhitespace()) main.append(' ')
            else -> main.append(c)
        }
    }
    mainAt[text.length] = main.length
    backAt[text.length] = back.length
    val mainText = main.toString().trimEnd()
    val backText = back.toString().trim()
    if (mainText.isBlank() || backText.none { it.isLetterOrDigit() }) return LineParts(line, null)
    fun marks(at: IntArray, length: Int) = line.words.map { WordMark(it.timeMs, at[it.chars.coerceIn(0, text.length)].coerceAtMost(length)) }
    return LineParts(
        LyricLine(line.timeMs, mainText, marks(mainAt, mainText.length)),
        LyricLine(line.timeMs, backText, marks(backAt, backText.length))
    )
}

/**
 * Dims what isn't sung yet: every letter is drawn white, then each wrapped line is masked -
 * sung part kept, the rest faded to [UNSUNG_ALPHA] - with a soft edge at [sungChars]. The glow
 * is drawn with the text, so the mask fades it the same way and it follows the sweep. Right-to-
 * left lines (Arabic) sweep from the right.
 */
private fun DrawScope.maskUnsung(layout: TextLayoutResult, sungChars: Float) {
    val dim = Color.White.copy(alpha = UNSUNG_ALPHA)
    val lastLine = layout.lineCount - 1
    for (line in 0..lastLine) {
        val start = layout.getLineStart(line)
        val end = layout.getLineEnd(line)
        if (sungChars >= end) continue
        // Reaches past the line's own box (and the whole box above/below the first/last line)
        // so the glow around unsung letters is faded too.
        val top = if (line == 0) -size.height else layout.getLineTop(line)
        val bottom = if (line == lastLine) size.height * 2 else layout.getLineBottom(line)
        val area = Size(size.width + 2 * size.width, bottom - top)
        val topLeft = Offset(-size.width, top)
        if (sungChars <= start) {
            drawRect(dim, topLeft, area, blendMode = BlendMode.DstIn)
            continue
        }
        val index = sungChars.toInt().coerceIn(start, end - 1)
        val rtl = layout.getParagraphDirection(index) == ResolvedTextDirection.Rtl
        val x0 = layout.getHorizontalPosition(index, usePrimaryDirection = true)
        // The offset at a wrapped line's end belongs to the next line (its x is that line's
        // start), so the last letter ends at the line's own edge instead.
        val x1 = if (index + 1 >= end) {
            if (rtl) layout.getLineLeft(line) else layout.getLineRight(line)
        } else {
            layout.getHorizontalPosition(index + 1, usePrimaryDirection = true)
        }
        val x = x0 + (x1 - x0) * (sungChars - index)
        val edge = if (rtl) -SWEEP_EDGE.toPx() else SWEEP_EDGE.toPx()
        val brush = Brush.horizontalGradient(
            listOf(Color.White, dim),
            startX = x,
            endX = x + edge
        )
        drawRect(brush, topLeft, area, blendMode = BlendMode.DstIn)
    }
}

/**
 * How many letters of [text] are sung, updated every frame from the player's position (which
 * only arrives a few times a second) while it plays and [sweep] runs. Read it only while drawing,
 * so a frame's change redraws the line without recomposing anything. No [sweep]: stays 0, no
 * frames asked for.
 */
@Composable
private fun rememberSungChars(
    text: String,
    sweep: SweepTiming?,
    progressState: State<PlaybackProgress>,
    isPlaying: Boolean,
    // Also follows the position shown (for Word Motion), and keeps going until [runUntilMs] when
    // words are still moving after the last letter is sung.
    positionOut: androidx.compose.runtime.MutableLongState? = null,
    runUntilMs: Long = 0L
): State<Float> {
    val sungChars = remember { mutableFloatStateOf(0f) }
    if (sweep != null) {
        LaunchedEffect(sweep, isPlaying, runUntilMs) {
            val length = text.length.toFloat()
            fun update(positionMs: Long) {
                sungChars.floatValue = sweep.charsAt(positionMs).coerceIn(0f, length)
                positionOut?.longValue = positionMs
            }
            if (!isPlaying) {
                // Paused: hold still, but follow a seek.
                snapshotFlow { progressState.value.currentPositionMs }.collect { update(it) }
                return@LaunchedEffect
            }
            var anchorMs = progressState.value.currentPositionMs
            var anchorNanos = System.nanoTime()
            var shownMs = anchorMs
            var lastNanos = anchorNanos
            update(anchorMs)
            while (true) {
                withFrameNanos { now ->
                    val reported = progressState.value.currentPositionMs
                    if (reported != anchorMs) {
                        anchorMs = reported
                        anchorNanos = now
                    }
                    // The words run on their own frames, steered by the player's reports rather
                    // than set by them: a report a little off is closed gently, so the sweep never
                    // jumps or stops; a seek is taken at once.
                    val dt = ((now - lastNanos) / 1_000_000L).coerceAtLeast(0L)
                    lastNanos = now
                    val target = anchorMs + (now - anchorNanos) / 1_000_000
                    val error = target - (shownMs + dt)
                    shownMs = when {
                        error < -400 || error > 1500 -> target
                        error >= 300 -> shownMs + dt + (error * minOf(1f, dt / 130f)).toLong()
                        else -> shownMs + dt + (error * dt / (dt + 600f)).toLong().coerceIn(-dt / 2, dt / 4)
                    }
                    update(shownMs)
                }
                // Done sweeping: stop asking for frames until the position jumps (a seek back
                // into this line); the next line restarts this effect anyway.
                if (sungChars.floatValue >= length && shownMs >= runUntilMs) {
                    val doneAt = progressState.value.currentPositionMs
                    snapshotFlow { progressState.value.currentPositionMs }.first { it < doneAt }
                    anchorMs = progressState.value.currentPositionMs
                    anchorNanos = System.nanoTime()
                    lastNanos = anchorNanos
                    shownMs = anchorMs
                    update(anchorMs)
                }
            }
        }
    }
    return sungChars
}

/**
 * The line being sung, under the title on Now Playing's cover page: a note and the line, the
 * next one fading in as it starts. Word-timed lyrics light up word by word; the
 * rest show the whole line. Nothing between lines (an instrumental break) shows nothing, and a
 * jump of more than one line (a seek) switches without the fade. Follows the position only
 * while [active]; it asks for frames only during a fade or a word-timed sweep.
 */
@Composable
internal fun CurrentLyricLine(
    lines: List<LyricLine>,
    viewModel: NowPlayingViewModel,
    active: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val progressState = viewModel.playbackProgress.collectAsStateWhileActive(active)
    val index by remember(lines, progressState) {
        derivedStateOf {
            val position = progressState.value.currentPositionMs
            lines.indexOfLast { it.timeMs <= position }.takeIf { it >= 0 && lines[it].text.isNotBlank() } ?: -1
        }
    }
    AnimatedContent(
        targetState = index,
        transitionSpec = {
            if (abs(targetState - initialState) <= 1 || initialState < 0 || targetState < 0) {
                fadeIn(tween(300, easing = LyricEasing)) togetherWith fadeOut(tween(300, easing = LyricEasing))
            } else {
                EnterTransition.None togetherWith ExitTransition.None
            }
        },
        contentAlignment = Alignment.CenterStart,
        label = "currentLyricLine",
        modifier = modifier.clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)
    ) { shown ->
        val line = lines.getOrNull(shown)
        if (line == null) {
            Spacer(Modifier.fillMaxWidth())
            return@AnimatedContent
        }
        val sweep = remember(line, shown) { sweepTiming(line, lines.getOrNull(shown + 1)) }
        val sungChars by rememberSungChars(line.text, sweep, progressState, isPlaying && active)
        var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
        // Arabic letters sit lower in their line than English ones: an Arabic line is lifted a
        // little so it stays level with the note.
        val rtl = layout?.let { it.layoutInput.text.isNotEmpty() && it.getParagraphDirection(0) == ResolvedTextDirection.Rtl } == true
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.MusicNote,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.7f),
                modifier = Modifier.size(15.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = line.text,
                onTextLayout = { layout = it },
                // Word-timed: white, the mask dims what isn't sung yet. Line-timed: the whole line.
                color = if (sweep != null) Color.White else Color.White.copy(alpha = 0.85f),
                fontSize = 15.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                // Arabic sweeps from the right, like the lyrics page.
                style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
                modifier = Modifier.offset(y = if (rtl) (-3).dp else 0.dp).then(if (sweep != null) Modifier
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        layout?.let { maskUnsung(it, sungChars) }
                    }
                else Modifier)
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LyricLineText(
    text: String,
    sweep: SweepTiming?,
    progressState: State<PlaybackProgress>,
    isPlaying: Boolean,
    isActive: Boolean,
    distance: Int,
    blurEnabled: Boolean,
    // Picking lines to share: picked ones bright, the rest dim, whichever is being sung.
    selected: Boolean?,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    // Words lift as they're sung; held words glow and their letters rise.
    motion: Boolean = false,
    // Backing vocals: smaller, right under their line.
    backing: Boolean = false,
    // Where the song is, from the page's clock.
    clock: State<Long>,
    modifier: Modifier = Modifier
) {
    // Lines fade gradually the further they are from the one being sung, still readable.
    val alpha by animateFloatAsState(
        targetValue = when (selected) {
            null -> if (isActive) 1f else LINE_FALLOFF_ALPHA[distance.coerceIn(0, LINE_FALLOFF_ALPHA.lastIndex)]
            else -> if (selected) 1f else 0.3f
        } * if (backing) BACKING_ALPHA else 1f,
        animationSpec = tween(LINE_SETTLE_MS, easing = LineEasing),
        label = "lyricAlpha"
    )
    val scale by animateFloatAsState(
        targetValue = if (selected ?: isActive) 1f else INACTIVE_SCALE,
        animationSpec = tween(LINE_SETTLE_MS, easing = LineEasing),
        label = "lyricScale"
    )
    val blurRadius by rememberLineBlur(isActive, distance, blurEnabled)
    val words = remember(text, sweep, motion) { if (motion && sweep != null) motionWords(text, sweep.points) else emptyList() }
    val sungChars by remember(text, sweep, clock) {
        derivedStateOf { sweep?.charsAt(clock.value)?.coerceIn(0f, text.length.toFloat()) ?: 0f }
    }
    // Where the words are in their moving: still before the first is sung and once the last has
    // settled, so a line at rest isn't drawn again every frame.
    val motionClock by remember(words, clock) {
        val from = words.minOfOrNull { it.startMs } ?: 0L
        val until = maxOf(from, motionEndMs(words))
        derivedStateOf { if (until == from) from else clock.value.coerceIn(from, until) }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val rtlLine = layout?.let { it.layoutInput.text.isNotEmpty() && it.getParagraphDirection(0) == ResolvedTextDirection.Rtl } == true
    val wordMotion = remember(layout, words) { layout?.let { if (words.isEmpty()) null else wordMotion(it, words) } }
    val padTop = if (backing) 0.dp else LINE_PADDING_V
    val fontSize = if (backing) 23.sp else 34.sp

    Text(
        text = text,
        onTextLayout = { layout = it },
        color = Color.White,
        fontSize = fontSize,
        fontWeight = if (backing) FontWeight.Bold else FontWeight.ExtraBold,
        lineHeight = if (backing) 29.sp else 41.sp,
        letterSpacing = (-0.4).sp,
        // Each line runs its own language's way: Arabic from the right (and its sweep with it),
        // English from the left. Left unset, every line was laid out left to right.
        style = LocalTextStyle.current.copy(textDirection = TextDirection.Content),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(interactionSource = remember { MutableInteractionSource() }, indication = null,
                onLongClick = onLongClick, onClick = onClick)
            // The layers below reach GLOW_ROOM past the line's top and bottom, without taking
            // that space, so they're big enough for the glow (a layer cuts off what's outside it).
            .glowRoom(GLOW_ROOM)
            // The line being sung: a layer where the sweep's mask fades the letters not sung
            // yet. Only this mask is redrawn as the sweep moves - the letters and glow under it
            // are the cached image below.
            .then(
                if (sweep != null) Modifier
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val origin = Offset(LINE_PADDING_H.toPx(), (GLOW_ROOM + padTop).toPx())
                        val textLayout = layout
                        val moving = wordMotion
                        if (moving != null) {
                            moving.draw(this, motionClock, origin, WORD_LIFT.toPx(), fontSize.toPx()) { this@drawWithContent.drawContent() }
                        } else {
                            drawContent()
                        }
                        if (textLayout != null) translate(origin.x, origin.y) { maskUnsung(textLayout, sungChars) }
                    }
                else Modifier
            )
            .graphicsLayer {
                // Every line is its own cached image: letters, glow and blur are drawn into it
                // once, and fading, scaling or gliding it only moves that image - cheap enough
                // for 120 fps. (Redrawn only while the glow fades in/out or the blur changes.)
                compositingStrategy = CompositingStrategy.Offscreen
                this.alpha = alpha
                scaleX = scale
                scaleY = scale
                // Grows from the side the line starts on.
                transformOrigin = TransformOrigin(if (rtlLine) 1f else 0f, 0.5f)
            }
            .padding(start = LINE_PADDING_H, end = LINE_PADDING_H, top = GLOW_ROOM + padTop, bottom = GLOW_ROOM + LINE_PADDING_V)
            .then(if (blurRadius > 0.2.dp) Modifier.blur(blurRadius, BlurredEdgeTreatment.Unbounded) else Modifier)
    )
}

// How far a sung word lifts.
private val WORD_LIFT = 2.dp
// Lines around the one being sung, by how far away they are: fainter and (with Lyrics Blur) a
// little blurred, the further the fainter.
private val LINE_FALLOFF_ALPHA = floatArrayOf(1f, 0.22f, 0.17f, 0.14f, 0.12f, 0.10f)
private val LINE_FALLOFF_BLUR = floatArrayOf(0f, 1f, 1f, 1.7f, 2.4f)
private const val INACTIVE_SCALE = 0.98f
private const val BACKING_ALPHA = 0.72f
// How lines settle when the line being sung changes: fade, size and blur together.
private const val LINE_SETTLE_MS = 400

/**
 * Steers the page's clock toward the player's reports, frame by frame. Each report is dated by when
 * it was read from the player and carried forward from there. The clock closes the gap by running a
 * little faster or slower, and never goes back on its own: only a jump the player announces (a seek,
 * a new song, a repeat) moves it back, at once. Far behind for a while with nothing announced, it
 * believes the player.
 */
private class LyricPlayhead {
    private var lastNanos = -1L
    private var lastJumps = Long.MIN_VALUE
    private var farBehindSince = -1L

    fun frame(now: Long, reportedMs: Long, reportedAt: Long, jumps: Long, shownMs: Long): Long {
        val target = reportedMs + (now - minOf(reportedAt, now)) / 1_000_000
        val jumped = lastJumps != Long.MIN_VALUE && jumps != lastJumps
        lastJumps = jumps
        if (lastNanos < 0 || jumped) {
            val firstRun = lastNanos < 0
            lastNanos = now
            farBehindSince = -1L
            // Resuming: keep the words where they stopped unless the song is really elsewhere.
            return if (firstRun && !jumped && target < shownMs && shownMs - target < FAR_OFF_MS) shownMs else target
        }
        val dt = ((now - lastNanos) / 1_000_000).coerceAtLeast(0L)
        lastNanos = now
        val error = target - (shownMs + dt)
        if (error < -FAR_OFF_MS) {
            if (farBehindSince < 0) farBehindSince = now
            if ((now - farBehindSince) / 1_000_000 > FAR_BEHIND_TRUST_MS) {
                farBehindSince = -1L
                return target
            }
        } else {
            farBehindSince = -1L
        }
        return when {
            error > FAR_OFF_MS -> target
            error >= 300 -> shownMs + dt + (error * minOf(1f, dt / 130f)).toLong()
            // Behind the words: slow down (to half speed at most), never stop or go back.
            else -> shownMs + dt + (error * dt / (dt + 600f)).toLong().coerceIn(-dt / 2, dt / 4)
        }
    }
}

// Further off than this, the clock jumps rather than glides.
private const val FAR_OFF_MS = 1500L
// How long the player must say the song is far behind the words, with no jump announced, before
// the words go back to it.
private const val FAR_BEHIND_TRUST_MS = 800L
private val LineEasing = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)
/** How blurred a line [distance] lines from the one being sung is: a touch more the further away,
 * settling with the line's fade. */
@Composable
private fun rememberLineBlur(isActive: Boolean, distance: Int, blurEnabled: Boolean): State<Dp> {
    val target = if (!blurEnabled || isActive || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 0.dp
    else LINE_FALLOFF_BLUR[distance.coerceIn(0, LINE_FALLOFF_BLUR.lastIndex)].dp
    return animateDpAsState(target, tween(LINE_SETTLE_MS, easing = LineEasing), label = "lyricBlur")
}

/** A line's translation, right under it: about 60% of its size, calmer, and fading and blurring
 * with it. */
@Composable
private fun TranslationLine(text: String, isActive: Boolean, distance: Int, blurEnabled: Boolean) {
    val alpha by animateFloatAsState(
        targetValue = 0.85f * if (isActive) 1f else LINE_FALLOFF_ALPHA[distance.coerceIn(0, LINE_FALLOFF_ALPHA.lastIndex)],
        animationSpec = tween(LINE_SETTLE_MS, easing = LineEasing),
        label = "translationAlpha"
    )
    val blurRadius by rememberLineBlur(isActive, distance, blurEnabled)
    Text(
        text = text,
        color = Color.White,
        fontSize = 20.sp,
        fontWeight = FontWeight.Bold,
        lineHeight = 25.sp,
        style = TranslationStyle.copy(fontFamily = appFontFamily),
        modifier = Modifier
            .fillMaxWidth()
            // Moved up before the fade's layer, so the layer moves with it: inside the layer, the
            // top of the line went past its edge and was cut off - the tops of Arabic letters.
            .offset(y = (-6).dp)
            .graphicsLayer { this.alpha = alpha }
            .padding(start = LINE_PADDING_H, end = LINE_PADDING_H, bottom = LINE_PADDING_V)
            .then(if (blurRadius > 0.2.dp) Modifier.blur(blurRadius, BlurredEdgeTreatment.Unbounded) else Modifier)
    )
}

/** Three dots that fill one after another across an instrumental gap, gently breathing. */
@Composable
private fun CountdownDots(
    clock: State<Long>,
    isPlaying: Boolean,
    startMs: Long,
    endMs: Long,
    modifier: Modifier = Modifier
) {
    // Fills on the page's clock, in step with the lines; read only when drawing.
    val span = (endMs - startMs).coerceAtLeast(1L)
    val fill by remember(startMs, span, clock) {
        derivedStateOf { ((clock.value - startMs).toFloat() / span).coerceIn(0f, 1f) }
    }
    // Breathes only while the song plays: paused, an endless animation here kept the whole
    // screen redrawing every frame with nothing moving.
    val breath: State<Float> = if (isPlaying) {
        rememberInfiniteTransition(label = "countdownBreath").animateFloat(
            initialValue = 0.92f,
            targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(1400, easing = LyricEasing), RepeatMode.Reverse),
            label = "countdownBreathScale"
        )
    } else {
        remember { mutableFloatStateOf(1f) }
    }
    Row(
        modifier.graphicsLayer {
            scaleX = breath.value
            scaleY = breath.value
            transformOrigin = TransformOrigin(0f, 0.5f)
        },
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        repeat(3) { dot ->
            Box(
                Modifier
                    .size(11.dp)
                    .graphicsLayer { alpha = 0.25f + 0.75f * (fill * 3f - dot).coerceIn(0f, 1f) }
                    .background(Color.White, CircleShape)
            )
        }
    }
}

/**
 * The lyrics, their top and bottom edges faded. Only those two strips go through a layer of their
 * own (the fade cuts their alpha); the middle is drawn straight to the screen. One layer for the
 * whole page was filled and copied over again on every frame of the sweep.
 *
 * No additive (Plus) blend over the artwork any more: that wrapped this whole screen-sized layer
 * in a second one, redrawn on every frame the lyrics changed - the sweep and the line glide make
 * that most frames - which tripled the GPU time per frame (measured: ~9 ms with it, ~2.3 without).
 * The only glow is a held word's, on the line being sung (LyricLineText).
 */
private fun Modifier.lyricsLayer(): Modifier = this
    .graphicsLayer { }
    .drawWithCache {
        val topFade = size.height * 0.07f
        val bottomFade = size.height * 0.82f
        // Cut on whole pixels, inside the solid part, so no seam shows where the strips meet.
        val top = Rect(0f, 0f, size.width, ceil(topFade))
        val bottom = Rect(0f, floor(bottomFade), size.width, size.height)
        val topBrush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black), startY = 0f, endY = topFade)
        val bottomBrush = Brush.verticalGradient(listOf(Color.Black, Color.Transparent), startY = bottomFade, endY = size.height)
        val paint = Paint()
        onDrawWithContent {
            clipRect(0f, top.bottom, size.width, bottom.top) { this@onDrawWithContent.drawContent() }
            fun faded(strip: Rect, brush: Brush) = clipRect(strip.left, strip.top, strip.right, strip.bottom) {
                drawContext.canvas.saveLayer(strip, paint)
                this@onDrawWithContent.drawContent()
                drawRect(brush, strip.topLeft, strip.size, blendMode = BlendMode.DstIn)
                drawContext.canvas.restore()
            }
            faded(top, topBrush)
            faded(bottom, bottomBrush)
        }
    }
