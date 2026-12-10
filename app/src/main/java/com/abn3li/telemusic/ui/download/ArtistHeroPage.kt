package com.abn3li.telemusic.ui.download

import com.abn3li.telemusic.ui.library.pressScale
import androidx.compose.runtime.collectAsState
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.runtime.CompositionLocalProvider
import com.abn3li.telemusic.ui.library.PlayingBarsLayer
import com.abn3li.telemusic.ui.library.LocalPlayingBarsLayer
import com.abn3li.telemusic.ui.library.playingBarsLayer
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import com.abn3li.telemusic.ui.library.LibrarySearchField
import com.abn3li.telemusic.ui.library.LibraryFloatingMenu
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.foundation.layout.ColumnScope
import androidx.activity.compose.BackHandler
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawBehind
import com.abn3li.telemusic.ui.library.drawBarDisc
import androidx.compose.ui.graphics.Brush
import com.abn3li.telemusic.ui.library.atLightness
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import com.abn3li.telemusic.ui.library.fadeBeforeBar
import com.abn3li.telemusic.ui.library.slideUnderBar
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.abn3li.telemusic.data.browse.ArtistPage
import com.abn3li.telemusic.data.browse.BrowseCollection
import com.abn3li.telemusic.data.browse.BrowseKind
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.ui.library.CalmSpinner
import com.abn3li.telemusic.ui.library.SectionHeader
import com.abn3li.telemusic.ui.nowplaying.LocalMiniPlayerInset
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.navigation.FrostedHeaderBackground
import com.abn3li.telemusic.ui.navigation.frostedBackdropSource
import com.abn3li.telemusic.ui.navigation.rememberFrostedBackdrop
import com.abn3li.telemusic.ui.navigation.LocalFrostedDockVisible
import com.abn3li.telemusic.ui.theme.SystemBarsState
import com.abn3li.telemusic.ui.theme.ink
import com.abn3li.telemusic.ui.library.holdPlace
import com.abn3li.telemusic.ui.theme.paper

/**
 * An artist's page: their photo fills the top of the screen (behind the
 * status bar) and melts into the theme's page colour, with the big name and Shuffle / Play /
 * All songs over it; then the latest release, Top songs and YouTube's shelves. The photo drifts
 * slower than the page as it scrolls, and the top bar fills in once the name has gone.
 */
@Composable
internal fun ArtistHeroPage(
    artist: ArtistPage,
    browseId: String,
    state: BrowseCollectionUiState,
    onBack: () -> Unit,
    onOpenCollection: (BrowseCollection) -> Unit,
    onPlay: (List<BrowseTrack>, Int, Boolean) -> Unit,
    onPlayNext: (BrowseTrack) -> Unit,
    onDownload: (BrowseTrack) -> Unit,
    libraryViewModel: com.abn3li.telemusic.ui.library.LibraryViewModel? = null,
    libraryCallbacks: com.abn3li.telemusic.ui.library.LibraryCallbacks? = null,
    onKept: (List<com.abn3li.telemusic.data.local.SongEntity>) -> Unit = {},
    tintHint: List<String>? = null
) {
    val context = LocalContext.current
    val songs = artist.topSongs
    // The artist's songs kept in the app (Telegram, downloaded, from the phone), read only here.
    val kept by androidx.compose.runtime.remember(artist.name) {
        (context.applicationContext as com.abn3li.telemusic.TgMusicApp).musicRepository
            .observeSongsByArtist(artist.name, com.abn3li.telemusic.repository.SortField.TITLE, true)
    }.collectAsState(initial = emptyList())
    // The artist's songs you have are marked in Top Songs (and play from your copy).
    androidx.compose.runtime.LaunchedEffect(kept, songs) { if (kept.isNotEmpty() && songs.isNotEmpty()) onKept(kept) }
    val keptActions = if (libraryViewModel != null && libraryCallbacks != null)
        com.abn3li.telemusic.ui.library.rememberLibrarySongActions(libraryViewModel, libraryCallbacks.onPlayNext,
            libraryCallbacks.onOpenArtist, libraryCallbacks.onOpenAlbum) else null
    val allSongs = artist.allSongsBrowseId?.let { id ->
        { onOpenCollection(BrowseCollection(id, artist.allSongsParams, "${artist.name}: Songs", null, null, BrowseKind.PLAYLIST)) }
    }
    val latest = remember(artist.shelves) { latestRelease(artist) }
    ArtistHeroLayout(
        name = artist.name,
        photoUrl = artist.thumbnailUrl,
        listeners = artist.subtitle?.replace("monthly audience", "monthly listeners"),
        tintHint = tintHint,
        canPlay = songs.isNotEmpty(),
        onShuffle = { onPlay(songs, songs.indices.random(), true) },
        onPlay = { onPlay(songs, 0, false) },
        onAllSongs = allSongs,
        onBack = onBack,
        searchHint = "Search in ${artist.name}",
        menu = { close ->
            val channel = artist.channelId ?: browseId
            val onAccount = com.abn3li.telemusic.ui.library.AccountLibrary.artists(context).collectAsState().value
                .any { it.browseId == channel || it.title.equals(artist.name, true) }
            val followed = onAccount || com.abn3li.telemusic.ui.library.LibraryFollows.artists(context).collectAsState().value
                .any { it.name.equals(artist.name, true) }
            com.abn3li.telemusic.ui.library.LibraryMenuItem(if (followed) "Unfollow" else "Follow",
                if (followed) Icons.Rounded.PersonRemove else Icons.Rounded.PersonAdd) {
                // The profile photo when it's known (the one this page shows), else the page's own until it's found.
                val photo = tintHint?.firstOrNull { it.contains("googleusercontent.com") } ?: artist.thumbnailUrl
                com.abn3li.telemusic.ui.library.LibraryFollows.setFollowed(context, artist.name, !followed, channel, photo)
                com.abn3li.telemusic.ui.library.AccountLibrary.sendArtist(context.applicationContext as com.abn3li.telemusic.TgMusicApp, artist.name, channel, !followed)
                // The page's own photo is a wide banner; the Library shows the profile photo.
                if (!followed) com.abn3li.telemusic.ui.library.AccountLibrary.findPhoto(context.applicationContext as com.abn3li.telemusic.TgMusicApp, artist.name, channel)
                close()
            }
            // In the menu, not the bar: beside the title it ran into the name.
            com.abn3li.telemusic.ui.library.LibraryMenuDivider()
            com.abn3li.telemusic.ui.library.LibraryMenuItem("Share", Icons.Rounded.Share) {
                close()
                val link = "https://music.youtube.com/channel/$channel"
                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link)
                runCatching { context.startActivity(Intent.createChooser(send, artist.name)) }
            }
        }
    ) { searching, query ->
        if (searching) {
            val found = if (query.isBlank()) songs else songs.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
            if (found.isEmpty() && query.isNotBlank()) item("no_results") { NoResults() }
            trackRows(found, state, onPlay, onPlayNext, onDownload)
            return@ArtistHeroLayout
        }
        if (latest != null) {
            item("latest") { LatestReleaseCard(latest) { onOpenCollection(latest) } }
        }
        // Then your own songs.
        if (kept.isNotEmpty() && keptActions != null && libraryCallbacks != null) {
            val keptIds = kept.map { it.telegramMessageId }
            item("library_header") {
                SectionHeader("In Your Library", { libraryCallbacks.onOpenArtistSongs(artist.name) })
            }
            kept.take(5).forEachIndexed { index, song ->
                item("library_${song.telegramMessageId}") {
                    androidx.compose.runtime.CompositionLocalProvider(com.abn3li.telemusic.ui.library.LocalSongSourceMark provides { s -> listOf(com.abn3li.telemusic.ui.library.songSourceMark(s)) }) {
                        com.abn3li.telemusic.ui.library.LibrarySongRow(
                        song = song, actions = keptActions,
                        onClick = { libraryCallbacks.onPlay(keptIds, index) },
                        subtitle = when {
                            song.telegramFileId != 0 -> "Telegram"
                            song.isLocalImport -> "On this phone"
                            song.isExplicitDownload -> "Downloaded"
                            else -> "In your library"
                        },
                        horizontalPadding = 18.dp, showDownloadMark = false, likeTrackRows = true
                    )
                    }
                    if (index < minOf(kept.size, 5) - 1) com.abn3li.telemusic.ui.library.LibraryDivider(start = 88.dp)
                }
            }
        }
        if (songs.isNotEmpty()) {
            item("songs_header") { SectionHeader("Top Songs", allSongs) }
        }
        trackRows(songs.take(5), state, onPlay, onPlayNext, onDownload)
        artist.shelves.forEachIndexed { index, shelf ->
            item("shelf_title_$index") { SectionHeader(if (shelf.title.equals("Featured on", true)) "Appears On" else shelf.title, null) }
            item("shelf_$index") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(shelf.items, key = { it.browseId }) { card -> CollectionCard(card) { onOpenCollection(card) } }
                }
            }
        }
    }
}

/**
 * The artist page's frame, shared by YouTube artists and the library's own: the photo under the
 * status bar fading into the page, the big name, Shuffle / Play / All songs, then [body]; the top
 * bar (Back, and Share / Search / [menu] when given) fills in once the name has scrolled away.
 * Search (when [searchHint] is set) swaps the photo for a search field; [body] gets the query.
 */
@Composable
internal fun ArtistHeroLayout(
    name: String,
    photoUrl: String?,
    canPlay: Boolean,
    onShuffle: () -> Unit,
    onPlay: () -> Unit,
    onAllSongs: (() -> Unit)?,
    onBack: () -> Unit,
    onShare: (() -> Unit)? = null,
    // False while the page is still loading: no stand-in picture before the real one.
    loaded: Boolean = true,
    // An album / playlist page: its cover, a line under the title (the artist - tappable when
    // [onSubtitleClick]) and a [detail] line, a wide Play, and [trailing] in place of All songs.
    placeholder: ImageVector = Icons.Rounded.Person,
    subtitle: String? = null,
    // An artist's monthly listeners, under the name.
    listeners: String? = null,
    onSubtitleClick: (() -> Unit)? = null,
    detail: String? = null,
    pillPlay: Boolean = false,
    trailing: (@Composable () -> Unit)? = null,
    searchHint: String? = null,
    // Search as the round button beside Play, in place of [trailing] and of the top bar's.
    searchBesidePlay: Boolean = false,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    // The artwork to colour the page from when it was opened from a Library tile (see
    // ArtworkTints.hint): known at once, so the page never starts black.
    tintHint: List<String>? = null,
    // The artwork to colour the page from until [photoUrl] is known; never shown as the picture.
    tintFallback: List<String> = emptyList(),
    // A playlist: the photo as a square cover in the middle of the coloured page, the title under it.
    coverHero: Boolean = false,
    body: LazyListScope.(searching: Boolean, query: String) -> Unit
) {
// Whether the tile's picture failed to load: then the page shows, and takes its colour from, its own.
val tileFailedState = remember { mutableStateOf(false) }
com.abn3li.telemusic.ui.library.ArtworkTintedPage(
    // The page takes its colour from the picture it shows, not from one it doesn't. For the tile's
    // picture, its colour comes from the tile's own small copy, already on the phone, so the page
    // is coloured from its first frame instead of flashing dark while the big one downloads.
    listOfNotNull(tilePicture(tintHint, coverHero || !(pillPlay || subtitle != null))?.takeIf { !tileFailedState.value }
        ?.let { tintHint?.firstOrNull { url -> url.contains("googleusercontent.com") } } ?: photoUrl?.takeIf { it.isNotEmpty() }),
    fallback = tintHint.orEmpty().ifEmpty { tintFallback }
) { tinted ->
    val scope = rememberCoroutineScope()
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    val query by produceState(searchText, searchText) {
        if (searchText.isNotBlank()) delay(150)
        value = searchText
    }
    val density = LocalDensity.current
    // The status bar goes see-through over this page: light icons over the photo, the theme's
    // own once the bar has filled in.
    val heroToken = remember { Any() }
    DisposableEffect(Unit) {
        SystemBarsState.heroPages++
        onDispose {
            SystemBarsState.heroPages--
            SystemBarsState.heroesOverPhoto.remove(heroToken)
        }
    }
    val tint = paper
    val pageInk = ink

    val statusBar = heroTopInset()
    val backdrop = rememberFrostedBackdrop()
    val captureForDock = LocalFrostedDockVisible.current
    val heroHeight = (LocalConfiguration.current.screenHeightDp.dp * 0.6f).coerceIn(380.dp, 560.dp) + statusBar
    val fixedHeroPx = with(density) { heroHeight.toPx() }
    // A cover hero is as tall as what it holds: measured once it's laid out.
    var heroPx by remember(fixedHeroPx) { mutableFloatStateOf(fixedHeroPx) }
    val coverSize = (LocalConfiguration.current.screenWidthDp.dp * 0.75f).coerceIn(200.dp, 320.dp)
    // A coloured playlist page fades from a lighter shade of its colour at the top to a deeper one below.
    val fadeTop = remember(tint, coverHero, tinted) { if (coverHero && tinted) tint.atLightness { (it + 0.14f).coerceAtMost(0.44f) } else tint }
    val fadeBottom = remember(tint, coverHero, tinted) { if (coverHero && tinted) tint.atLightness { it * 0.55f } else tint }
    val listState = rememberLazyListState()
    // Where the list was when the page was left, if it's being come back to.
    val place = remember { listState.firstVisibleItemIndex }
    val collapse by remember(searching) {
        derivedStateOf {
            when {
                searching -> 1f
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> ((listState.firstVisibleItemScrollOffset - heroPx * 0.55f) / (heroPx * 0.2f)).coerceIn(0f, 1f)
            }
        }
    }
    val showFrostedHeader by remember(searching) { derivedStateOf { collapse > 0f } }
    // Where the top bar ends on screen: the big title and buttons fade out before they reach it.
    val barBottom = remember { mutableFloatStateOf(0f) }
    val closeSearch = {
        searchText = ""
        searching = false
        scope.launch { listState.scrollToItem(0) }
        Unit
    }
    if (searching) BackHandler { closeSearch() }
    // Flips only when the bar fills in or clears - not every scrolled frame. Restarts with the
    // current collapse (it's rebuilt when search opens or closes).
    // A page coloured from its artwork keeps light status-bar icons: the bar stays on that colour.
    LaunchedEffect(searching, tinted) { snapshotFlow { collapse < 1f || tinted }.collect { over ->
        if (!over) SystemBarsState.heroesOverPhoto.remove(heroToken)
        else if (heroToken !in SystemBarsState.heroesOverPhoto) SystemBarsState.heroesOverPhoto.add(heroToken)
    } }

    // Reaches up under the status bar: the pages sit below it, this one draws behind it.
    Box(
        Modifier
            .fillMaxSize()
            .layout { measurable, constraints ->
                val extra = statusBar.roundToPx()
                val placeable = measurable.measure(
                    constraints.copy(minHeight = constraints.minHeight + extra, maxHeight = constraints.maxHeight + extra)
                )
                layout(placeable.width, constraints.maxHeight) { placeable.place(0, -extra) }
            }
            .then(if (coverHero && tinted) Modifier.background(Brush.verticalGradient(listOf(tint, fadeBottom))) else Modifier.background(tint))
    ) {
        val barsLayer = remember { PlayingBarsLayer() }
        val entrance = com.abn3li.telemusic.ui.library.rememberRowEntrance()
        CompositionLocalProvider(LocalPlayingBarsLayer provides barsLayer, com.abn3li.telemusic.ui.library.LocalRowEntrance provides entrance) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().playingBarsLayer(barsLayer).then(
            if ((captureForDock || showFrostedHeader) && !SystemBarsState.playerOpen) Modifier.frostedBackdropSource(backdrop, tint) else Modifier
        )) {
            if (searching) item("search") {
                Box(Modifier.fillMaxWidth().padding(top = 64.dp + statusBar)) {
                    LibrarySearchField(searchText, searchHint.orEmpty(), { searchText = it })
                }
            } else item("hero") {
                Box(Modifier.fillMaxWidth().then(
                    if (coverHero) Modifier.onSizeChanged { if (heroPx != it.height.toFloat()) heroPx = it.height.toFloat() }
                    else Modifier.height(heroHeight)
                ).clipToBounds()) {
                    if (coverHero) Box(
                        // A little light from above, as if the cover glowed onto the page.
                        Modifier.matchParentSize().background(
                            if (tinted) Brush.verticalGradient(0f to fadeTop, 1f to tint)
                            else Brush.verticalGradient(0f to Color.White.copy(alpha = 0.07f), 0.7f to Color.Transparent)
                        )
                    ) else {
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            // Slower than the page: the photo lags behind as it scrolls away.
                            translationY = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset * 0.45f else 0f
                        }
                    ) {
                        // An artist: the profile photo of the tile it was opened from, asked for at full
                        // size. It's square with the face in the middle, where the page's own photo is
                        // a wide banner that the tall space cuts down to a blurry slice. Known before
                        // the page loads, so it shows at once and never changes. Without one (opened
                        // from a song's artist name), the page's own photo.
                        val artistHero = !(pillPlay || subtitle != null)
                        val profilePhoto = remember { tilePicture(tintHint, artistHero) }
                        var profileFailed by tileFailedState
                        val heroPhoto = profilePhoto?.takeIf { !profileFailed } ?: photoUrl?.takeIf { it.isNotEmpty() }
                        if (heroPhoto == null) {
                            if (loaded) Icon(placeholder, null, tint = pageInk.copy(alpha = 0.25f), modifier = Modifier.size(140.dp).align(Alignment.Center))
                        } else if (com.abn3li.telemusic.ui.library.LocalPictureReady.current) {
                            AsyncImage(model = com.abn3li.telemusic.ui.library.fadingPicture(heroPhoto, tileStandIn(tintHint)), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                onError = { if (heroPhoto == profilePhoto) profileFailed = true })
                        }
                    }
                    // Only where the fades show: a shade under the status bar and the fade into the
                    // page. (One full-size overlay also painted the clear middle every frame.)
                    Box(
                        Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.18f).background(
                            Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent))
                        )
                    )
                    Box(
                        // Deep enough under the title and buttons that white text reads on any artwork.
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f).background(
                            Brush.verticalGradient(0f to Color.Transparent, 0.32f to tint.copy(alpha = 0.45f),
                                0.6f to tint.copy(alpha = 0.86f), 1f to tint)
                        )
                    )
                    }
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        if (coverHero) {
                            Spacer(Modifier.height(statusBar + 58.dp))
                            Box(
                                Modifier.size(coverSize).slideUnderBar(barBottom, 18.dp, RoundedCornerShape(12.dp))
                                    .background(com.abn3li.telemusic.ui.theme.LocalPalette.current.raised),
                                contentAlignment = Alignment.Center
                            ) {
                                // The tile it was opened from, asked for at full size: the cover starts loading
                                // sharp at once, before the page, and stays (no small picture swapped for a big one).
                                val firstCover = remember { tilePicture(tintHint, true) }
                                var firstFailed by tileFailedState
                                val coverUrl = firstCover?.takeIf { !firstFailed } ?: photoUrl?.takeIf { it.isNotEmpty() }
                                if (coverUrl == null) {
                                    if (loaded) Icon(placeholder, null, tint = pageInk.copy(alpha = 0.25f), modifier = Modifier.size(84.dp))
                                } else if (com.abn3li.telemusic.ui.library.LocalPictureReady.current) {
                                    AsyncImage(model = com.abn3li.telemusic.ui.library.fadingPicture(coverUrl, tileStandIn(tintHint)), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                                        onError = { if (coverUrl == firstCover) firstFailed = true })
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                        }
                        if (pillPlay || subtitle != null) {
                        val nameSize = if (coverHero) (if (name.length <= 18) 30 else if (name.length <= 32) 26 else 22) else when {
                            name.length <= 6 -> 64
                            name.length <= 10 -> 54
                            name.length <= 15 -> 44
                            name.length <= 28 -> 36
                            else -> 30
                        }
                        Text(
                            name,
                            color = pageInk,
                            fontSize = nameSize.sp,
                            lineHeight = (if (coverHero) nameSize + 4f else nameSize * 1.02f).sp,
                            letterSpacing = (if (coverHero) -0.6 else -1.2).sp,
                            fontWeight = if (coverHero) FontWeight.Bold else FontWeight.Black,
                            textAlign = TextAlign.Center,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fadeBeforeBar(barBottom)
                        )
                        if (subtitle != null) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                subtitle,
                                color = pageInk,
                                fontSize = 17.sp,
                                fontWeight = FontWeight.SemiBold,
                                textAlign = TextAlign.Center,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fadeBeforeBar(barBottom).then(if (onSubtitleClick != null) Modifier.clickable(onClick = onSubtitleClick) else Modifier)
                            )
                        }
                        // A playlist's line keeps its place while it loads, so the buttons don't jump down when it arrives.
                        if (!detail.isNullOrBlank() || coverHero) {
                            Spacer(Modifier.height(4.dp))
                            Text(detail.orEmpty(), color = pageInk.copy(alpha = 0.6f), fontSize = 15.sp, textAlign = TextAlign.Center, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fadeBeforeBar(barBottom))
                        }
                        Spacer(Modifier.height(24.dp))
                        Row(Modifier.fadeBeforeBar(barBottom), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (pillPlay) 16.dp else 24.dp)) {
                            RoundGlassButton(Icons.Rounded.Shuffle, "Shuffle", enabled = canPlay, onClick = onShuffle)
                            val haptics = LocalHapticFeedback.current
                            val playPress = remember { MutableInteractionSource() }
                            Box(
                                Modifier
                                    .pressScale(playPress)
                                    .alpha(if (canPlay) 1f else 0.5f)
                                    .then(if (pillPlay) Modifier.width(168.dp).height(56.dp) else Modifier.size(76.dp))
                                    .clip(CircleShape)
                                    .background(pageInk)
                                    .clickable(interactionSource = playPress, indication = androidx.compose.foundation.LocalIndication.current, enabled = canPlay) {
                                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onPlay()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                if (pillPlay) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Rounded.PlayArrow, null, tint = tint, modifier = Modifier.size(32.dp))
                                        Spacer(Modifier.width(8.dp))
                                        Text("Play", color = tint, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                    }
                                } else {
                                    Icon(Icons.Rounded.PlayArrow, "Play", tint = tint, modifier = Modifier.size(46.dp))
                                }
                            }
                            if (searchBesidePlay && searchHint != null) RoundGlassButton(Icons.Rounded.Search, "Search", enabled = true) {
                                searching = true
                                scope.launch { listState.scrollToItem(0) }
                            }
                            else if (trailing != null) trailing()
                            else RoundGlassButton(Icons.AutoMirrored.Rounded.QueueMusic, "All songs", enabled = onAllSongs != null) {
                                onAllSongs?.invoke()
                            }
                        }
                        } else {
                            // An artist: the name on the photo at the left, Play
                            // beside it, then Shuffle and All Songs as glass pills.
                            val nameSize = when {
                                name.length <= 10 -> 46
                                name.length <= 16 -> 40
                                name.length <= 26 -> 34
                                else -> 28
                            }
                            Row(Modifier.fillMaxWidth().fadeBeforeBar(barBottom), verticalAlignment = Alignment.Bottom) {
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        name,
                                        color = pageInk,
                                        fontSize = nameSize.sp,
                                        lineHeight = (nameSize * 1.04f).sp,
                                        letterSpacing = (-1.2).sp,
                                        fontWeight = FontWeight.Black,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    if (!listeners.isNullOrBlank()) {
                                        Spacer(Modifier.height(4.dp))
                                        Text(listeners, color = pageInk.copy(alpha = 0.7f), fontSize = 13.sp, lineHeight = 16.sp,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Spacer(Modifier.width(16.dp))
                                val haptics = LocalHapticFeedback.current
                                val playPress = remember { MutableInteractionSource() }
                                Box(
                                    Modifier
                                        .pressScale(playPress)
                                        .alpha(if (canPlay) 1f else 0.5f)
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(pageInk)
                                        .clickable(interactionSource = playPress, indication = androidx.compose.foundation.LocalIndication.current, enabled = canPlay) {
                                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            onPlay()
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, "Play", tint = tint, modifier = Modifier.size(34.dp))
                                }
                            }
                            Spacer(Modifier.height(16.dp))
                            Row(Modifier.fillMaxWidth().fadeBeforeBar(barBottom), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                GlassPill(Icons.Rounded.Shuffle, "Shuffle", enabled = canPlay, modifier = Modifier.weight(1f), onClick = onShuffle)
                                GlassPill(Icons.AutoMirrored.Rounded.QueueMusic, "All Songs", enabled = onAllSongs != null, modifier = Modifier.weight(1f)) {
                                    onAllSongs?.invoke()
                                }
                            }
                        }
                    }
                }
            }
            if (!loaded) holdPlace(place)
            body(searching, query)
            item("bottom_inset") { Spacer(Modifier.height(LocalMiniPlayerInset.current + 24.dp)) }
        }
        }

        // The material fades in over the scrolling page while controls stay sharp.
        Box(Modifier.fillMaxWidth().onGloballyPositioned { barBottom.floatValue = it.positionInRoot().y + it.size.height }) {
            FrostedHeaderBackground(backdrop) { collapse }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = statusBar)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(
                    name,
                    color = pageInk,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.align(Alignment.Center).padding(horizontal = 60.dp).graphicsLayer { alpha = ((collapse - 0.7f) / 0.3f).coerceIn(0f, 1f) }
                )
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    BarButton(Icons.AutoMirrored.Rounded.ArrowBackIos, "Back", { collapse }, iconStart = 5.dp, onClick = if (searching) closeSearch else onBack)
                    Spacer(Modifier.weight(1f))
                    if (!searching) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (onShare != null) BarButton(Icons.Rounded.Share, "Share", { collapse }, onClick = onShare)
                        if (searchHint != null && !searchBesidePlay) BarButton(Icons.Rounded.Search, "Search", { collapse }) {
                            searching = true
                            scope.launch { listState.scrollToItem(0) }
                        }
                        if (menu != null) {
                            var menuOpen by remember { mutableStateOf(false) }
                            Box {
                                BarButton(Icons.Rounded.MoreHoriz, "More", { collapse }) { menuOpen = true }
                                LibraryFloatingMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                                    menu { menuOpen = false }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

/** The newest of the artist's first album and first single, when YouTube gives their years. */
private fun latestRelease(artist: ArtistPage): BrowseCollection? {
    fun yearOf(item: BrowseCollection) = item.subtitle?.let { Regex("""\b(19|20)\d{2}\b""").find(it)?.value?.toInt() }
    return artist.shelves
        .filter { it.title.contains("Album", true) || it.title.contains("Single", true) }
        .mapNotNull { shelf -> shelf.items.firstOrNull()?.let { item -> yearOf(item)?.let { item to it } } }
        .maxByOrNull { it.second }?.first
}

@Composable
private fun LatestReleaseCard(item: BrowseCollection, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(horizontal = 16.dp)
            .padding(top = 8.dp)
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(LocalPalette.current.field)
            .youtubeCollectionActions(item, onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Thumbnail(item.thumbnailUrl, Modifier.size(92.dp), corner = 12, requestPx = 300)
        Column(Modifier.padding(start = 16.dp)) {
            Text("LATEST RELEASE", color = ink.copy(alpha = 0.55f), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)
            Spacer(Modifier.height(4.dp))
            Text(item.title, color = ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.subtitle?.let {
                Text(it, color = ink.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** A wide glass button with a word: the artist page's Shuffle and All Songs. */
@Composable
internal fun GlassPill(icon: ImageVector, label: String, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val pillInk = ink
    val interaction = remember { MutableInteractionSource() }
    Row(
        modifier
            .pressScale(interaction)
            .alpha(if (enabled) 1f else 0.5f)
            .height(46.dp)
            .clip(CircleShape)
            .background(pillInk.copy(alpha = 0.14f))
            .then(Modifier.border(0.5.dp, pillInk.copy(alpha = 0.2f), CircleShape))
            .clickable(interactionSource = interaction, indication = androidx.compose.foundation.LocalIndication.current, enabled = enabled, onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, null, tint = pillInk, modifier = Modifier.size(19.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = pillInk, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Shuffle / All songs beside Play: a soft disc. */
@Composable
internal fun RoundGlassButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    // A spinner in place of the icon while its work runs; [done]: not tappable, but not dimmed.
    loading: Boolean = false,
    done: Boolean = false,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(interaction)
            .alpha(if (enabled || loading || done) 1f else 0.4f)
            .size(54.dp)
            .clip(CircleShape)
            .background(ink.copy(alpha = 0.1f))
            .clickable(enabled = enabled && !loading && !done, interactionSource = interaction, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        if (loading) CalmSpinner(color = ink, strokeWidth = 2.dp, modifier = Modifier.size(22.dp))
        else Icon(icon, description, tint = ink, modifier = Modifier.size(26.dp))
    }
}

/** A top-bar disc: dark over the photo, a light veil once the bar has its colour. */
@Composable
private fun BarButton(
    icon: ImageVector,
    description: String,
    collapse: () -> Float,
    modifier: Modifier = Modifier,
    iconStart: androidx.compose.ui.unit.Dp = 0.dp,
    onClick: () -> Unit
) {
    val barInk = ink
    Box(
        modifier
            .size(38.dp)
            .clip(CircleShape)
            .drawBehind { drawBarDisc(collapse(), barInk) }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        // White over the photo, the theme's ink once the bar is filled.
        val glyph by remember(barInk) { derivedStateOf { if (collapse() < 0.5f) Color.White else barInk } }
        Icon(icon, description, tint = glyph, modifier = Modifier.padding(start = iconStart).size(19.dp))
    }
}

/** How far a page reaches up behind the top system bars: the same gap the pages keep below them
 * (see NavGraph) - the status bar, or the camera cutout where that is taller. */
@Composable
internal fun heroTopInset(): Dp =
    WindowInsets.statusBars.union(WindowInsets.displayCutout).only(WindowInsetsSides.Top).asPaddingValues().calculateTopPadding()

/** An in-page search that matched nothing. */
@Composable
internal fun NoResults() {
    Text("No results", color = ink.copy(alpha = 0.55f), fontSize = 15.sp, modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp))
}


/** The picture of the tile a page was opened from, asked for at full size, when the page shows it
 * ([uses]: a cover page, or an artist's photo) - the one its picture and its colour both come from. */
/** The tile's own picture link, as the tile loaded it (in memory while its page opens). */
private fun tileStandIn(tintHint: List<String>?): String? = tintHint?.firstOrNull { it.isNotEmpty() }

private fun tilePicture(tintHint: List<String>?, uses: Boolean): String? =
    if (!uses) null
    else tintHint?.firstOrNull { it.contains("googleusercontent.com") }
        ?.let { com.abn3li.telemusic.data.browse.googleArtworkAtSize(it, com.abn3li.telemusic.data.browse.FULL_ARTWORK_SIZE) }
