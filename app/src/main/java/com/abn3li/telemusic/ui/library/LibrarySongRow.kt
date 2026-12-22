package com.abn3li.telemusic.ui.library

import com.abn3li.telemusic.ui.theme.secondInk
import androidx.compose.ui.draw.alpha
import com.abn3li.telemusic.ui.theme.appFontFamily
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import com.abn3li.telemusic.ui.theme.MENU_DIM
import com.abn3li.telemusic.ui.theme.SystemBarsState
import com.abn3li.telemusic.data.local.listArtwork
import com.abn3li.telemusic.data.local.displayArtwork
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitHorizontalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.horizontalDrag
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.aspectRatio
import com.abn3li.telemusic.repository.ArtworkChoice
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.collectAsState
import com.abn3li.telemusic.data.settings.NewPlaylistPlace
import com.abn3li.telemusic.data.settings.PlaylistPrivacy
import com.abn3li.telemusic.data.youtube.PlaylistSong
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.foundation.border
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import coil.compose.AsyncImage
import com.abn3li.telemusic.data.local.PlaylistEntity
import com.abn3li.telemusic.data.local.SongEntity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons
import com.abn3li.telemusic.ui.theme.MenuIcons
import com.abn3li.telemusic.ui.message.AppMessages
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.theme.SmallIcons

/** Everything a song row's swipe and long-press card can do, bound once per screen. */
@Stable
internal class LibrarySongActions(
    val playlists: List<PlaylistEntity>,
    val downloadingIds: Set<Long>,
    val onPlayNext: (SongEntity) -> Unit,
    val onToggleFavorite: (SongEntity) -> Unit,
    val onDownload: (SongEntity) -> Unit,
    val onRemoveDownload: (SongEntity) -> Unit,
    val onClearSong: (SongEntity) -> Unit,
    val onAddToPlaylist: (Long, SongEntity) -> Unit,
    val onCreatePlaylistAndAdd: (String, SongEntity) -> Unit,
    val onCreatePlaylistAndAddSongs: (String, List<SongEntity>) -> Unit,
    val onFindArtwork: ArtworkFinder,
    val onGoToArtist: (String) -> Unit,
    val onGoToAlbum: (String) -> Unit,
    val onDownloadSongs: (List<SongEntity>) -> Unit = { songs -> songs.forEach(onDownload) },
    // Only on the Cached list (Downloads): the song card offers Remove from Cache.
    val onRemoveFromCache: ((SongEntity) -> Unit)? = null,
    // Only inside a playlist on this phone: the song card offers Remove from Playlist.
    val onRemoveFromPlaylist: ((SongEntity) -> Unit)? = null
) {
    fun withRemoveFromCache(remove: ((SongEntity) -> Unit)?): LibrarySongActions =
        if (remove == onRemoveFromCache) this
        else LibrarySongActions(playlists, downloadingIds, onPlayNext, onToggleFavorite, onDownload, onRemoveDownload,
            onClearSong, onAddToPlaylist, onCreatePlaylistAndAdd, onCreatePlaylistAndAddSongs, onFindArtwork, onGoToArtist,
            onGoToAlbum, onDownloadSongs, remove, onRemoveFromPlaylist)

    fun withRemoveFromPlaylist(remove: ((SongEntity) -> Unit)?): LibrarySongActions =
        if (remove == onRemoveFromPlaylist) this
        else LibrarySongActions(playlists, downloadingIds, onPlayNext, onToggleFavorite, onDownload, onRemoveDownload,
            onClearSong, onAddToPlaylist, onCreatePlaylistAndAdd, onCreatePlaylistAndAddSongs, onFindArtwork, onGoToArtist,
            onGoToAlbum, onDownloadSongs, onRemoveFromCache, remove)
}

/** The small marks before a song's subtitle saying where it comes from. Every song row shows its
 * own; a page can give more (Liked Songs adds the YouTube copy's beside a Telegram song's). */
internal val LocalSongSourceMark = androidx.compose.runtime.staticCompositionLocalOf<((SongEntity) -> List<Pair<androidx.compose.ui.graphics.vector.ImageVector, androidx.compose.ui.graphics.Color>>)?> { null }

/** A source mark on its own, for rows that aren't library song rows (YouTube results, the queue). */
@Composable
internal fun SourceMark(mark: Pair<androidx.compose.ui.graphics.vector.ImageVector, androidx.compose.ui.graphics.Color>) {
    Icon(mark.first, contentDescription = null, tint = mark.second, modifier = Modifier.size(13.dp))
    Spacer(Modifier.width(4.dp))
}

internal sealed interface SongRowLeading {
    data object Artwork : SongRowLeading
    data class TrackNumber(val number: Int) : SongRowLeading
}

private val RowMinHeight = 64.dp
/** An album's song with its title alone, in the library and on YouTube's pages alike. */
internal val AlbumRowMinHeight = 52.dp

/** How long a song is, at the end of an album's row; nothing when it isn't known. */
@Composable
internal fun SongLength(seconds: Int) {
    if (seconds <= 0) return
    val text = if (seconds >= 3600) "%d:%02d:%02d".format(java.util.Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)
        else "%d:%02d".format(java.util.Locale.US, seconds / 60, seconds % 60)
    Text(text, color = secondInk(0.45f), fontSize = 14.sp, maxLines = 1, modifier = Modifier.padding(end = 6.dp),
        style = androidx.compose.material3.LocalTextStyle.current.copy(fontFeatureSettings = "tnum"))
}

/**
 * One song: artwork (or a track number), title, artist. Swipe right to "Play next"; long-press
 * for the song card.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LibrarySongRow(
    song: SongEntity,
    actions: LibrarySongActions,
    onClick: () -> Unit,
    leading: SongRowLeading = SongRowLeading.Artwork,
    subtitle: String? = song.artist,
    horizontalPadding: Dp = 22.dp,
    // Laid out like the YouTube song rows it sits among (an artist page's In Your Library).
    likeTrackRows: Boolean = false
) {
    val editing = LocalLibraryEditing.current
    if (editing != null) {
        // Keep artwork and gesture state at one composition location across mode changes.
        EditingSongRow(song, editing, horizontalPadding) {
            LibrarySongRowContent(song, actions,
                onClick = { if (editing.selecting) editing.toggle(song.telegramMessageId) else if (!editing.reordering) onClick() },
                leading = leading, subtitle = subtitle, horizontalPadding = 0.dp,
                editing = editing.active, likeTrackRows = likeTrackRows)
        }
    } else LibrarySongRowContent(song, actions, onClick, leading, subtitle, horizontalPadding, editing = false,
        likeTrackRows = likeTrackRows)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun LibrarySongRowContent(song: SongEntity, actions: LibrarySongActions, onClick: () -> Unit,
    leading: SongRowLeading, subtitle: String?, horizontalPadding: Dp, editing: Boolean,
    likeTrackRows: Boolean = false) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    var rowTopInWindow by remember { mutableFloatStateOf(0f) }
    // Plain holder, not state: only read at the moment of a long-press.
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(2) }
    var menuOpen by remember { mutableStateOf(false) }
    // The ••• button's place on screen when it was tapped; null when the menu came from a long press.
    var menuButton by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    // Kept across a rotation, so Edit Info stays open when the phone turns.
    var editOpen by androidx.compose.runtime.saveable.rememberSaveable(song.telegramMessageId) { mutableStateOf(false) }
    val albumTrack = leading is SongRowLeading.TrackNumber
    // An album's song by the album's own artist: one line, so a lower row.
    val oneLine = albumTrack && subtitle == null
    val playback = LocalCollectionPlayback.current
    val current = playback.isCurrent(song.telegramMessageId, song.youtubeVideoId)
    val kept = LocalKeptSongs.current?.has(song) ?: true
    fun openMenu(fromButton: Boolean = false) {
        rowTopInWindow = coordinates[0]?.takeIf { it.isAttached }?.positionInWindow()?.y ?: 0f
        menuButton = if (fromButton) coordinates[1]?.takeIf { it.isAttached }?.boundsInWindow() else null
        menuOpen = true
    }

    SwipeToPlayNext(
        enabled = !editing,
        onPlayNext = {
            actions.onPlayNext(song)
            AppMessages.show(context, "Playing next")
        },
        modifier = Modifier.onPlaced { coordinates[0] = it }
    ) { swipeModifier ->
        Row(
            swipeModifier
                .heightIn(min = if (oneLine) AlbumRowMinHeight else RowMinHeight)
                .fillMaxWidth()
                .alpha(if (kept) 1f else NotKeptAlpha)
                .combinedClickable(
                    onClick = { if (kept || editing) onClick() else context.sayNotKept() },
                    onLongClick = {
                        if (editing) return@combinedClickable
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        openMenu()
                    }
                )
                .padding(start = horizontalPadding, end = if (editing) horizontalPadding else (horizontalPadding - 10.dp).coerceAtLeast(0.dp), top = if (oneLine) 4.dp else 6.dp, bottom = if (oneLine) 4.dp else 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            when (leading) {
                SongRowLeading.Artwork -> Box {
                    SongArtwork(song, 52.dp, 8.dp)
                    if (current) PlayingMark(playback.isPlaying, Color.White, RoundedCornerShape(8.dp))
                }
                is SongRowLeading.TrackNumber -> Box(Modifier.width(24.dp).height(44.dp), contentAlignment = Alignment.Center) {
                    if (current) Box(Modifier.size(24.dp)) { PlayingMark(playback.isPlaying, AppAccent, scrim = null) }
                    else Text("${leading.number}", color = ink.copy(alpha = 0.42f), fontSize = 15.sp, maxLines = 1)
                }
            }
            Column(Modifier.weight(1f).padding(start = if (likeTrackRows) 12.dp else 16.dp, end = 8.dp)) {
                Text(song.title, color = if (current) AppAccent else ink, fontSize = if (albumTrack) 17.sp else 16.sp,
                    lineHeight = if (albumTrack) 22.sp else if (likeTrackRows) TextUnit.Unspecified else 16.sp,
                    fontWeight = if (albumTrack) FontWeight.Medium else FontWeight.Normal,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = if (likeTrackRows) Modifier else Modifier.padding(bottom = 1.dp))
                if (subtitle != null) {
                    val marks = LocalSongSourceMark.current?.invoke(song) ?: listOf(songSourceMark(song))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        marks.forEachIndexed { i, (icon, tint) ->
                            if (i > 0) Spacer(Modifier.width(4.dp))
                            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(13.dp))
                        }
                        if (marks.isNotEmpty()) Spacer(Modifier.width(4.dp))
                        Text(subtitle, color = if (current) AppAccent.copy(alpha = 0.75f) else secondInk(0.5f), fontSize = 13.sp, lineHeight = if (likeTrackRows) TextUnit.Unspecified else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (albumTrack) SongLength(song.durationSeconds)
            when {
                song.telegramMessageId in actions.downloadingIds ->
                    CalmSpinner(color = ink.copy(alpha = 0.5f), strokeWidth = 1.5.dp, modifier = Modifier.size(14.dp))
                song.isExplicitDownload -> DownloadedMark()
            }
            if (!editing) {
                Box(
                    Modifier.size(44.dp)
                        .onPlaced { coordinates[1] = it }
                        .clickable(onClickLabel = "Options for ${song.title}",
                            interactionSource = remember { MutableInteractionSource() }, indication = null) { openMenu(fromButton = true) },
                    contentAlignment = Alignment.Center
                ) {
                    MoreDots(lit = menuOpen && menuButton != null)
                }
            }
        }
    }

    if (menuOpen) {
        SongContextMenu(song = song, actions = actions, anchorTopPx = rowTopInWindow, button = menuButton, onDismiss = { menuOpen = false },
            onFindArtwork = { menuOpen = false; editOpen = true })
    }
    if (editOpen) EditInfoPage(song, finder = actions.onFindArtwork, onDismiss = { editOpen = false })
}

/** At the end of a downloaded song's row, in the library's lists and YouTube's alike. */
@Composable
internal fun DownloadedMark() =
    Icon(SmallIcons.Kept, contentDescription = "Downloaded", tint = ink.copy(alpha = 0.35f), modifier = Modifier.size(16.dp))

/**
 * Swipe a row right to "Play next": an accent strip grows under it with the queue icon, a tick
 * at the trigger point (a fifth of the row), and the row springs back on release. [content]
 * puts the given modifier on its row. Nothing runs until a finger moves.
 */
@Composable
internal fun SwipeToPlayNext(
    onPlayNext: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    rowBackground: Color = paper,
    content: @Composable (Modifier) -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    var rowWidth by remember { mutableIntStateOf(0) }
    val swipe = remember { Animatable(0f) }
    val playNext by rememberUpdatedState(onPlayNext)
    LaunchedEffect(enabled) { if (!enabled) swipe.snapTo(0f) }
    // Read inside the gesture, never captured: the row's width can change after it starts.
    fun trigger() = rowWidth * 0.2f
    fun dragBy(delta: Float) {
        val before = swipe.value
        val after = (before + delta).coerceIn(0f, rowWidth.toFloat())
        if ((before >= trigger()) != (after >= trigger())) haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        scope.launch { swipe.snapTo(after) }
    }
    Box(modifier.fillMaxWidth().clipToBounds().onSizeChanged { rowWidth = it.width }) {
        if (swipe.value > 0f) {
            val progress = if (rowWidth > 0) swipe.value / rowWidth else 0f
            Box(Modifier.matchParentSize()) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .width(with(LocalDensity.current) { swipe.value.toDp() })
                        .background(AppAccent),
                    contentAlignment = Alignment.CenterStart
                ) {
                    Icon(
                        TileIcons.PlayNext,
                        contentDescription = null,
                        tint = Color.Black,
                        modifier = Modifier
                            .padding(start = 24.dp)
                            .size(28.dp)
                            .graphicsLayer { scaleX = 0.82f + progress * 0.18f; scaleY = scaleX }
                    )
                }
            }
        }
        content(
            Modifier
                .graphicsLayer { translationX = swipe.value }
                .background(if (enabled) rowBackground else Color.Transparent)
                // Claims only a rightward swipe: a leftward one is left to whatever holds the
                // row (the Search pager flips back to YouTube Music with it).
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        var start = 0f
                        // Only a clearly sideways move claims the row: a diagonal scroll that
                        // drifts right is left to the list, so scrolling never sticks on a row.
                        val claimed = awaitHorizontalTouchSlopOrCancellation(down.id) { change, over ->
                            val moved = change.position - down.position
                            if (over > 0f && kotlin.math.abs(moved.x) > kotlin.math.abs(moved.y) * SIDEWAYS_RATIO) {
                                change.consume(); start = over
                            }
                        } ?: return@awaitEachGesture
                        if (rowWidth == 0) return@awaitEachGesture
                        dragBy(start)
                        horizontalDrag(claimed.id) { change ->
                            dragBy(change.positionChange().x)
                            change.consume()
                        }
                        scope.launch {
                            if (trigger() > 0f && swipe.value >= trigger()) playNext()
                            swipe.animateTo(0f, spring(dampingRatio = 0.72f, stiffness = 420f))
                        }
                    }
                }
        )
    }
}

// How much more sideways than up/down a move must be to start "Play next".
private const val SIDEWAYS_RATIO = 1.5f

@Composable
internal fun SongArtwork(song: SongEntity, size: Dp, corner: Dp, modifier: Modifier = Modifier) {
    // The cached list thumbnail is only 160 px - sharp in a list row, blurry stretched across a
    // Home card (128 dp is ~380 px). Big tiles load the full cover instead; Coil decodes it down
    // to the tile's size once and keeps it in memory, so scrolling back costs nothing.
    // If the full cover can't load (a dead link), fall back to the thumbnail rather than blank.
    var fullFailed by remember(song.telegramMessageId) { mutableStateOf(false) }
    val art = if (size >= LARGE_TILE && !fullFailed) song.displayArtwork else song.listArtwork
    Box(
        modifier.size(size).coverEdge(RoundedCornerShape(corner)).clip(RoundedCornerShape(corner)).background(LocalPalette.current.raised),
        contentAlignment = Alignment.Center
    ) {
        Icon(TileIcons.Note, null, tint = ink.copy(alpha = 0.3f), modifier = Modifier.size(size * 0.45f))
        val gate = com.abn3li.telemusic.ui.library.LocalArtworkGate.current
        if (!art.isNullOrEmpty() && (gate == null || gate.open)) {
            AsyncImage(
                model = art, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                onError = { if (size >= LARGE_TILE && art != song.listArtwork) fullFailed = true }
            )
        }
    }
}

internal object WindowOriginPosition : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset.Zero
}

private val MenuEstimatedHeight = 430.dp

/** From this size up, [SongArtwork] shows the full cover rather than the list thumbnail. */
private val LARGE_TILE = 96.dp

/** The long-press card: song header, then actions. Pops in at the pressed row. */
@Composable
internal fun SongContextMenu(song: SongEntity, actions: LibrarySongActions, anchorTopPx: Float, onDismiss: () -> Unit,
    onFindArtwork: () -> Unit, button: androidx.compose.ui.geometry.Rect? = null) {
    val context = LocalContext.current
    LibraryContextMenu(anchorTopPx, onDismiss, button = button) { maxHeight, onAction ->
        SongContextCard(song, actions, maxHeight, onAction,
            onFindArtwork = onFindArtwork,
            onToast = { AppMessages.show(context, it) })
    }
}

/** Shared anchor and animation so remote items use the same card as library songs. */
@Composable
internal fun LibraryContextMenu(anchorTopPx: Float, onDismiss: () -> Unit, centered: Boolean = false,
    button: androidx.compose.ui.geometry.Rect? = null,
    content: @Composable (maxHeight: Dp, onAction: (() -> Unit) -> Unit) -> Unit) {
    var show by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) { delay(16); show = true }
    fun close(after: () -> Unit = {}) {
        if (closing) return
        closing = true
        show = false
        scope.launch {
            delay(200)
            onDismiss()
            after()
        }
    }

    // The dim over the page fades with the card (drawn only - nothing recomposes). The system
    // bars' own colours sit above it, so they're darkened with it (see AppActivity).
    val dim by animateFloatAsState(if (show) MENU_DIM else 0f,
        androidx.compose.animation.core.tween(if (show) 140 else 160), label = "menuDim")
    DisposableEffect(show) {
        SystemBarsState.menuOpen = show
        onDispose { SystemBarsState.menuOpen = false }
    }
    ContextMenuLayer(onDismissRequest = { close() }) {
      Box(
          Modifier
              .fillMaxSize()
              .drawBehind { drawRect(Color.Black.copy(alpha = dim)) }
              .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() }
      ) {
        BoxWithConstraints(
            Modifier
                .fillMaxSize()
                // Between the status and navigation bars, where the menu's own window used to sit:
                // the card keeps its place against the pressed row and off the gesture bar.
                .windowInsetsPadding(androidx.compose.foundation.layout.WindowInsets.systemBars)
                .then(if (centered) Modifier.windowInsetsPadding(
                    androidx.compose.foundation.layout.WindowInsets.safeDrawing.union(androidx.compose.foundation.layout.WindowInsets.ime)
                ) else Modifier)
        ) {
            val density = LocalDensity.current
            if (button != null && !centered) {
                ButtonAnchoredMenu(button, show, maxHeight, content = { h -> content(h) { action -> close(action) } })
                return@BoxWithConstraints
            }
            val anchorTop = with(density) { anchorTopPx.toDp() }
            val maxTop = maxHeight - MenuEstimatedHeight
            val top = if (maxTop > 16.dp) anchorTop.coerceIn(16.dp, maxTop) else 16.dp
            val spec = spring<Float>(dampingRatio = 0.72f, stiffness = 360f)
            val centeredTop = remember { IntArray(1) { -1 } }
            AnimatedVisibility(
                visible = show,
                // Opacity eases (a bouncy spring overshoots and dips - a flicker); only the scale bounces.
                enter = fadeIn(androidx.compose.animation.core.tween(140)) +
                    scaleIn(if (centered) androidx.compose.animation.core.tween(140) else spec,
                        initialScale = if (centered) 0.96f else 0.82f,
                        transformOrigin = if (centered) TransformOrigin.Center else TransformOrigin(0.5f, 0f)),
                exit = fadeOut(androidx.compose.animation.core.tween(160)) +
                    scaleOut(if (centered) androidx.compose.animation.core.tween(120) else spring(dampingRatio = 0.86f, stiffness = 520f),
                        targetScale = if (centered) 0.98f else 0.88f,
                        transformOrigin = if (centered) TransformOrigin.Center else TransformOrigin(0.5f, 0f)),
                modifier = if (centered) Modifier.fillMaxSize().padding(vertical = 16.dp).layout { measurable, constraints ->
                    // Opens in the middle, then its top stays put: rows that arrive later (the
                    // account's playlists) add to the bottom, so nothing already shown moves.
                    val width = (constraints.maxWidth * 0.72f).toInt()
                    val card = measurable.measure(constraints.copy(minWidth = width, maxWidth = width, minHeight = 0))
                    val room = constraints.maxHeight
                    val pinned = centeredTop[0]
                    val y = if (pinned < 0) (room - card.height) / 2 else pinned.coerceAtMost(room - card.height).coerceAtLeast(0)
                    if (pinned < 0 && card.height > 0) centeredTop[0] = y
                    layout(constraints.maxWidth, room) { card.place((constraints.maxWidth - width) / 2, y) }
                } else Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = top)
                    .fillMaxWidth(0.72f)
            ) {
                val availableHeight = if (centered) maxHeight - 32.dp else maxHeight - top - 16.dp
                content(availableHeight.coerceAtLeast(0.dp)) { action -> close(action) }
            }
        }
      }
    }

}

/** The ••• at the end of a song row; [lit] gives it a soft circle while its menu is open. */
@Composable
internal fun MoreDots(lit: Boolean) {
    Box(
        Modifier.size(30.dp).then(if (lit) Modifier.background(ink.copy(alpha = 0.14f), CircleShape) else Modifier),
        contentAlignment = Alignment.Center
    ) {
        Icon(TileIcons.More, contentDescription = null,
            tint = if (lit) ink else ink.copy(alpha = 0.5f), modifier = Modifier.size(22.dp))
    }
}

/**
 * The song menu opened from a row's ••• button: the card sits at the right edge, just below the
 * button, or just above it when there's no room below. The button is drawn again over the dim so
 * it stays lit while the menu is open. [button] is in window coordinates.
 */
@Composable
private fun androidx.compose.foundation.layout.BoxWithConstraintsScope.ButtonAnchoredMenu(
    button: androidx.compose.ui.geometry.Rect, show: Boolean, maxHeight: Dp,
    content: @Composable (maxHeight: Dp) -> Unit
) {
    val density = LocalDensity.current
    // This box starts below the status bar; the button's place is measured from the window's top.
    val barTop = androidx.compose.foundation.layout.WindowInsets.systemBars.getTop(density)
    val buttonTop = with(density) { (button.top - barTop).toDp() }
    val buttonBottom = with(density) { (button.bottom - barTop).toDp() }
    val gap = 4.dp
    val roomBelow = maxHeight - buttonBottom - gap - 16.dp
    val roomAbove = buttonTop - gap - 16.dp
    val below = roomBelow >= MenuEstimatedHeight || roomBelow >= roomAbove
    val spec = spring<Float>(dampingRatio = 0.72f, stiffness = 360f)
    val origin = TransformOrigin(1f, if (below) 0f else 1f)

    Box(
        Modifier
            .offset { IntOffset(button.left.toInt(), (button.top - barTop).toInt()) }
            .size(with(density) { button.width.toDp() }, with(density) { button.height.toDp() }),
        contentAlignment = Alignment.Center
    ) { if (show) MoreDots(lit = true) }

    AnimatedVisibility(
        visible = show,
        enter = fadeIn(androidx.compose.animation.core.tween(140)) + scaleIn(spec, initialScale = 0.82f, transformOrigin = origin),
        exit = fadeOut(androidx.compose.animation.core.tween(160)) +
            scaleOut(spring(dampingRatio = 0.86f, stiffness = 520f), targetScale = 0.88f, transformOrigin = origin),
        modifier = Modifier
            .align(if (below) Alignment.TopEnd else Alignment.BottomEnd)
            .padding(end = 16.dp)
            .then(if (below) Modifier.padding(top = buttonBottom + gap) else Modifier.padding(bottom = maxHeight - buttonTop + gap))
            .fillMaxWidth(0.72f)
    ) {
        content((if (below) roomBelow else roomAbove).coerceAtLeast(0.dp))
    }
}

/** All song-action surfaces share the context card's exact material and edge treatment. */
@Composable
internal fun Modifier.libraryContextCardSurface(opaque: Boolean = false): Modifier {
    val shape = RoundedCornerShape(18.dp)
    return graphicsLayer { this.shape = shape; clip = true }
        .background(if (opaque) LibraryCardColor.copy(alpha = 1f) else LibraryCardColor)
        .border(0.5.dp, ink.copy(alpha = 0.12f), shape)
}

@Composable
private fun SongContextCard(
    song: SongEntity,
    actions: LibrarySongActions,
    maxHeight: Dp,
    onAction: (() -> Unit) -> Unit,
    onFindArtwork: () -> Unit,
    onToast: (String) -> Unit
) {
    var playlistsOpen by remember { mutableStateOf(false) }
    val isRealLocalImport = song.isLocalImport && song.localFilePath != null
    val album = song.album?.takeIf { it.isNotBlank() }
    val editing = LocalLibraryEditing.current
    val context = LocalContext.current

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            // A hairline edge instead of an elevation shadow, which redrew every frame of the
            // open animation and flashed.
            .libraryContextCardSurface()
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            SongArtwork(song, 44.dp, 6.dp)
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(song.title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    if (album != null) "${song.artist} · $album" else song.artist,
                    color = ink.copy(alpha = 0.55f),
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        CardDivider()
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
            if (editing != null) {
                CardItem("Select", MenuIcons.Select) {
                    // Start the mode change as the context card closes, rather than after a pause.
                    editing.select(song.telegramMessageId)
                    onAction {}
                }
                CardDivider()
            }
            CardItem("Play Next", MenuIcons.PlayNext) {
                onAction { actions.onPlayNext(song); onToast("Playing next") }
            }
            CardDivider()
            CardItem("Add to Playlist", MenuIcons.AddToPlaylist, expandable = true, expanded = playlistsOpen) {
                playlistsOpen = !playlistsOpen
            }
            AnimatedVisibility(playlistsOpen) {
                PlaylistPicker(
                    playlists = actions.playlists,
                    onPick = { playlist ->
                        onAction { actions.onAddToPlaylist(playlist.id, song); onToast("Added to ${playlist.name}") }
                    },
                    onCreate = { name ->
                        onAction { actions.onCreatePlaylistAndAdd(name, song); onToast("Added to $name") }
                    },
                    songs = listOf(song),
                    onAction = onAction
                )
            }
            CardDivider()
            CardItem(
                if (song.isFavorite) "Remove from Favorites" else "Add to Favorites",
                if (song.isFavorite) MenuIcons.StarFilled else MenuIcons.Star
            ) { onAction { actions.onToggleFavorite(song) } }
            if (!isRealLocalImport) {
                CardDivider()
                val downloading = song.telegramMessageId in actions.downloadingIds
                CardItem(
                    when {
                        song.isExplicitDownload -> "Downloaded"
                        downloading -> "Downloading…"
                        else -> "Download"
                    },
                    if (song.isExplicitDownload) MenuIcons.Downloaded else MenuIcons.Download,
                    enabled = !song.isExplicitDownload && !downloading
                ) { onAction { actions.onDownload(song) } }
            }
            if (song.hasShareableFile) {
                CardDivider()
                CardItem("Share Song File", MenuIcons.Share) { onAction { shareSongFile(context, song) } }
            }
            // The song's names and cover, in one page.
            CardDivider()
            CardItem("Edit Info…", MenuIcons.Edit) { onFindArtwork() }
            CardDivider()
            CardItem("Go to Artist", MenuIcons.Artist) { onAction { actions.onGoToArtist(song.artist) } }
            if (album != null) {
                CardDivider()
                CardItem("Go to Album", MenuIcons.Album) { onAction { actions.onGoToAlbum(album) } }
            }
            if (song.isExplicitDownload || isRealLocalImport) {
                CardDivider()
                CardItem("Delete Download", MenuIcons.Trash, destructive = true) { onAction { actions.onRemoveDownload(song) } }
            }
            actions.onRemoveFromCache?.takeIf { !song.isExplicitDownload }?.let { remove ->
                CardDivider()
                CardItem("Remove from Cache", MenuIcons.Trash, destructive = true) { onAction { remove(song) } }
            }
            actions.onRemoveFromPlaylist?.let { remove ->
                CardDivider()
                CardItem("Remove from Playlist", MenuIcons.RemoveFromPlaylist, destructive = true) { onAction { remove(song) } }
            }
            CardDivider()
            CardItem("Remove from Library", MenuIcons.Trash, destructive = true) { onAction { actions.onClearSong(song) } }
        }
    }
}

@Composable
internal fun CardItem(
    label: String,
    icon: ImageVector,
    destructive: Boolean = false,
    enabled: Boolean = true,
    expandable: Boolean = false,
    expanded: Boolean = false,
    onClick: () -> Unit
) {
    val rotation by animateFloatAsState(if (expanded) 90f else 0f, spring(dampingRatio = 0.72f, stiffness = 420f), label = "cardChevron")
    val color = when {
        destructive -> Color(0xFFFF453A)
        !enabled -> ink.copy(alpha = 0.4f)
        else -> ink
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(44.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(start = 16.dp, end = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = color, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (expandable) {
                Spacer(Modifier.width(4.dp))
                Icon(
                    PlayerIcons.ChevronSmall,
                    null,
                    tint = ink.copy(alpha = 0.48f),
                    modifier = Modifier.size(14.dp).graphicsLayer { rotationZ = rotation }
                )
            }
        }
        Icon(icon, contentDescription = label, tint = color.copy(alpha = if (destructive) 1f else 0.74f), modifier = Modifier.size(20.dp))
    }
}

@Composable
internal fun CardDivider() {
    Spacer(Modifier.fillMaxWidth().height(0.5.dp).background(ink.copy(alpha = 0.08f)))
}

internal fun NewPlaylistPlace.youtube(chosen: Boolean): Boolean = when (this) {
    NewPlaylistPlace.ASK -> chosen
    NewPlaylistPlace.YOUTUBE -> true
    NewPlaylistPlace.PHONE -> false
}

internal val PlaylistPrivacy.label: String get() = when (this) {
    PlaylistPrivacy.PRIVATE -> "Only me"
    PlaylistPrivacy.UNLISTED -> "With link"
    PlaylistPrivacy.PUBLIC -> "Everyone"
}

internal val PlaylistPrivacy.note: String get() = when (this) {
    PlaylistPrivacy.PRIVATE -> "In your YouTube account, only you can see it"
    PlaylistPrivacy.UNLISTED -> "In your YouTube account, anyone with the link can see it"
    PlaylistPrivacy.PUBLIC -> "In your YouTube account, everyone can see it"
}

@Composable
internal fun PlaylistPicker(playlists: List<PlaylistEntity>, onPick: (PlaylistEntity) -> Unit, onCreate: (String) -> Unit, standalone: Boolean = false,
    // The songs being added: signed in, they can go to the account's playlists too when every one
    // of them can be on YouTube. [onAction] closes the menu around its choice.
    youtubeIds: List<String> = emptyList(), songs: List<SongEntity> = emptyList(), onAction: (() -> Unit) -> Unit = { it() }) {
    var creating by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    val app = androidx.compose.ui.platform.LocalContext.current.applicationContext as com.abn3li.telemusic.TgMusicApp
    val account by app.youtubeAccount.state.collectAsState()
    val sync by app.settingsStore.sync.collectAsState()
    val forYouTube = youtubeIds.map { PlaylistSong(it) } + songs.mapNotNull { song ->
        val id = song.youtubeVideoId?.takeIf { it.isNotBlank() }
        when {
            id != null -> PlaylistSong(id)
            song.telegramFileId != 0 && sync.telegramPlaylists -> PlaylistSong(null, song)
            else -> null
        }
    }
    val youtube = account.signedIn && sync.playlistsEditable && forYouTube.isNotEmpty() && forYouTube.size == youtubeIds.size + songs.size
    var chosenYouTube by remember { mutableStateOf(true) }
    val toYouTube = youtube && sync.newPlaylists.youtube(chosenYouTube)
    val known by app.youtubeLibrary.playlists.collectAsState()
    val youtubePlaylists = if (youtube) known?.takeIf { it.first == account.sessionId }?.second.orEmpty() else emptyList()
    if (youtube) LaunchedEffect(account.sessionId) { app.youtubeLibrary.refreshPlaylists(forYouTube.firstNotNullOfOrNull { it.videoId }) }
    Column(Modifier.fillMaxWidth().background(if (standalone) Color.Transparent else ink.copy(alpha = 0.04f))) {
        if (creating) {
            Row(
                Modifier.fillMaxWidth().height(if (standalone) 50.dp else 42.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier.weight(1f).height(if (standalone) 36.dp else 30.dp).clip(RoundedCornerShape(8.dp)).background(ink.copy(alpha = 0.08f)).padding(horizontal = 8.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (name.isEmpty()) Text("Playlist name", color = ink.copy(alpha = 0.45f), fontSize = 13.sp)
                    BasicTextField(
                        value = name,
                        onValueChange = { name = it },
                        singleLine = true,
                        textStyle = TextStyle(color = ink, fontSize = 13.sp, fontFamily = appFontFamily),
                        cursorBrush = SolidColor(AppAccent),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Spacer(Modifier.width(8.dp))
                Text(
                    "Create",
                    color = if (name.isNotBlank()) AppAccent else ink.copy(alpha = 0.3f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable(enabled = name.isNotBlank()) {
                        val title = name.trim()
                        if (toYouTube) onAction { app.youtubeLibrary.create(title, forYouTube) } else onCreate(title)
                    }
                )
            }
            if (youtube && sync.newPlaylists == NewPlaylistPlace.ASK) PlaylistPlaceChoice(chosenYouTube, { chosenYouTube = it }, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
        } else {
            Row(
                Modifier.fillMaxWidth().height(if (standalone) 50.dp else 36.dp).clickable { creating = true }.padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("New Playlist…", color = AppAccent, fontSize = if (standalone) 16.sp else 13.sp, modifier = Modifier.weight(1f))
                Icon(TileIcons.Add, null, tint = AppAccent, modifier = Modifier.size(if (standalone) 20.dp else 16.dp))
            }
        }
        if (playlists.isEmpty() && youtubePlaylists.isEmpty() && !creating) {
            if (standalone) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("No playlists yet", color = ink.copy(alpha = 0.5f), fontSize = 13.sp)
                    Text("Your playlists will appear here", color = ink.copy(alpha = 0.38f), fontSize = 11.sp)
                }
            } else {
                Text("No playlists yet", color = ink.copy(alpha = 0.4f), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
            }
        }
        // The phone's playlists come first and the account's below them: the account's list
        // arrives a moment later, and adding it underneath keeps the rows above from moving.
        if (youtube && playlists.isNotEmpty()) PickerGroupLabel("On this phone", standalone)
        playlists.forEach { playlist ->
            PickerRow(playlist.name, standalone) { onPick(playlist) }
        }
        if (youtubePlaylists.isNotEmpty()) {
            PickerGroupLabel("YouTube", standalone)
            youtubePlaylists.forEach { playlist ->
                PickerRow(playlist.title, standalone) { onAction { app.youtubeLibrary.add(playlist, forYouTube) } }
            }
        }
    }
}

@Composable
private fun PickerRow(label: String, standalone: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(if (standalone) 50.dp else 36.dp).clickable(onClick = onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = ink, fontSize = if (standalone) 15.sp else 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun PickerGroupLabel(label: String, standalone: Boolean) {
    Text(label, color = ink.copy(alpha = 0.5f), fontSize = if (standalone) 12.sp else 11.sp, maxLines = 1,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp))
}
