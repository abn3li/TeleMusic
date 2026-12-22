package com.abn3li.telemusic.ui.search
import com.abn3li.telemusic.ui.theme.appFontFamily
import com.abn3li.telemusic.ui.library.PinnedAccountSize
import com.abn3li.telemusic.ui.library.LibraryHeaderButton
import com.abn3li.telemusic.ui.library.AccountBadge
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.CompositionLocalProvider
import com.abn3li.telemusic.ui.library.PlayingBarsLayer
import com.abn3li.telemusic.ui.library.LocalPlayingBarsLayer
import com.abn3li.telemusic.ui.library.playingBarsLayer
import com.abn3li.telemusic.ui.library.LocalCollectionPlayback
import com.abn3li.telemusic.ui.download.youtubeTrackActions
import com.abn3li.telemusic.ui.download.youtubeCollectionActions

import com.abn3li.telemusic.ui.download.DownloadAnywayPrompt
import com.abn3li.telemusic.ui.library.extendBehindStatusBar
import com.abn3li.telemusic.ui.library.frostedHeaderTopInset
import com.abn3li.telemusic.ui.navigation.FrostedBackdrop
import com.abn3li.telemusic.ui.navigation.frostedBackdropSource
import com.abn3li.telemusic.ui.navigation.frostedSurface
import com.abn3li.telemusic.ui.navigation.rememberFrostedBackdrop
import com.abn3li.telemusic.ui.theme.SystemBarsState
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.unit.Dp
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import androidx.compose.runtime.saveable.rememberSaveable
import com.abn3li.telemusic.data.browse.BrowseTrack
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.BrowseCollection
import com.abn3li.telemusic.data.browse.BrowseKind
import com.abn3li.telemusic.data.download.YtDlpSearchResult
import com.abn3li.telemusic.data.local.AlbumSummary
import com.abn3li.telemusic.data.local.ArtistSummary
import com.abn3li.telemusic.data.local.ImportedPlaylistEntity
import com.abn3li.telemusic.data.local.PlaylistSummary
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.ui.download.CenteredMessage
import com.abn3li.telemusic.ui.download.CenteredSpinner
import com.abn3li.telemusic.ui.download.CollectionCard
import com.abn3li.telemusic.ui.download.DiscoveryViewModel
import com.abn3li.telemusic.ui.download.ImportPlaylistPrompt
import com.abn3li.telemusic.ui.download.Thumbnail
import com.abn3li.telemusic.ui.download.YouTubeDownloadUiState
import com.abn3li.telemusic.ui.download.YouTubeDownloadViewModel
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.ArtistAvatar
import com.abn3li.telemusic.ui.library.CoverTile
import com.abn3li.telemusic.ui.library.DestructiveRed
import com.abn3li.telemusic.ui.library.GroupLabelColor
import com.abn3li.telemusic.ui.library.LargeTitleList
import com.abn3li.telemusic.ui.library.LibraryCallbacks
import com.abn3li.telemusic.ui.library.LibraryFieldColor
import com.abn3li.telemusic.ui.library.LibrarySongActions
import com.abn3li.telemusic.ui.library.LibrarySongRow
import com.abn3li.telemusic.ui.library.LibraryViewModel
import com.abn3li.telemusic.ui.library.rememberLibrarySongActions
import com.abn3li.telemusic.ui.nowplaying.LocalMiniPlayerInset
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.abn3li.telemusic.ui.message.AppMessages
import com.abn3li.telemusic.ui.theme.MenuIcons
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.theme.SmallIcons
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons
import com.abn3li.telemusic.ui.library.pressIn
import com.abn3li.telemusic.ui.download.TrackResultRow
import com.abn3li.telemusic.ui.library.FilterChip
import com.abn3li.telemusic.ui.library.FilterRow
import com.abn3li.telemusic.ui.library.LocalKeptSongs
import com.abn3li.telemusic.ui.library.SectionHeader
import com.abn3li.telemusic.ui.library.SkeletonBlock
import com.abn3li.telemusic.ui.library.SkeletonSongRows
import com.abn3li.telemusic.ui.library.SongArtwork
import com.abn3li.telemusic.ui.library.sayNotKept
import com.abn3li.telemusic.ui.theme.secondInk
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.withFrameNanos
import com.abn3li.telemusic.ui.library.SkeletonGroup

private const val YOUTUBE_SEARCH_DELAY_MS = 700L
// The steps new results come in by: the best match, two songs, the rest of the songs, the shelves.
private const val RESULT_STEPS = 3
private const val SEARCH_SHELF_PREVIEW_LIMIT = 7
private val ResultsHeaderHeight = 112.dp
// The filter buttons under the switch, and the space over them.
private val FiltersHeight = 48.dp

private enum class SearchSource { YOUTUBE, LIBRARY }
/** The filter over the results; OVERVIEW shows the best match and some of everything. */
private enum class ResultSection { OVERVIEW, SONGS, ALBUMS, ARTISTS, PLAYLISTS }

private data class LibraryMatches(
    val songs: List<SongEntity> = emptyList(),
    val albums: List<AlbumSummary> = emptyList(),
    val artists: List<ArtistSummary> = emptyList(),
    val playlists: List<PlaylistSummary> = emptyList(),
    // Albums, artists and playlists kept in the Library from YouTube Music.
    val saved: List<BrowseCollection> = emptyList()
) {
    val isEmpty get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty() && saved.isEmpty()
    fun saved(kind: BrowseKind) = saved.filter { it.kind == kind }
}

/** The empty Search page: recent searches and the categories offered under them. */
private class SearchStart(
    val recents: List<String>, val genres: List<BrowseCollection>,
    val onPick: (String) -> Unit, val onRemove: (String) -> Unit, val onClear: () -> Unit
)

private const val SEARCH_BROWSE_CHIPS = 12
// Categories shown first among the chips.
private val FirstChips = listOf("arab", "iraq", "khaleej", "عرب", "عراق", "خليج")

@Composable
fun SearchScreen(
    libraryViewModel: LibraryViewModel,
    callbacks: LibraryCallbacks,
    onOpenPlaylist: (Long, String) -> Unit,
    onOpenCollection: (BrowseCollection) -> Unit,
    onPlayTracks: (tracks: List<BrowseTrack>, index: Int, shuffle: Boolean) -> Unit,
    startInLibrary: Boolean = false,
    focusRequest: Int = 0
) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val search = viewModel<YouTubeDownloadViewModel>(factory = viewModelFactory { initializer {
        YouTubeDownloadViewModel(app.applicationContext, app.ytDlpRepository, app.musicRepository,
            app.settingsStore, app.discoveryRepository, app.workScope)
    } })
    val state by search.uiState.collectAsState()
    val songs by libraryViewModel.allSongs.collectAsState()
    val albums by libraryViewModel.albums.collectAsState()
    val artists by libraryViewModel.artists.collectAsState()
    val playlists by libraryViewModel.playlistSummaries.collectAsState()
    val actions = rememberLibrarySongActions(libraryViewModel, callbacks.onPlayNext, callbacks.onOpenArtist, callbacks.onOpenAlbum)
    val query = state.query.trim()
    val context = LocalContext.current
    val followedArtists by com.abn3li.telemusic.ui.library.LibraryFollows.artists(context).collectAsState()
    val savedAlbums by com.abn3li.telemusic.ui.library.LibraryFollows.albums(context).collectAsState()
    val accountAlbums by com.abn3li.telemusic.ui.library.AccountLibrary.albums(context).collectAsState()
    val accountArtists by com.abn3li.telemusic.ui.library.AccountLibrary.artists(context).collectAsState()
    val showAccountPlaylists = app.settingsStore.sync.collectAsState().value.showPlaylists
    // Everything the Library lists from YouTube Music, once each, so Your Library finds it too.
    val savedAll = remember(followedArtists, savedAlbums, accountAlbums, accountArtists, showAccountPlaylists, query) {
        val list = buildList {
            savedAlbums.forEach { add(BrowseCollection(it.youtubeId.orEmpty(), null, it.title, listOfNotNull("Album", it.artist).joinToString(" • "), it.coverUrl, BrowseKind.ALBUM)) }
            addAll(accountAlbums.map { it.copy(kind = BrowseKind.ALBUM) })
            followedArtists.forEach { add(BrowseCollection(it.youtubeId.orEmpty(), null, it.name, "Artist",
                com.abn3li.telemusic.ui.library.AccountLibrary.photoOf(it, accountArtists), BrowseKind.ARTIST)) }
            addAll(accountArtists.map { it.copy(kind = BrowseKind.ARTIST) })
            if (showAccountPlaylists) addAll(app.discoveryRepository.accountPlaylistsIfLoaded().orEmpty().filter { it.browseId != "VLLM" }
                .map { it.copy(kind = BrowseKind.PLAYLIST) })
        }
        list.distinctBy { it.kind to it.title.lowercase() }
    }
    val library by produceState(LibraryMatches(), query, songs, albums, artists, playlists, savedAll) {
        if (query.isEmpty()) { value = LibraryMatches(); return@produceState }
        delay(120)
        value = withContext(Dispatchers.Default) {
            val saved = savedAll.filter { it.title.contains(query, true) || it.subtitle?.contains(query, true) == true }
            val savedAlbumNames = saved.filter { it.kind == BrowseKind.ALBUM }.mapTo(HashSet()) { it.title.lowercase() }
            val savedArtistNames = saved.filter { it.kind == BrowseKind.ARTIST }.mapTo(HashSet()) { it.title.lowercase() }
            LibraryMatches(
                songs.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album?.contains(query, true) == true },
                albums.filter { (it.album.contains(query, true) || it.artist.contains(query, true)) && it.album.lowercase() !in savedAlbumNames },
                artists.filter { it.artist.contains(query, true) && it.artist.lowercase() !in savedArtistNames },
                playlists.filter { it.name.contains(query, true) },
                saved
            )
        }
    }
    // Saveable: opening a result leaves this screen, and Back should land on the same page
    // (YouTube Music / Your Library) and filter as before.
    var source by rememberSaveable { mutableStateOf(if (startInLibrary) SearchSource.LIBRARY else SearchSource.YOUTUBE) }
    var section by rememberSaveable { mutableStateOf(ResultSection.OVERVIEW) }
    // Library's search opens ready to type. Save the handled request so returning from a
    // result restores the page without reopening the keyboard.
    var focusResultsField by rememberSaveable { mutableStateOf(startInLibrary) }
    var handledFocusRequest by rememberSaveable { mutableIntStateOf(0) }
    // Each explicit tap on the Search tab asks for focus once. Returning from a result
    // restores the handled request, so it doesn't unexpectedly reopen the keyboard.
    LaunchedEffect(focusRequest) {
        if (focusRequest != handledFocusRequest) {
            handledFocusRequest = focusRequest
            focusResultsField = true
        }
    }
    LaunchedEffect(query, source) {
        // The filter stays while the words change; a new search starts with everything.
        if (query.isEmpty()) section = ResultSection.OVERVIEW
        if (query.isNotEmpty() && source == SearchSource.YOUTUBE) {
            delay(YOUTUBE_SEARCH_DELAY_MS); search.search()
        }
    }
    state.downloadConflict?.let { conflict -> DownloadAnywayPrompt(conflict, search::dismissDownloadConflict) }
    BackHandler(query.isNotEmpty()) {
        if (section != ResultSection.OVERVIEW) section = ResultSection.OVERVIEW else search.onQueryChange("")
    }
    val settings = app.settingsStore
    val recents by settings.recentSearches.collectAsState()
    // Already in memory on any phone that has opened Discover once; otherwise read one time.
    val genres by produceState(app.discoveryRepository.genresIfLoaded().orEmpty()) {
        if (value.isEmpty()) value = app.discoveryRepository.genres()
    }
    val chips = remember(genres) {
        genres.sortedBy { genre -> if (FirstChips.any { genre.title.contains(it, true) }) 0 else 1 }.take(SEARCH_BROWSE_CHIPS)
    }
    val start = SearchStart(recents, chips, { picked ->
        search.onQueryChange(picked); settings.addRecentSearch(picked)
        if (source == SearchSource.YOUTUBE) search.search(true)
    }, settings::removeRecentSearch, settings::clearRecentSearches)
    ResultsScreen(state, source, section, library, actions, callbacks,
        { source = it }, { section = it }, search::onQueryChange,
        { settings.addRecentSearch(query); if (source == SearchSource.YOUTUBE) search.search(true) },
        { if (startInLibrary) callbacks.onBack() else search.onQueryChange("") }, onOpenPlaylist,
        { collection -> settings.addRecentSearch(query); onOpenCollection(collection) },
        // Queues every song result from the tapped one, so Next / Previous walk the results.
        { result ->
            settings.addRecentSearch(query)
            val tracks = state.results.map { BrowseTrack(it.videoId, it.title, it.artist, it.thumbnailUrl, it.durationSeconds) }
            onPlayTracks(tracks, state.results.indexOfFirst { it.videoId == result.videoId }.coerceAtLeast(0), false)
        },
        { result ->
            callbacks.onPlayNext(app.musicRepository.queueIdsForStreams(listOf(
                BrowseTrack(result.videoId, result.title, result.artist, result.thumbnailUrl, result.durationSeconds))).first())
            AppMessages.show(app, "Playing next")
        },
        { result -> app.downloadGate.run { search.onDownloadIconClick(result) } },
        focusResultsField,
        { focusResultsField = false }, start, startInLibrary)
}

@Composable
fun DiscoverScreen(onOpenCollection: (BrowseCollection) -> Unit, onOpenSettings: () -> Unit) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val discovery = viewModel<DiscoveryViewModel>(factory = viewModelFactory { initializer {
        DiscoveryViewModel(app.ytDlpRepository, app.discoveryRepository)
    } })
    val feed by discovery.uiState.collectAsState()
    var showImport by remember { mutableStateOf(false) }
    if (showImport) ImportPlaylistPrompt(discovery) { showImport = false }
    // No top bar, like Home: the large title sits at the same height on both tabs.
    val account by app.youtubeAccount.state.collectAsState()
    LargeTitleList(title = "Discover", showTopBar = false, pinnedButton = { AccountBadge(account, null, PinnedAccountSize) },
        onPinnedClick = onOpenSettings, pinnedDescription = "Settings",
        // Import is the card's button while nothing is imported; after that the card is gone,
        // so it moves to the title's row. Never both at once.
        titleTrailing = if (feed.importedPlaylists.isEmpty()) null else { { LibraryHeaderButton(MenuIcons.Add, "Import playlist") { showImport = true } } }) {
        item("imported_header") { Header("Your Imported Playlists") }
        if (feed.importedPlaylists.isEmpty()) item("imported_empty") {
            ImportInvite { showImport = true }
        } else item("imported") {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                itemsIndexed(feed.importedPlaylists, key = { index, p -> "imported_${index}_${p.browseId}" }) { _, p -> ImportedCard(p, {
                    onOpenCollection(BrowseCollection(p.browseId, null, p.title, p.subtitle, p.thumbnailUrl, BrowseKind.PLAYLIST))
                }, { discovery.removeImportedPlaylist(p) }) }
            }
        }
        when {
            feed.isLoading -> item("loading") { CenteredSpinner() }
            feed.genres.isEmpty() -> item("error") {
                Box(Modifier.fillMaxWidth().clickable(onClick = discovery::reload)) { CenteredMessage("Couldn't load YouTube Music. Tap to try again.") }
            }
            else -> browseContent(feed.genres, onOpenCollection)
        }
    }
}

private fun LazyListScope.browseContent(genres: List<BrowseCollection>, open: (BrowseCollection) -> Unit) {
    if (genres.isNotEmpty()) {
        item("categories_header") { Header("Browse Categories") }
        itemsIndexed(
            genres.chunked(2),
            key = { index, pair -> "genre_row_${index}_${pair.joinToString("|") { it.title }}" }
        ) { _, pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { genre -> GenreTile(genre, GenreColors[genres.indexOf(genre) % GenreColors.size], Modifier.weight(1f)) { open(genre) } }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultsScreen(
    state: YouTubeDownloadUiState, source: SearchSource, section: ResultSection,
    library: LibraryMatches, actions: LibrarySongActions, callbacks: LibraryCallbacks,
    onSource: (SearchSource) -> Unit, onSection: (ResultSection) -> Unit,
    onQuery: (String) -> Unit, onSearch: () -> Unit, onCancel: () -> Unit,
    openPlaylist: (Long, String) -> Unit, openCollection: (BrowseCollection) -> Unit,
    play: (YtDlpSearchResult) -> Unit, playNext: (YtDlpSearchResult) -> Unit, download: (YtDlpSearchResult) -> Unit,
    requestFocus: Boolean, onFocusHandled: () -> Unit, start: SearchStart, cancelAlways: Boolean
) {
    val context = LocalContext.current
    val loading = state.isSearching || state.searchedQuery != state.query.trim()
    // Results that arrive on screen are built over a few frames, top first: all at once they held the
    // screen for three. Coming back to them shows everything at once, so the place in the list is kept.
    var resultStep by remember { mutableIntStateOf(if (loading) 0 else RESULT_STEPS) }
    LaunchedEffect(loading) {
        if (loading) resultStep = 0
        else while (resultStep < RESULT_STEPS) { withFrameNanos { }; resultStep++ }
    }
    val pagerState = rememberPagerState(
        initialPage = if (source == SearchSource.YOUTUBE) 0 else 1,
        pageCount = { SearchSource.entries.size }
    )
    val scope = rememberCoroutineScope()
    val pagerSource = SearchSource.entries[pagerState.currentPage]
    LaunchedEffect(pagerState.currentPage) {
        val selected = SearchSource.entries[pagerState.currentPage]
        if (selected != source) onSource(selected)
    }
    // A filter picked (or left with Back) starts its list from the top, on both pages.
    val lists = listOf(rememberLazyListState(), rememberLazyListState())
    val shownSection = remember { arrayOf(section) }
    SideEffect {
        if (shownSection[0] != section) {
            shownSection[0] = section
            lists.forEach { it.requestScrollToItem(0) }
        }
    }
    val hasQuery = state.query.isNotBlank()
    val headerHeight = if (hasQuery) ResultsHeaderHeight + FiltersHeight else ResultsHeaderHeight
    val backdrop = rememberFrostedBackdrop()
    // Whether the list on screen has gone under the header.
    val under by remember(lists, pagerState) { derivedStateOf { lists[pagerState.currentPage].canScrollBackward } }
    val statusBar = frostedHeaderTopInset()
    // The keyboard's height, read from the root window (Compose's own IME insets stay stuck on
    // some Samsung builds after it closes - see SearchField). Reserved under the results so the
    // last row can always be scrolled clear of the keyboard. Kept in pixels so a layout pass
    // with the same keyboard height is a plain int compare and changes nothing.
    val rootView = LocalView.current
    val density = LocalDensity.current
    var keyboardPx by remember { mutableIntStateOf(0) }
    DisposableEffect(rootView) {
        fun imeBottomPx(): Int {
            val insets = ViewCompat.getRootWindowInsets(rootView) ?: return 0
            return if (insets.isVisible(WindowInsetsCompat.Type.ime()))
                insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
        }
        keyboardPx = imeBottomPx()
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val px = imeBottomPx()
            if (px != keyboardPx) keyboardPx = px
        }
        rootView.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { rootView.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    Box(Modifier.fillMaxSize().extendBehindStatusBar(statusBar).background(paper)) {
        val barsLayer = remember { PlayingBarsLayer() }
        CompositionLocalProvider(LocalPlayingBarsLayer provides barsLayer) {
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize().playingBarsLayer(barsLayer).then(
            if (!SystemBarsState.playerOpen) Modifier.frostedBackdropSource(backdrop, paper) else Modifier
        )) { page ->
            LazyColumn(Modifier.fillMaxSize(), state = lists[page], contentPadding = PaddingValues(top = headerHeight + statusBar,
                // The open keyboard covers the mini player, so it takes the mini player's place.
                bottom = maxOf(LocalMiniPlayerInset.current, with(density) { keyboardPx.toDp() }) + 24.dp)) {
                if (!hasQuery) searchStart(page, start, openCollection)
                else if (page == 0) youtubeResults(section, state, loading, resultStep, onSection, openCollection, play, playNext, download, callbacks.onTogglePlayPause)
                else libraryResults(section, library, actions, callbacks, onSection, openPlaylist) { saved ->
                    // Offline, a saved album or artist opens the Library's own page instead.
                    val online = com.abn3li.telemusic.ui.library.LibraryFollows.isOnline(context)
                    when {
                        !online && saved.kind == BrowseKind.ALBUM -> callbacks.onOpenAlbum(saved.title)
                        !online && saved.kind == BrowseKind.ARTIST -> callbacks.onOpenArtist(saved.title)
                        saved.browseId.isEmpty() && saved.kind == BrowseKind.ALBUM -> callbacks.onOpenAlbum(saved.title)
                        saved.browseId.isEmpty() && saved.kind == BrowseKind.ARTIST -> callbacks.onOpenArtist(saved.title)
                        else -> openCollection(saved)
                    }
                }
            }
        }
        }
        ResultsHeader(state.query, pagerSource, section.takeIf { hasQuery }, onSection, headerHeight, onQuery, onSearch, onCancel, { selected ->
            scope.launch { pagerState.animateScrollToPage(selected.ordinal) }
        }, requestFocus, onFocusHandled, backdrop, statusBar, cancelAlways, under)
    }
}

/** What Search shows before anything is typed: the last searches, and on the YouTube Music page
 * a few categories to open straight away. */
private fun LazyListScope.searchStart(page: Int, start: SearchStart, openCollection: (BrowseCollection) -> Unit) {
    if (start.recents.isEmpty()) item("search_hint") {
        Text(if (page == 0) "Search songs, artists, albums and playlists on YouTube Music."
            else "Search songs, artists, albums and playlists in your library.", color = GroupLabelColor,
            fontSize = 17.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 4.dp))
    } else {
        item("recent_header") { Header("Recent", compact = true, action = {
            Text("Clear", color = AppAccent, fontSize = 15.sp, modifier = Modifier
                .clickable(remember { MutableInteractionSource() }, null, onClick = start.onClear)
                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp))
        }) }
        items(start.recents, key = { "recent_$it" }) { text ->
            val focusManager = LocalFocusManager.current
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable { focusManager.clearFocus(); start.onPick(text) }
                .padding(start = 16.dp, end = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(MenuIcons.History, null, tint = ink.copy(.5f), modifier = Modifier.size(20.dp))
                Text(text, color = ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(horizontal = 16.dp))
                Box(Modifier.size(44.dp).clickable(remember { MutableInteractionSource() }, null) { start.onRemove(text) },
                    contentAlignment = Alignment.Center) {
                    Icon(SmallIcons.Cancel, "Remove", tint = ink.copy(.4f), modifier = Modifier.size(17.dp))
                }
            }
        }
    }
    if (page == 0 && start.genres.isNotEmpty()) {
        item("browse_header") { Header("Browse", compact = true) }
        itemsIndexed(start.genres.chunked(2), key = { index, _ -> "browse_row_$index" }) { row, pair ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEachIndexed { i, genre ->
                    GenreTile(genre, GenreColors[(row * 2 + i) % GenreColors.size], Modifier.weight(1f), small = true) { openCollection(genre) }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ResultsHeader(query: String, source: SearchSource, section: ResultSection?, onSection: (ResultSection) -> Unit, height: Dp, onQuery: (String) -> Unit,
    onSearch: () -> Unit, onCancel: () -> Unit, onSource: (SearchSource) -> Unit,
    requestFocus: Boolean, onFocusHandled: () -> Unit, backdrop: FrostedBackdrop, statusBar: Dp, cancelAlways: Boolean, under: Boolean) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val rootView = LocalView.current
    var fieldValue by remember {
        mutableStateOf(TextFieldValue(query, selection = TextRange(query.length)))
    }
    LaunchedEffect(query) {
        if (query != fieldValue.text) {
            fieldValue = TextFieldValue(query, selection = TextRange(query.length))
        }
    }
    LaunchedEffect(requestFocus) {
        if (requestFocus) {
            focus.requestFocus()
            keyboard?.show()
            onFocusHandled()
        }
    }
    // Hiding the keyboard with Back does not normally remove BasicTextField focus. Its blinking
    // cursor would then keep invalidating this screen while it appears idle. Root-window insets
    // are used instead of Compose IME insets because the latter remain consumed/unchanged on
    // some Samsung builds after the keyboard closes.
    DisposableEffect(rootView, focusManager) {
        fun isImeVisible() = ViewCompat.getRootWindowInsets(rootView)
            ?.isVisible(WindowInsetsCompat.Type.ime()) == true
        var imeWasVisible = isImeVisible()
        val listener = android.view.ViewTreeObserver.OnGlobalLayoutListener {
            val visible = isImeVisible()
            if (visible) imeWasVisible = true
            else if (imeWasVisible) {
                imeWasVisible = false
                focusManager.clearFocus()
            }
        }
        rootView.viewTreeObserver.addOnGlobalLayoutListener(listener)
        onDispose { rootView.viewTreeObserver.removeOnGlobalLayoutListener(listener) }
    }
    // The page's own colour until the list goes under it, then glass with a line below, like the title bars.
    val line = ink.copy(alpha = 0.12f)
    Column(Modifier.fillMaxWidth().height(height + statusBar)
        .then(if (!under) Modifier.background(paper) else Modifier.frostedSurface(backdrop, shape = RectangleShape, drawBorder = false)
            .drawBehind { drawRect(line, topLeft = androidx.compose.ui.geometry.Offset(0f, size.height - 1.dp.toPx())) })
        .padding(top = statusBar).padding(top = 4.dp, bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(Modifier.weight(1f).height(44.dp).clip(CircleShape).background(LibraryFieldColor).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(MenuIcons.Search, null, tint = ink.copy(.55f), modifier = Modifier.size(19.dp)); Spacer(Modifier.width(8.dp))
                BasicTextField(fieldValue, { value ->
                    fieldValue = value
                    onQuery(value.text)
                }, Modifier.weight(1f).focusRequester(focus), textStyle = TextStyle(ink, fontSize = 17.sp, fontFamily = appFontFamily),
                    decorationBox = { field ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (fieldValue.text.isEmpty()) Text("Search", color = ink.copy(.5f), fontSize = 17.sp, maxLines = 1)
                            field()
                        }
                    },
                    cursorBrush = SolidColor(AppAccent), singleLine = true, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = {
                        onSearch()
                        focusManager.clearFocus()
                        keyboard?.hide()
                    }))
                // Only while there's something to clear: an empty field has nothing to reset.
                if (fieldValue.text.isNotEmpty()) {
                    Icon(TileIcons.Clear, "Clear", tint = ink.copy(.45f),
                        modifier = Modifier.size(20.dp).clickable { onQuery("") })
                }
            }
            // With nothing typed there is nothing to cancel - unless Cancel is the way back out.
            if (cancelAlways || fieldValue.text.isNotEmpty()) Text("Cancel", color = AppAccent, fontSize = 17.sp, modifier = Modifier.clickable {
                focusManager.clearFocus()
                keyboard?.hide()
                onCancel()
            })
        }
        Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(40.dp).clip(CircleShape).background(LibraryFieldColor).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            SearchSource.entries.forEach { item ->
                val selected = item == source
                Box(Modifier.weight(1f).height(34.dp).clip(CircleShape)
                    .background(if (selected) LocalPalette.current.raised else Color.Transparent)
                    .clickable(remember { MutableInteractionSource() }, null) { onSource(item) }, contentAlignment = Alignment.Center) {
                    Text(if (item == SearchSource.YOUTUBE) "YouTube Music" else "Your Library",
                        color = if (selected) ink else ink.copy(.65f), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
        if (section != null) {
            val filters = rememberLazyListState()
            // A filter opened from its section's title may be past the edge: bring it in.
            LaunchedEffect(section) { filters.animateScrollToItem((section.ordinal - 1).coerceAtLeast(0)) }
            FilterRow(filters) {
                items(ResultSection.entries, key = { it.name }) { item ->
                    // As in the Library: the picked one tapped again shows everything.
                    FilterChip(item.title(), null, selected = item == section) {
                        onSection(if (item == section) ResultSection.OVERVIEW else item)
                    }
                }
            }
        }
    }
}

private fun LazyListScope.youtubeResults(section: ResultSection, state: YouTubeDownloadUiState, loading: Boolean, step: Int,
    show: (ResultSection) -> Unit, open: (BrowseCollection) -> Unit, play: (YtDlpSearchResult) -> Unit, playNext: (YtDlpSearchResult) -> Unit, download: (YtDlpSearchResult) -> Unit, togglePlay: () -> Unit) {
    state.actionError?.let { item("action_error") { Text(it, color = DestructiveRed, fontSize = 15.sp, modifier = Modifier.padding(16.dp, 8.dp)) } }
    if (loading) { item("loading") { LoadingResults(section) }; return }
    if (section != ResultSection.OVERVIEW) {
        when (section) {
            ResultSection.SONGS -> songRows(state.results, state, play, playNext, download)
            ResultSection.ALBUMS -> collectionRows(state.albums, "No albums found", open)
            ResultSection.ARTISTS -> collectionRows(state.artists, "No artists found", open)
            ResultSection.PLAYLISTS -> collectionRows(state.playlists, "No playlists found", open)
            else -> Unit
        }; return
    }
    val artist = state.artists.firstOrNull()?.takeIf { a ->
        a.title.matches(state.searchedQuery) || state.results.take(5).count { it.artist.contains(a.title, true) } >= 3
    }
    val top: Any? = artist ?: state.results.firstOrNull() ?: state.artists.firstOrNull() ?: state.albums.firstOrNull() ?: state.playlists.firstOrNull()
    if (top == null) { item("empty") { CenteredMessage(state.errorMessage ?: "Nothing found on YouTube Music") }; return }
    item("top") {
        val kept = LocalKeptSongs.current
        when (top) {
            is YtDlpSearchResult -> {
                val context = LocalContext.current
                val playback = LocalCollectionPlayback.current
                val current = playback.isCurrent(null, top.videoId)
                val open = { if (kept?.hasVideo(top.videoId) != false) play(top) else context.sayNotKept() }
                val press = remember { MutableInteractionSource() }
                TopCard(top.title, "Song · ${top.artist}", press,
                    Modifier.youtubeTrackActions(BrowseTrack(top.videoId, top.title, top.artist, top.thumbnailUrl, top.durationSeconds),
                        open, { download(top) }, interaction = press),
                    current, current && playback.isPlaying, if (current) togglePlay else open) { Thumbnail(top.thumbnailUrl, Modifier.size(92.dp), 12, 300) }
            }
            is BrowseCollection -> {
                val songs = if (top.kind == BrowseKind.ARTIST) state.results.firstOrNull {
                    it.artist.contains(top.title, true) && kept?.hasVideo(it.videoId) != false } else null
                CollectionTopCard(top, songs?.let { { play(it) } }, open)
            }
        }
    }
    if (step < 1) return
    if (state.results.isNotEmpty()) {
        item("songs_header") { SectionHeader("Songs") { show(ResultSection.SONGS) } }
        itemsIndexed(state.results.take(if (step < 2) 2 else 4), key = { index, it -> "song_preview_${index}_${it.videoId}" }) { index, song ->
            YoutubeSongRow(song, state, play, playNext, download)
        }
    }
    if (step < 3) return
    youtubeShelf("Albums", ResultSection.ALBUMS, state.albums, show, open) { it.albumLine(artist?.title) }
    youtubeShelf("Artists", ResultSection.ARTISTS, state.artists, show, open) { it.subtitle?.listeners() }
    youtubeShelf("Playlists", ResultSection.PLAYLISTS, state.playlists, show, open)
}

private fun LazyListScope.libraryResults(section: ResultSection, data: LibraryMatches, actions: LibrarySongActions,
    callbacks: LibraryCallbacks, show: (ResultSection) -> Unit, openPlaylist: (Long, String) -> Unit, openSaved: (BrowseCollection) -> Unit) {
    if (data.isEmpty) { item("empty") { CenteredMessage("Nothing in your library matches") }; return }
    if (section != ResultSection.OVERVIEW) {
        when (section) {
            ResultSection.SONGS -> librarySongs(data.songs, actions, callbacks)
            ResultSection.ALBUMS -> {
                if (data.albums.isEmpty() && data.saved(BrowseKind.ALBUM).isEmpty()) item("no_collections") { CenteredMessage("No albums found") }
                savedRows(data.saved(BrowseKind.ALBUM), openSaved); itemsIndexed(data.albums) { i, a -> CollectionRow(a.album, "Album · ${a.artist}", false, a.albumArtUrl) { callbacks.onOpenAlbum(a.album) } } }
            ResultSection.ARTISTS -> {
                if (data.artists.isEmpty() && data.saved(BrowseKind.ARTIST).isEmpty()) item("no_collections") { CenteredMessage("No artists found") }
                savedRows(data.saved(BrowseKind.ARTIST), openSaved); itemsIndexed(data.artists) { i, a -> CollectionRow(a.artist, "Artist · ${a.songCount} songs", true, a.albumArtUrl) { callbacks.onOpenArtist(a.artist) } } }
            ResultSection.PLAYLISTS -> {
                if (data.playlists.isEmpty() && data.saved(BrowseKind.PLAYLIST).isEmpty()) item("no_collections") { CenteredMessage("No playlists found") }
                savedRows(data.saved(BrowseKind.PLAYLIST), openSaved); itemsIndexed(data.playlists) { i, p -> CollectionRow(p.name, "Playlist", false, null, covers = p.covers) { openPlaylist(p.id, p.name) } } }
            else -> Unit
        }; return
    }
    val top: Any? = data.saved(BrowseKind.ARTIST).firstOrNull() ?: data.artists.firstOrNull() ?: data.songs.firstOrNull()
        ?: data.saved(BrowseKind.ALBUM).firstOrNull() ?: data.albums.firstOrNull() ?: data.playlists.firstOrNull() ?: data.saved(BrowseKind.PLAYLIST).firstOrNull()
    item("top") {
        val kept = LocalKeptSongs.current
        // Plays the songs found that are [name]'s, when there are any that can play.
        fun playAll(name: (SongEntity) -> String?, title: String): (() -> Unit)? {
            val ids = data.songs.filter { name(it)?.contains(title, true) == true && kept?.has(it) != false }.map { it.telegramMessageId }
            return if (ids.isEmpty()) null else { { callbacks.onPlay(ids, 0) } }
        }
        val press = remember { MutableInteractionSource() }
        when (top) {
            is SongEntity -> {
                val context = LocalContext.current
                val playback = LocalCollectionPlayback.current
                val current = playback.isCurrent(top.telegramMessageId, top.youtubeVideoId)
                val open = { if (kept?.has(top) != false) callbacks.onPlay(data.songs.map { it.telegramMessageId }, data.songs.indexOf(top)) else context.sayNotKept() }
                TopCard(top.title, "Song · ${top.artist}", press, Modifier.clickable(press, indication = null, onClick = open),
                    current, current && playback.isPlaying, if (current) callbacks.onTogglePlayPause else open) { SongArtwork(top, 92.dp, 12.dp) }
            }
            is AlbumSummary -> TopCard(top.album, "Album · ${top.artist}", press, Modifier.clickable(press, indication = null) { callbacks.onOpenAlbum(top.album) },
                onPlay = playAll({ it.album }, top.album)) { CoverTile(top.albumArtUrl, Modifier.size(92.dp), 12, TileIcons.Album) }
            is ArtistSummary -> TopCard(top.artist, "Artist · ${top.songCount} songs", press, Modifier.clickable(press, indication = null) { callbacks.onOpenArtist(top.artist) },
                onPlay = playAll({ it.artist }, top.artist)) { ArtistAvatar(top.albumArtUrl, 92) }
            is PlaylistSummary -> TopCard(top.name, "Playlist", press, Modifier.clickable(press, indication = null) { openPlaylist(top.id, top.name) },
                onPlay = null) { CoverTile(top.covers, Modifier.size(92.dp), 12, TileIcons.Queue) }
            is BrowseCollection -> CollectionTopCard(top, when (top.kind) {
                BrowseKind.ARTIST -> playAll({ it.artist }, top.title)
                BrowseKind.ALBUM -> playAll({ it.album }, top.title)
                else -> null
            }, openSaved)
        }
    }
    if (data.songs.isNotEmpty()) {
        item("songs_header") { SectionHeader("Songs") { show(ResultSection.SONGS) } }
        val ids = data.songs.map { it.telegramMessageId }
        itemsIndexed(data.songs.take(4), key = { _, it -> it.telegramMessageId }) { i, song ->
            LibrarySongRow(song, actions, { callbacks.onPlay(ids, i) }, horizontalPadding = 16.dp, likeTrackRows = true)
        }
    }
    val savedCard: @Composable (Any) -> Unit = { c -> if (c is BrowseCollection) MediaCard(c.title, c.subtitle?.substringAfter(" • ", c.kind.label()) ?: c.kind.label(), c.kind == BrowseKind.ARTIST, c.thumbnailUrl) { openSaved(c) } }
    libraryShelf("Albums", ResultSection.ALBUMS, data.saved(BrowseKind.ALBUM) + data.albums, show) { a -> if (a is AlbumSummary) MediaCard(a.album, a.artist, false, a.albumArtUrl) { callbacks.onOpenAlbum(a.album) } else savedCard(a) }
    libraryShelf("Artists", ResultSection.ARTISTS, data.saved(BrowseKind.ARTIST) + data.artists, show) { a -> if (a is ArtistSummary) MediaCard(a.artist, "Artist", true, a.albumArtUrl) { callbacks.onOpenArtist(a.artist) } else savedCard(a) }
    libraryShelf("Playlists", ResultSection.PLAYLISTS, data.playlists + data.saved(BrowseKind.PLAYLIST), show) { p -> if (p is PlaylistSummary) MediaCard(p.name, "Playlist", false, null, covers = p.covers) { openPlaylist(p.id, p.name) } else savedCard(p) }
}

private fun LazyListScope.songRows(songs: List<YtDlpSearchResult>, state: YouTubeDownloadUiState,
    play: (YtDlpSearchResult) -> Unit, playNext: (YtDlpSearchResult) -> Unit, download: (YtDlpSearchResult) -> Unit) {
    if (songs.isEmpty()) item("no_songs") { CenteredMessage("No songs found") }
    itemsIndexed(songs, key = { index, it -> "song_${index}_${it.videoId}" }) { i, song -> YoutubeSongRow(song, state, play, playNext, download) }
}

private fun LazyListScope.librarySongs(songs: List<SongEntity>, actions: LibrarySongActions, callbacks: LibraryCallbacks) {
    if (songs.isEmpty()) item("no_songs") { CenteredMessage("No songs found") }
    val ids = songs.map { it.telegramMessageId }
    itemsIndexed(songs, key = { _, it -> it.telegramMessageId }) { i, song ->
        LibrarySongRow(song, actions, { callbacks.onPlay(ids, i) }, horizontalPadding = 16.dp, likeTrackRows = true)
    }
}

private fun LazyListScope.savedRows(values: List<BrowseCollection>, open: (BrowseCollection) -> Unit) {
    itemsIndexed(values, key = { index, it -> "saved_${index}_${it.title}" }) { i, value ->
        CollectionRow(value, open)
    }
}

private fun LazyListScope.collectionRows(values: List<BrowseCollection>, empty: String, open: (BrowseCollection) -> Unit) {
    if (values.isEmpty()) item("no_collections") { CenteredMessage(empty) }
    itemsIndexed(values, key = { index, it -> "collection_${index}_${it.browseId}" }) { i, value -> CollectionRow(value, open) }
}

private fun LazyListScope.youtubeShelf(title: String, section: ResultSection, values: List<BrowseCollection>,
    show: (ResultSection) -> Unit, open: (BrowseCollection) -> Unit, line: (BrowseCollection) -> String? = { it.subtitle }) {
    if (values.isEmpty()) return
    item("${section.name}_header") { SectionHeader(title) { show(section) } }
    item("${section.name}_shelf") { CollectionShelf(values.take(SEARCH_SHELF_PREVIEW_LIMIT), open, line) }
}

private fun <T> LazyListScope.libraryShelf(title: String, section: ResultSection, values: List<T>,
    show: (ResultSection) -> Unit, card: @Composable (T) -> Unit) {
    if (values.isEmpty()) return
    item("${section.name}_header") { SectionHeader(title) { show(section) } }
    item("${section.name}_shelf") { LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) { items(values) { card(it) } } }
}

@Composable private fun CollectionShelf(values: List<BrowseCollection>, open: (BrowseCollection) -> Unit, line: (BrowseCollection) -> String?) =
    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
        itemsIndexed(values, key = { index, it -> "shelf_${index}_${it.browseId}" }) { _, item -> CollectionCard(item, subtitle = line(item)) { open(item) } }
    }

/** A song found on YouTube Music, in the row its album and playlist pages use. */
@Composable
private fun YoutubeSongRow(result: YtDlpSearchResult, state: YouTubeDownloadUiState,
    play: (YtDlpSearchResult) -> Unit, playNext: (YtDlpSearchResult) -> Unit, download: (YtDlpSearchResult) -> Unit) =
    TrackResultRow(BrowseTrack(result.videoId, result.title, result.artist, result.thumbnailUrl, result.durationSeconds),
        result.title, result.artist, result.thumbnailUrl, isDownloading = result.videoId in state.downloadingIds,
        onDownloadClick = { download(result) }, onPlayClick = { play(result) }, onPlayNext = { playNext(result) })

/** The best match, over the rest of the results: a large picture, what it is, and Play when there's
 * something of it to play. [actions] is what tapping and holding the card do. */
@Composable
private fun TopCard(title: String, line: String, press: MutableInteractionSource, actions: Modifier,
    current: Boolean = false, playing: Boolean = false, onPlay: (() -> Unit)?, picture: @Composable () -> Unit) {
    Row(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).fillMaxWidth().pressIn(press, to = 0.97f)
        .clip(RoundedCornerShape(20.dp)).background(LibraryFieldColor).then(actions).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        picture()
        Column(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            Text(title, color = if (current) AppAccent else ink, fontSize = 18.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            Text(line, color = secondInk(0.55f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (onPlay != null) Box(Modifier.size(44.dp).clip(CircleShape).background(AppAccent).clickable(onClick = onPlay), contentAlignment = Alignment.Center) {
            Icon(if (playing) PlayerIcons.Pause else PlayerIcons.Play, if (playing) "Pause" else "Play $title", tint = Color.White, modifier = Modifier.size(22.dp))
        } else Icon(PlayerIcons.ChevronSmall, null, tint = ink.copy(.35f), modifier = Modifier.padding(end = 4.dp).size(14.dp))
    }
}

@Composable
private fun CollectionTopCard(value: BrowseCollection, onPlay: (() -> Unit)?, open: (BrowseCollection) -> Unit) {
    val press = remember { MutableInteractionSource() }
    // An artist's round picture says what it is, which leaves the listeners room to show whole.
    val line = value.kindLine().let { if (value.kind == BrowseKind.ARTIST) it.substringAfter(" • ").substringAfter(" · ") else it }
    TopCard(value.title, line, press, Modifier.youtubeCollectionActions(value, { open(value) }, interaction = press), onPlay = onPlay) {
        if (value.kind == BrowseKind.ARTIST) ArtistAvatar(value.thumbnailUrl, 92)
        else CoverTile(value.thumbnailUrl, Modifier.size(92.dp), 12, TileIcons.Album)
    }
}

/** The results on their way, in the shape of what the filter shows. */
@Composable
private fun LoadingResults(section: ResultSection) {
    if (section != ResultSection.OVERVIEW) { SkeletonSongRows(8, round = section == ResultSection.ARTISTS); return }
    SkeletonGroup { Column {
        Row(Modifier.padding(horizontal = 16.dp).padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(LibraryFieldColor).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            SkeletonBlock(Modifier.size(92.dp), CircleShape)
            Column(Modifier.padding(start = 16.dp)) {
                SkeletonBlock(Modifier.width(130.dp).height(16.dp), RoundedCornerShape(4.dp))
                Spacer(Modifier.height(8.dp))
                SkeletonBlock(Modifier.width(60.dp).height(11.dp), RoundedCornerShape(4.dp))
            }
        }
        // The place of the Songs title.
        Box(Modifier.padding(start = 16.dp, top = 24.dp, bottom = 8.dp).height(48.dp), contentAlignment = Alignment.CenterStart) {
            SkeletonBlock(Modifier.width(90.dp).height(22.dp))
        }
        SkeletonSongRows(4)
    } }
}

/** The artist page's word for it. */
private fun String.listeners() = replace("monthly audience", "monthly listeners")

/** An album's line under its cover, short enough to show its year: without the artist the results are
 * about ([about]), else without the "Album" that the shelf's title says. "Single" and "EP" stay. */
private fun BrowseCollection.albumLine(about: String?): String? {
    val parts = subtitle?.split(" • ") ?: return null
    val short = parts.filterNot { it.trim().equals(about, ignoreCase = true) }
    return (if (short.size < parts.size || parts.size < 3) short else parts.filterNot { it.trim().equals("Album", ignoreCase = true) })
        .joinToString(" • ").ifEmpty { subtitle }
}

/** What it is and whose: "Album • Linkin Park • 2010". */
private fun BrowseCollection.kindLine(): String {
    val label = kind.label()
    // YouTube's own line often starts with the kind already ("Album • Linkin Park • 2010").
    val subtitle = subtitle?.takeIf { it.isNotBlank() }?.listeners()
    // ...or with a more exact kind ("Single • Metallica • 2020" for an album card): then it says it.
    val ownKind = subtitle?.substringBefore(" • ")?.trim()
    return when {
        subtitle == null -> label
        ownKind != null && ownKind.lowercase() in KIND_WORDS -> subtitle
        else -> "$label · $subtitle"
    }
}

@Composable private fun CollectionRow(value: BrowseCollection, open: (BrowseCollection) -> Unit) =
    CollectionRow(value.title, value.kindLine(), value.kind == BrowseKind.ARTIST, value.thumbnailUrl,
        remote = value) { open(value) }

@Composable
private fun CollectionRow(title: String, subtitle: String, round: Boolean, art: String?, remote: BrowseCollection? = null, covers: List<String> = listOfNotNull(art), onClick: () -> Unit) {
    val actions = if (remote != null) Modifier.youtubeCollectionActions(remote, onClick) else Modifier.clickable(onClick = onClick)
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).then(actions).padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (round) ArtistAvatar(art, 52) else CoverTile(covers, Modifier.size(52.dp), 8, TileIcons.Queue)
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 8.dp)) {
            Text(title, color = ink, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = secondInk(0.5f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(PlayerIcons.ChevronSmall, null, tint = ink.copy(.35f), modifier = Modifier.size(14.dp))
    }
}

@Composable
private fun MediaCard(title: String, subtitle: String, round: Boolean, art: String?, covers: List<String> = listOfNotNull(art), onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Column(Modifier.width(142.dp).pressIn(press).clickable(press, indication = null, onClick = onClick), horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start) {
        if (round) ArtistAvatar(art, 142) else CoverTile(covers, Modifier.fillMaxWidth().aspectRatio(1f), 12)
        Text(title, color = ink.copy(.94f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        Text(subtitle, color = ink.copy(.56f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ImportedCard(p: ImportedPlaylistEntity, open: () -> Unit, remove: () -> Unit) {
    val collection = remember(p) { BrowseCollection(p.browseId, null, p.title, p.subtitle, p.thumbnailUrl, BrowseKind.PLAYLIST) }
    // Removing it is in its hold menu, not a cross over every cover.
    val press = remember { MutableInteractionSource() }
    Column(Modifier.width(142.dp).pressIn(press).youtubeCollectionActions(collection, open, onRemove = remove, interaction = press)) {
        Thumbnail(p.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f), 12, 300)
        Text(p.title, color = ink.copy(.94f), fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
    }
}

/** A category: its colour as a soft diagonal gradient with a faint round light in the corner,
 * the name at the top. [small] is the Search page's: lower, plain, the name in the middle. Drawn shapes only - nothing to load. */
@Composable private fun GenreTile(collection: BrowseCollection, colors: Pair<Color, Color>, modifier: Modifier, small: Boolean = false, click: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Box(modifier.height(if (small) 64.dp else 80.dp).pressIn(press).clip(RoundedCornerShape(if (small) 14.dp else 12.dp))
        .drawBehind {
            drawRect(Brush.linearGradient(listOf(colors.first, colors.second), start = androidx.compose.ui.geometry.Offset.Zero,
                end = androidx.compose.ui.geometry.Offset(size.width, size.height)))
            if (!small) drawCircle(Color.White.copy(alpha = 0.10f), radius = size.height * 0.75f,
                center = androidx.compose.ui.geometry.Offset(size.width * 0.95f, size.height * 1.05f))
        }
        .youtubeCollectionActions(collection, click, interaction = press).padding(horizontal = 12.dp, vertical = 12.dp), contentAlignment = if (small) Alignment.CenterStart else Alignment.TopStart) {
        Text(collection.title, color = Color.White, fontSize = if (small) 15.sp else 17.sp, lineHeight = 19.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** No imported playlists yet: what can be brought in, and the button that starts it. */
@Composable private fun ImportInvite(onImport: () -> Unit) {
    Column(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(LibraryFieldColor)
        .padding(vertical = 16.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            SourceMark(Color(0xFF1DB954), Icons.Rounded.GraphicEq, Color.Black)
            SourceMark(Color(0xFFFF0033), Icons.Rounded.PlayArrow, Color.White)
        }
        Spacer(Modifier.height(12.dp))
        Text("Bring your playlists here", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Text("From Spotify or YouTube, by link.", color = GroupLabelColor, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp))
        Spacer(Modifier.height(12.dp))
        Row(Modifier.clip(RoundedCornerShape(50)).background(ink).clickable(onClick = onImport)
            .padding(start = 12.dp, end = 16.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(SmallIcons.Add, null, tint = paper, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Import playlist", color = paper, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable private fun SourceMark(color: Color, icon: androidx.compose.ui.graphics.vector.ImageVector, tint: Color) =
    Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(icon, null, tint = tint, modifier = Modifier.size(24.dp))
    }

@Composable
private fun Header(title: String, action: (@Composable () -> Unit)? = null, compact: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = if (compact) 16.dp else 22.dp, bottom = if (compact) 6.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, modifier = Modifier.weight(1f))
        action?.invoke()
    }
}

private fun ResultSection.title() = if (this == ResultSection.OVERVIEW) "Top" else name.lowercase().replaceFirstChar { it.uppercase() }
private fun BrowseKind.label() = when (this) { BrowseKind.ARTIST -> "Artist"; BrowseKind.ALBUM -> "Album"; BrowseKind.PLAYLIST -> "Playlist"; BrowseKind.OTHER -> "YouTube Music" }
// Light corner to dark corner of each tile, brighter than plain fills so the page doesn't sit heavy.
private val GenreColors = listOf(
    Color(0xFFD6365C) to Color(0xFF8E1F3C), Color(0xFF5B4FE0) to Color(0xFF2E2690),
    Color(0xFFE07A2A) to Color(0xFF9C4A12), Color(0xFF3B7BE0) to Color(0xFF1D4A96),
    Color(0xFF17A37A) to Color(0xFF0B6148), Color(0xFF8C4FD6) to Color(0xFF52248F),
    Color(0xFFE0368A) to Color(0xFF8F1754), Color(0xFF7DA22A) to Color(0xFF4A6312))

/** Whether this name is what was searched for: one holds the other. */
private fun String.matches(query: String) = isNotBlank() && query.isNotBlank() && (contains(query, true) || query.contains(this, true))

// Words YouTube Music starts a card's line with to say what it is.
private val KIND_WORDS = setOf("album", "single", "ep", "playlist", "artist", "song", "video", "podcast", "episode", "profile", "mix")
