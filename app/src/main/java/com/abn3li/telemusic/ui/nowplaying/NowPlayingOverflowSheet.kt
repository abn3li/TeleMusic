package com.abn3li.telemusic.ui.nowplaying

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.playback.SleepTimer
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.CalmSpinner
import com.abn3li.telemusic.ui.library.InAppSheet
import com.abn3li.telemusic.ui.library.rememberInAppSheetState
import kotlinx.coroutines.launch
import com.abn3li.telemusic.ui.theme.TileIcons

internal val SheetColor = Color(0xFF1C1C1E)
// Every page's height under the grabber: the tallest list (seven lyrics sources) fits it exactly.
internal val PAGE_HEIGHT = 456.dp

// A page's scroll keeps whatever its list can't use of a drag or fling, either way: the sheet would
// take it and slide. The sheet still moves by its grabber and the page's top bar.
private val KeepScroll = object : NestedScrollConnection {
    override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset = available
    override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity = available
}
private val GroupColor = Color.White.copy(alpha = 0.07f)

/** The pages of the menu: the menu itself, and one for each choice that has more to it. */
private enum class MenuPage {
    Menu, Timer, Info, Search, Source, Timing, Path;

    /** Where back goes: the audio's path opens from Song Info, everything else from the menu. */
    val parent get() = if (this == Path) Info else Menu
    val depth get() = when (this) { Menu -> 0; Path -> 2; else -> 1 }
}

/** The small bar at the top of the player's sheets. */
@Composable
internal fun SheetGrabber() {
    Box(
        Modifier.padding(top = 8.dp, bottom = 15.dp).size(width = 36.dp, height = 5.dp)
            .clip(RoundedCornerShape(50)).background(Color.White.copy(alpha = 0.3f))
    )
}

/**
 * The Now Playing "..." menu: the song, three tiles (download, share, sleep timer), then the
 * lyrics rows and Song Info. Every choice with more to it opens as a page slid in within the
 * same sheet, with a back arrow to the menu. Only the user closes it, except to leave for an
 * artist or album page, or once a lyrics search starts. [song] is a snapshot taken when the sheet opened,
 * so the header doesn't change under the user if the track advances while it's open.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun NowPlayingOverflowSheet(
    song: SongEntity,
    viewModel: NowPlayingViewModel,
    isDownloading: Boolean,
    onDismiss: () -> Unit,
    onDownload: () -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as com.abn3li.telemusic.TgMusicApp
    val flac by app.flacUpgradeStore.activeFlac.collectAsState()
    val hasActiveFlac = flac?.songId == song.telegramMessageId.toString()
    val sheetState = rememberInAppSheetState()
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    // The lyrics pages act on the song playing now, which may have moved on since the menu opened.
    val live = viewModel.uiState.collectAsState().value.song ?: song

    // The choice happens at once and the menu slides away meanwhile - waiting for it to finish
    // closing first made every choice feel slow.
    fun closeThen(action: () -> Unit) {
        action()
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }
    var page by remember { mutableStateOf(MenuPage.Menu) }
    val back = { page = MenuPage.Menu }

    InAppSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        // Down under the navigation bar (its rows stay above it); the dim is the player's own -
        // see NowPlayingScreen.
        scrimColor = Color.Transparent,
        containerColor = SheetColor,
        contentColor = Color.White,
        dragHandle = { SheetGrabber() }
    ) {
        // One height for every page, so moving between them never grows or shrinks the sheet.
        // Only as the keyboard comes up over Search does it shrink to what Search shows (the sheet
        // rises above the keyboard, and the fixed height would push the top off screen) - in step
        // with the keyboard, so the top moves smoothly. (Switching at once dropped the whole sheet
        // as the keyboard started, and threw it back up after the keyboard had gone.)
        val searching = page == MenuPage.Search
        val ime = WindowInsets.ime
        val imeFrom = WindowInsets.imeAnimationSource
        val imeTo = WindowInsets.imeAnimationTarget
        val density = LocalDensity.current
        // The keyboard on its way up or up: Search's page then takes only its own height.
        val typing by remember(searching, density) { derivedStateOf { searching && ime.getBottom(density) > 0 } }
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .layout { measurable, constraints ->
                    val fixed = PAGE_HEIGHT.roundToPx().coerceIn(constraints.minHeight, constraints.maxHeight)
                    // How far up the keyboard is, 0 to 1 - read here, so following it only lays
                    // the sheet out again.
                    val from = imeFrom.getBottom(this)
                    val to = imeTo.getBottom(this)
                    val up = when {
                        !searching -> 0f
                        // Up already and only changing size (letters to emoji): it stays up.
                        from > 0 && to > 0 -> 1f
                        from + to > 0 -> (ime.getBottom(this).toFloat() / maxOf(from, to)).coerceIn(0f, 1f)
                        else -> 0f
                    }
                    if (up == 0f) {
                        val placeable = measurable.measure(constraints.copy(minHeight = fixed, maxHeight = fixed))
                        layout(placeable.width, placeable.height) { placeable.place(0, 0) }
                    } else {
                        val placeable = measurable.measure(constraints.copy(minHeight = 0, maxHeight = fixed))
                        val short = minOf(placeable.height + 16.dp.roundToPx(), fixed)
                        val height = (fixed + (short - fixed) * up).toInt().coerceIn(short, fixed)
                        layout(placeable.width, height) { placeable.place(0, 0) }
                    }
                }
                .padding(horizontal = 16.dp)
        ) {
            // On a page, back (the gesture too) returns to where it opened from instead of closing the menu.
            BackHandler(enabled = page != MenuPage.Menu) { page = page.parent }
            AnimatedContent(
                targetState = page,
                transitionSpec = {
                    val forward = targetState.depth > initialState.depth
                    (slideInHorizontally(tween(260)) { if (forward) it else -it / 3 } + fadeIn(tween(200)))
                        .togetherWith(slideOutHorizontally(tween(260)) { if (forward) -it / 3 else it } + fadeOut(tween(160)))
                },
                contentAlignment = Alignment.TopStart,
                modifier = if (typing) Modifier.fillMaxWidth() else Modifier.fillMaxSize(),
                label = "menuPage"
            ) { shown ->
                when (shown) {
                    MenuPage.Menu -> MenuHome(
                        // The same song read again, so a download that finishes shows at once.
                        song = if (live.telegramMessageId == song.telegramMessageId) live else song,
                        viewModel = viewModel,
                        isDownloading = isDownloading,
                        hasActiveFlac = hasActiveFlac,
                        // The menu stays open: the tile shows the download running, then done.
                        onDownload = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onDownload()
                        },
                        onShare = { videoId ->
                            val link = "https://music.youtube.com/watch?v=${android.net.Uri.encode(videoId)}"
                            context.startActivity(android.content.Intent.createChooser(
                                android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                                    .putExtra(android.content.Intent.EXTRA_TEXT, link), song.title))
                        },
                        onOpenArtist = { closeThen { onOpenArtist(song.artist) } },
                        onOpenAlbum = { album -> closeThen { onOpenAlbum(album) } },
                        onPage = { page = it }
                    )
                    MenuPage.Timer -> SleepTimerOptions(onBack = back)
                    MenuPage.Info -> PageColumn("Song Info", null, back, scroll = true) { SongInfoContent(song, onPath = { page = MenuPage.Path }) }
                    MenuPage.Path -> PageColumn("Signal Path", null, { page = MenuPage.Info }, scroll = true) {
                        // Read once when opened; nothing keeps polling playback.
                        SignalPathView(remember { app.audioOutput.signalPath() })
                    }
                    MenuPage.Search -> SearchLyricsPage(live, onBack = back, onSearch = { title, artist ->
                        closeThen { viewModel.fetchLyricsCustom(title, artist) }
                    })
                    MenuPage.Source -> PageColumn("Lyrics Source", null, back, scroll = true) {
                        LyricsSourceContent(viewModel, live)
                    }
                    MenuPage.Timing -> PageColumn("Lyrics Timing", "For “${live.title}”.", back) {
                        LyricsTimingContent(viewModel, live, inSheet = true)
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuHome(
    song: SongEntity,
    viewModel: NowPlayingViewModel,
    isDownloading: Boolean,
    hasActiveFlac: Boolean,
    onDownload: () -> Unit,
    onShare: (String) -> Unit,
    onOpenArtist: () -> Unit,
    onOpenAlbum: (String) -> Unit,
    onPage: (MenuPage) -> Unit
) {
    val app = LocalContext.current.applicationContext as com.abn3li.telemusic.TgMusicApp
    val source by viewModel.lyricsSource.collectAsState()
    LaunchedEffect(song.telegramMessageId) { viewModel.loadLyricsSource() }
    val offset = remember(song.telegramMessageId) { viewModel.lyricsOffsetMs() }
    val timerState by app.sleepTimer.state.collectAsState()

    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(TileIcons.Note, null, tint = Color.White.copy(alpha = 0.35f), modifier = Modifier.size(26.dp))
                if (!song.displayArtwork.isNullOrEmpty()) {
                    AsyncImage(model = song.displayArtwork, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(song.title, fontSize = 17.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                HeaderLink(song.artist, alpha = 0.65f, onClick = onOpenArtist)
                song.album?.takeIf { it.isNotBlank() }?.let { album -> HeaderLink(album, alpha = 0.45f) { onOpenAlbum(album) } }
            }
        }

        Spacer(Modifier.height(20.dp))

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // A real local import is already on the device; a YouTube "Play" stream (local
            // import flag but no file yet) can still be downloaded for real.
            val isRealLocalImport = song.isLocalImport && song.localFilePath != null && !song.isExplicitDownload && !hasActiveFlac
            if (!isRealLocalImport) {
                val downloaded = song.isExplicitDownload && (!hasActiveFlac || song.sourceMime == "audio/flac")
                Tile(
                    icon = if (downloaded) PlayerIcons.Downloaded else PlayerIcons.Download,
                    label = when { downloaded -> "Downloaded"; isDownloading -> "Downloading"; else -> "Download" },
                    lit = downloaded || isDownloading,
                    busy = isDownloading,
                    tag = if (hasActiveFlac && !downloaded) "FLAC" else null,
                    enabled = !downloaded && !isDownloading,
                    onClick = onDownload
                )
            }
            // Only a YouTube song has a link to send; Telegram and local songs have none.
            song.youtubeVideoId?.takeIf { it.isNotBlank() }?.let { videoId ->
                Tile(icon = PlayerIcons.Share, label = "Share", onClick = { onShare(videoId) })
            }
            val timer = timerState
            Tile(
                icon = PlayerIcons.SleepTimer,
                label = when (timer) {
                    is SleepTimer.State.At -> "${app.sleepTimer.minutesLeft()} min"
                    SleepTimer.State.EndOfSong -> "End of song"
                    SleepTimer.State.Off -> "Sleep Timer"
                },
                lit = timer != SleepTimer.State.Off,
                onClick = { onPage(MenuPage.Timer) }
            )
        }

        Spacer(Modifier.height(16.dp))

        Group {
            MenuRow("Search Lyrics", icon = PlayerIcons.Search) { onPage(MenuPage.Search) }
            RowDivider()
            MenuRow("Lyrics Source", value = source.current?.label, chevron = true) { onPage(MenuPage.Source) }
            RowDivider()
            MenuRow(
                "Lyrics Timing",
                value = offset.takeIf { it != 0L }?.let { "%+.1f s".format(java.util.Locale.US, it / 1000f) },
                chevron = true
            ) { onPage(MenuPage.Timing) }
        }
        Spacer(Modifier.height(12.dp))
        Group { MenuRow("Song Info", chevron = true) { onPage(MenuPage.Info) } }
    }
}

/** The artist or album under the title: opens its page, with a small arrow saying so. */
@Composable
private fun HeaderLink(text: String, alpha: Float, onClick: () -> Unit) {
    Row(
        Modifier
            .height(17.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text, fontSize = 13.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = alpha), maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        Icon(PlayerIcons.ChevronSmall, null, tint = Color.White.copy(alpha = alpha * 0.6f), modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun RowScope.Tile(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    lit: Boolean = false,
    busy: Boolean = false,
    tag: String? = null,
    enabled: Boolean = true
) {
    Box(
        Modifier
            .weight(1f)
            .height(76.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(GroupColor)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
                if (busy) CalmSpinner(color = AppAccent, strokeWidth = 2.dp, modifier = Modifier.size(20.dp))
                else Icon(icon, contentDescription = null, tint = if (lit) AppAccent else Color.White, modifier = Modifier.size(24.dp))
            }
            Spacer(Modifier.height(8.dp))
            Text(label, fontSize = 13.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = 0.9f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        tag?.let {
            Text(
                it, fontSize = 9.sp, fontWeight = FontWeight.Bold, color = Color.Black,
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(4.dp)).background(AppAccent)
                    .padding(horizontal = 4.dp, vertical = 1.dp)
            )
        }
    }
}

@Composable
private fun Group(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(GroupColor)) { content() }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(start = 16.dp))
}

/** A menu row: its name, then its current value, then an icon - or an arrow when it opens a page. */
@Composable
private fun MenuRow(
    label: String,
    value: String? = null,
    icon: ImageVector? = null,
    chevron: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).height(52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 17.sp, color = Color.White, maxLines = 1, modifier = Modifier.weight(1f))
        value?.let { Text(it, fontSize = 15.sp, color = Color.White.copy(alpha = 0.5f), maxLines = 1, modifier = Modifier.padding(start = 8.dp)) }
        if (icon != null) Icon(icon, contentDescription = null, tint = Color.White.copy(alpha = 0.85f), modifier = Modifier.padding(start = 8.dp).size(22.dp))
        if (chevron) Icon(PlayerIcons.Chevron, null, tint = Color.White.copy(alpha = 0.3f), modifier = Modifier.padding(start = 4.dp).size(22.dp))
    }
}

/** A page's top: a round back button (none on a sheet of its own), and the title centred. */
@Composable
internal fun MenuPageTop(title: String, subtitle: String?, onBack: (() -> Unit)?) {
    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(36.dp)) {
            if (onBack != null) Box(
                Modifier.size(36.dp).clip(CircleShape).background(Color.White.copy(alpha = 0.1f)).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(PlayerIcons.Back, contentDescription = "Back", tint = Color.White,
                    modifier = Modifier.size(16.dp))
            }
            Text(title, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.align(Alignment.Center))
        }
        subtitle?.let {
            Text(it, fontSize = 13.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = 0.55f), textAlign = TextAlign.Center, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth().padding(top = 4.dp))
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
internal fun PageColumn(title: String, subtitle: String?, onBack: (() -> Unit)?, scroll: Boolean = false, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        MenuPageTop(title, subtitle, onBack)
        Column(
            if (scroll) Modifier.fillMaxWidth().weight(1f).nestedScroll(KeepScroll).verticalScroll(rememberScrollState()).padding(bottom = 16.dp)
            else Modifier.fillMaxWidth()
        ) { content() }
    }
}

/** Search Lyrics: the song's title and artist filled in, ready to change, and one big button. */
@Composable
private fun SearchLyricsPage(song: SongEntity, onBack: () -> Unit, onSearch: (String, String) -> Unit) {
    var title by remember(song.telegramMessageId) { mutableStateOf(song.title) }
    var artist by remember(song.telegramMessageId) { mutableStateOf(song.artist) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val ready = title.isNotBlank()
    Column(Modifier.fillMaxWidth()) {
        MenuPageTop("Search Lyrics", "Type the exact title and artist.", onBack)
        Field("Song title", title, { title = it }, Modifier.focusRequester(focus), ImeAction.Next) {}
        Spacer(Modifier.height(8.dp))
        Field("Artist", artist, { artist = it }, Modifier, ImeAction.Search) { if (ready) onSearch(title, artist) }
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier.fillMaxWidth().height(52.dp).clip(RoundedCornerShape(14.dp))
                .background(AppAccent.copy(alpha = if (ready) 1f else 0.4f))
                .clickable(enabled = ready) { onSearch(title, artist) },
            contentAlignment = Alignment.Center
        ) { Text("Search", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = Color.White) }
        Text("Every lyrics source is searched.", fontSize = 13.sp, color = Color.White.copy(alpha = 0.45f), textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp))
    }
}

@Composable
private fun Field(label: String, value: String, onChange: (String) -> Unit, modifier: Modifier, action: ImeAction, onAction: () -> Unit) {
    Column(Modifier.fillMaxWidth().height(58.dp).clip(RoundedCornerShape(14.dp)).background(GroupColor).padding(start = 16.dp, end = 16.dp, top = 9.dp)) {
        Text(label, fontSize = 12.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = 0.45f))
        BasicTextField(
            value = value,
            onValueChange = onChange,
            singleLine = true,
            textStyle = TextStyle(color = Color.White, fontSize = 17.sp, lineHeight = 24.sp),
            cursorBrush = SolidColor(AppAccent),
            keyboardOptions = KeyboardOptions(imeAction = action),
            keyboardActions = KeyboardActions(onAny = { onAction() }),
            modifier = modifier.fillMaxWidth()
        )
    }
}
