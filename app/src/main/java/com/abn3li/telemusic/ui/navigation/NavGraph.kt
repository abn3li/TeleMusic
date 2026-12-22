package com.abn3li.telemusic.ui.navigation

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.height
import com.abn3li.telemusic.data.local.listArtwork
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.systemBars
import kotlinx.coroutines.withContext
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import com.abn3li.telemusic.ui.library.PageCache
import kotlinx.coroutines.Dispatchers
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import com.abn3li.telemusic.ui.theme.SystemBarsState
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import kotlinx.coroutines.flow.first
import com.abn3li.telemusic.ui.library.HomeScreen
import com.abn3li.telemusic.ui.library.AlertAction
import com.abn3li.telemusic.ui.library.AppAlert
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import android.net.Uri
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.derivedStateOf
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.ui.download.BrowseCollectionScreen
import com.abn3li.telemusic.ui.onboarding.OnboardingScreen
import com.abn3li.telemusic.ui.search.SearchScreen
import com.abn3li.telemusic.ui.search.DiscoverScreen
import com.abn3li.telemusic.ui.library.AlbumDetailScreen
import com.abn3li.telemusic.ui.library.ArtistDetailScreen
import com.abn3li.telemusic.ui.library.ArtistSongsScreen
import com.abn3li.telemusic.ui.library.LibraryAlbumsScreen
import com.abn3li.telemusic.ui.library.LibraryArtistsScreen
import com.abn3li.telemusic.ui.library.LibraryCallbacks
import com.abn3li.telemusic.ui.library.LibraryHomeScreen
import com.abn3li.telemusic.ui.library.LibraryLocalMusicScreen
import com.abn3li.telemusic.ui.library.LibraryRecentlyAddedScreen
import com.abn3li.telemusic.ui.library.LibraryYouTubePlaylistsScreen
import com.abn3li.telemusic.ui.library.LibraryPlaylistsScreen
import com.abn3li.telemusic.ui.library.LibrarySongsScreen
import com.abn3li.telemusic.ui.library.LibraryViewModel
import com.abn3li.telemusic.ui.library.PlaylistDetailScreen
import com.abn3li.telemusic.ui.library.SmartPlaylistDetailScreen
import com.abn3li.telemusic.ui.library.SmartPlaylistKind
import com.abn3li.telemusic.ui.nowplaying.LocalMiniPlayerInset
import com.abn3li.telemusic.ui.nowplaying.LocalPlayNext
import com.abn3li.telemusic.ui.library.CollectionPlayback
import com.abn3li.telemusic.ui.library.LocalCollectionPlayback
import com.abn3li.telemusic.ui.nowplaying.NowPlayingViewModel
import com.abn3li.telemusic.ui.nowplaying.PlayerSheetOverlay
import com.abn3li.telemusic.ui.settings.SettingsScreen
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.message.AppMessages

private val LibraryRoutes = setOf(
    Routes.LIBRARY, Routes.LIBRARY_SONGS, Routes.LIBRARY_ALBUMS, Routes.LIBRARY_ARTISTS, Routes.LIBRARY_PLAYLISTS,
    Routes.ALBUM, Routes.ARTIST, Routes.ARTIST_SONGS, Routes.PLAYLIST, Routes.SMART_PLAYLIST,
    Routes.LIBRARY_LOCAL_MUSIC, Routes.LIBRARY_RECENTLY_ADDED, Routes.LIBRARY_YOUTUBE_PLAYLISTS, Routes.LIBRARY_SEARCH
)

object Routes {
    const val ONBOARDING = "onboarding"
    const val HOME = "home"
    const val LIBRARY = "library"
    const val LIBRARY_SONGS = "library/songs"
    const val LIBRARY_ALBUMS = "library/albums"
    const val LIBRARY_ARTISTS = "library/artists"
    const val LIBRARY_PLAYLISTS = "library/playlists"
    const val LIBRARY_LOCAL_MUSIC = "library/local_music"
    const val LIBRARY_RECENTLY_ADDED = "library/recently_added"
    const val LIBRARY_YOUTUBE_PLAYLISTS = "library/youtube_playlists"
    const val LIBRARY_SEARCH = "library/search"
    const val ARTIST_SONGS = "artist_songs/{artist}"
    const val SETTINGS = "settings"
    const val ALBUM = "album/{album}"
    const val ARTIST = "artist/{artist}"
    const val PLAYLIST = "playlist/{id}/{name}"
    const val SMART_PLAYLIST = "smart_playlist/{kind}"
    const val SEARCH = "search"
    const val DISCOVER = "discover"
    const val YOUTUBE_SIGN_IN = "youtube_sign_in"
    const val SPOTIFY_SIGN_IN = "spotify_sign_in"
    const val YOUTUBE_BROWSE = "youtube_browse/{browseId}/{title}/{params}"

    fun album(name: String) = "album/${Uri.encode(name)}"
    fun artist(name: String) = "artist/${Uri.encode(name)}"
    fun artistSongs(name: String) = "artist_songs/${Uri.encode(name)}"
    fun playlist(id: Long, name: String) = "playlist/$id/${Uri.encode(name)}"
    fun smartPlaylist(kind: SmartPlaylistKind) = "smart_playlist/${kind.name}"

    private const val NO_PARAMS = "none"
    fun youtubeBrowse(browseId: String, title: String, params: String?) =
        "youtube_browse/${Uri.encode(browseId)}/${Uri.encode(title)}/${Uri.encode(params ?: NO_PARAMS)}"
}

/**
 * Main application navigation with a floating bottom bar and mini player.
 */
@Composable
fun TgMusicNavGraph(navController: NavHostController = rememberNavController()) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    // The hello screens on the very first start, then always Home. Telegram's API ID/hash are
    // asked for in Settings > Telegram, only when you use it.
    // Decided once: finishing the hello screens must not change the start page mid-session,
    // which would rebuild the whole navigation graph.
    val startDestination = remember { if (app.needsOnboarding()) Routes.ONBOARDING else Routes.HOME }

    // viewModel() (not remember{}) so this survives a config change (rotation) via the Activity's
    // own ViewModelStore - TgMusicNavGraph is composed directly in AppActivity's setContent, so
    // LocalViewModelStoreOwner resolves to the Activity itself. A plain remember{} block is torn
    // down and rebuilt on every Activity recreation (rotation included, unless the manifest
    // handles the config change itself, which this app doesn't), which silently reset song=null
    // and made the MiniPlayer disappear on rotate even though the song was still audibly playing
    // - see NowPlayingViewModel.init{}'s own doc for the other half of this fix (recovering the
    // already-playing song for the still-separate case of a fresh process after being cleared
    // from recents, which a ViewModelStore can't help with since the whole process was killed).
    val playerViewModel = viewModel<NowPlayingViewModel>(
        factory = viewModelFactory {
            initializer {
                NowPlayingViewModel(app.musicRepository, app.playbackController, app.playbackQueue, app.ytDlpRepository, app.applicationContext)
            }
        }
    )

    val libraryViewModel = viewModel<LibraryViewModel>(factory = viewModelFactory {
        initializer { LibraryViewModel(app.musicRepository, app.getSharedPreferences("library_sort", android.content.Context.MODE_PRIVATE)) }
    })

    val playNext: (Long) -> Unit = remember(playerViewModel) { { id -> playerViewModel.playNext(id) } }
    // A Library page is read from the phone before it opens, so it opens whole instead of empty and
    // dark for its first frames. A read that takes longer goes on while the page opens without it.
    val openScope = rememberCoroutineScope()
    val openPage: (String, suspend () -> Unit) -> Unit = remember(navController) {
        var opening: kotlinx.coroutines.Job? = null
        { route, prepare ->
            if (opening?.isActive != true) opening = openScope.launch {
                val from = navController.currentBackStackEntry?.id
                val reading = app.workScope.async { runCatching { prepare() } }
                kotlinx.coroutines.withTimeoutOrNull(PAGE_READ_WAIT_MS) { reading.await() }
                // Not over a page gone to meanwhile (Back, or another tab).
                if (navController.currentBackStackEntry?.id == from) navController.navigate(route)
            }
        }
    }
    val openArtist: (String) -> Unit = remember(openPage) { { artist -> openPage(Routes.artist(artist)) { PageCache.prepareArtist(app, artist) } } }
    val openAlbum: (String) -> Unit = remember(openPage) { { album -> openPage(Routes.album(album)) { PageCache.prepareAlbum(app, album) } } }
    val openPlaylist: (Long, String) -> Unit = remember(openPage) { { id, name -> openPage(Routes.playlist(id, name)) { PageCache.preparePlaylist(app, id) } } }
    val openSmart: (SmartPlaylistKind) -> Unit = remember(openPage) { { kind -> openPage(Routes.smartPlaylist(kind)) { PageCache.prepareSmart(app, kind) } } }
    val openYouTube: (String, String, String?) -> Unit = remember(openPage) { { browseId, title, params ->
        openPage(Routes.youtubeBrowse(browseId, title, params)) { PageCache.prepareYouTube(app, browseId, title) }
    } }
    val openCollection: (com.abn3li.telemusic.data.browse.BrowseCollection) -> Unit = remember(openYouTube) { { c ->
        com.abn3li.telemusic.ui.library.ArtworkTints.hint(c.browseId.startsWith("UC"), c.title, listOfNotNull(c.thumbnailUrl))
        openYouTube(c.browseId, c.title, c.params)
    } }

    val libraryCallbacks = remember(navController, playerViewModel) {
        LibraryCallbacks(
            onBack = { navController.popBackStack() },
            onPlay = { ids, index -> playerViewModel.playFromQueue(ids, index) },
            onPlayCollection = { ids, shuffle -> playerViewModel.playCollection(ids, shuffle) },
            onPlayNext = { id -> playerViewModel.playNext(id) },
            onOpenArtist = openArtist,
            onOpenAlbum = openAlbum,
            onOpenArtistSongs = { artist -> navController.navigate(Routes.artistSongs(artist)) },
            onToggleShuffle = { playerViewModel.toggleShuffle() },
            onTogglePlayPause = { playerViewModel.togglePlayPause() },
            onPlayNextAll = { ids -> playerViewModel.playNext(ids) }
        )
    }

    // YouTube songs (search results, albums, playlists) play through the normal queue as
    // stream-only songs, so Next / Previous move through the whole list.
    val playScope = rememberCoroutineScope()
    val playStreams: (List<BrowseTrack>, Int, Boolean) -> Unit = remember(playerViewModel) {
        { tracks, index, shuffle ->
            // The queue entries are built off the main thread: a playlist of hundreds of songs
            // would otherwise hold up the tap.
            playScope.launch {
                val ids = withContext(Dispatchers.Default) { app.musicRepository.queueIdsForStreams(tracks) }
                if (shuffle) playerViewModel.playCollection(ids, true) else playerViewModel.playFromQueue(ids, index)
            }
        }
    }

    val playerState by playerViewModel.stableUiState.collectAsState()
    // The full player shows its own error line. With it closed, a song that can't play just
    // stopped (offline it spun, then went quiet) - say why here instead.
    val toastContext = LocalContext.current
    LaunchedEffect(playerState.errorMessage) {
        val message = playerState.errorMessage ?: return@LaunchedEffect
        if (!SystemBarsState.playerOpen) AppMessages.show(toastContext, message)
    }
    val playingFrom by playerViewModel.playingFrom.collectAsState()
    val collectionPlayback = remember(playingFrom, playerState.song, playerState.isPlaying, playerState.isShuffleEnabled) {
        CollectionPlayback(
            sourceIds = if (playerState.song != null) playingFrom else emptyList(),
            isPlaying = playerState.isPlaying,
            isShuffled = playerState.isShuffleEnabled,
            currentSongId = playerState.song?.telegramMessageId,
            currentVideoId = playerState.song?.youtubeVideoId
        )
    }

    // Lets the loading screen go once Home's library has been read (not while Home would still
    // flash empty); the hello screens need nothing. Waits for one value, then stops listening.
    LaunchedEffect(Unit) {
        if (startDestination == Routes.HOME) libraryViewModel.home.first { it.loaded }
        app.markFirstScreenReady()
    }

    // "Import and Download All" from Spotify: once the import finishes, queue its songs through
    // the same Download All (and download-location prompt) as the playlist menu.
    val pendingSpotifyDownload by app.spotifyImporter.pendingDownload.collectAsState()
    LaunchedEffect(pendingSpotifyDownload) {
        val playlistId = pendingSpotifyDownload ?: return@LaunchedEffect
        app.spotifyImporter.downloadStarted()
        val songs = app.musicRepository.observeSongsInPlaylist(playlistId).first()
        app.downloadGate.run { libraryViewModel.downloadAllInPlaylist(playlistId, songs) }
    }

    CoverGlowEffect(playerState.song?.listArtwork, LocalPalette.current.isLight)
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route
    val inLibrary = currentRoute in LibraryRoutes
    // Settings hides the tabs while its Spotify page is open.
    var settingsHidesTabs by remember { mutableStateOf(false) }
    // YouTube pages (a playlist, album, artist or category opened from Home or Discover) keep
    // the tabs too, like the Library's own.
    val showBottomBar = inLibrary || currentRoute in listOf(Routes.HOME, Routes.DISCOVER, Routes.SEARCH, Routes.YOUTUBE_BROWSE) ||
        (currentRoute == Routes.SETTINGS && !settingsHidesTabs)

    // The tab lit in the dock. A YouTube page lights the tab it was opened from (Home, Discover,
    // Search or Library), however many YouTube pages deep.
    val dockTab = when {
        inLibrary -> Routes.LIBRARY
        currentRoute == Routes.YOUTUBE_BROWSE -> navController.currentBackStack.value.asReversed()
            .firstNotNullOfOrNull { entry ->
                val route = entry.destination.route
                when {
                    route in LibraryRoutes -> Routes.LIBRARY
                    route == Routes.HOME || route == Routes.DISCOVER || route == Routes.SEARCH -> route
                    else -> null
                }
            } ?: currentRoute
        else -> currentRoute
    }

    val frostedBackdrop = rememberFrostedBackdrop()
    val backdropHost = remember { FrostedBackdropHost() }
    // The player's open/close movement: the page steps back under it, the dock moves with it.
    val playerTransition = remember { com.abn3li.telemusic.ui.nowplaying.PlayerTransition() }
    val searchFocusRequest = rememberSaveable { mutableIntStateOf(0) }
    val navigateTab: (String) -> Unit = { route ->
        if (route == Routes.SEARCH) searchFocusRequest.intValue++
        when {
            // The tab's own page is already showing: nothing to do. (Navigating to it again
            // swapped the page for a new copy, which blanked it and grew it back in from the
            // corner.)
            navController.currentDestination?.route == route -> Unit
            // Home tapped: back to the Home page (a playlist/artist opened from Home
            // sits on top of it).
            route == Routes.HOME -> {
                if (!navController.popBackStack(Routes.HOME, inclusive = false)) {
                    navController.navigate(Routes.HOME) { launchSingleTop = true }
                }
            }
            // Library tapped while inside a Library page or Settings: back to the main Library
            // page - or open it, when the page came from Home and Library isn't open.
            route == Routes.LIBRARY && (inLibrary || currentRoute == Routes.SETTINGS) -> {
                if (!navController.popBackStack(Routes.LIBRARY, inclusive = false)) {
                    navController.navigate(Routes.LIBRARY) {
                        popUpTo(Routes.HOME)
                        launchSingleTop = true
                    }
                }
            }
            currentRoute != route -> navController.navigate(route) {
                popUpTo(Routes.HOME) { saveState = true }
                launchSingleTop = true
                restoreState = true
            }
        }
    }
    val navBarInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    // Scrolling a page down folds the dock; each new page starts with it open.
    val dockThreshold = with(LocalDensity.current) { 40.dp.toPx() }
    val dockCollapse = remember(dockThreshold) { DockCollapse(dockThreshold) }
    LaunchedEffect(currentRoute) {
        dockCollapse.collapsed = false
        com.abn3li.telemusic.crash.CrashTrail.set("Screen", currentRoute ?: "none")
    }
    LaunchedEffect(playerState.song?.telegramMessageId) {
        playerState.song?.let { com.abn3li.telemusic.crash.CrashTrail.note("Song: " + it.title) }
    }
    val floatingInsetExtra = (15.dp - navBarInset).coerceAtLeast(0.dp)
    // Detail pages keep the same floating player, with space reserved only for the visible rows.
    val miniPlayerInset = if (showBottomBar) {
        (if (playerState.song != null) ClassicDockInset else ClassicTabsInset) + floatingInsetExtra
    } else if (playerState.song != null) ClassicMiniPlayerInset + floatingInsetExtra else 0.dp

    androidx.compose.runtime.SideEffect { AppMessages.dockHeight = miniPlayerInset }

    // The pages and the tab bar stay clear of the system bars; only the player (below) draws
    // behind them.
    com.abn3li.telemusic.ui.download.YouTubeContextProvider(
        onOpen = openCollection,
        onPlay = playStreams, onPlayNext = { ids -> playerViewModel.playNext(ids) }
    ) {
    // Behind the page while it steps back under the opening player: its own colour (dimmed with
    // it), so the edges it uncovers blend in - black there showed as a black band.
    val pageBackground = LocalPalette.current.background
    Box(Modifier.fillMaxSize().drawBehind {
        if (playerTransition.expansion.value.isPartlyOpen()) drawRect(pageBackground)
    }) {
      // The status bar's gap is kept on the pages themselves (below), not here: the Scaffold clips
      // to its own bounds, and an artist / album / playlist page draws its artwork up behind
      // the status bar.
      val barsInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
      Box(Modifier.fillMaxSize()
          .graphicsLayer {
              // The page steps back a little as the player grows over it (a layer move, nothing
              // drawn again). Fully under the open (opaque) player it is not drawn at all:
              // drawing it anyway, frosted glass and all, put ~9 ms of GPU work in every player
              // frame - past a 120 Hz frame.
              val e = playerTransition.expansion.value
              alpha = if (e >= FULLY_OPEN) 0f else 1f
              if (e.isPartlyOpen()) {
                  val scale = 1f - PAGE_STEP_BACK * e
                  scaleX = scale
                  scaleY = scale
                  // Pinned at the top, so no band opens above it.
                  transformOrigin = TransformOrigin(0.5f, 0f)
                  shape = RoundedCornerShape(PageCorner * e)
                  clip = true
                  // One cached picture while it moves: the page is not drawn again every frame.
                  compositingStrategy = CompositingStrategy.Offscreen
              } else {
                  scaleX = 1f
                  scaleY = 1f
                  clip = false
                  compositingStrategy = CompositingStrategy.Auto
              }
          }
          .windowInsetsPadding(barsInsets.only(WindowInsetsSides.Horizontal))) {
        Scaffold(
            contentWindowInsets = WindowInsets(0),
            modifier = Modifier.then(
                // Pages with a frosted header already record their content. Reuse it for the
                // dock; capturing the whole Scaffold again also replayed the header's blur.
                if (backdropHost.active == null && (showBottomBar || playerState.song != null) && !SystemBarsState.playerOpen) Modifier.frostedBackdropSource(frostedBackdrop, LocalPalette.current.background)
                else Modifier
            )
        ) { innerPadding ->
            val keptSongs by (LocalContext.current.applicationContext as com.abn3li.telemusic.TgMusicApp).musicRepository.keptSongs.collectAsState()
            CompositionLocalProvider(
                LocalMiniPlayerInset provides miniPlayerInset,
                LocalFrostedBackdropHost provides backdropHost,
                LocalFrostedDockVisible provides (showBottomBar || playerState.song != null),
                LocalPlayNext provides playNext,
                LocalCollectionPlayback provides collectionPlayback,
                com.abn3li.telemusic.ui.library.LocalKeptSongs provides keptSongs
            ) {
            NavHost(
                navController = navController,
                startDestination = startDestination,
                // No edge effect: the page just stops at its ends. (Android's stretch stays off -
                // Samsung's renderer crashed with it - and the custom bounce that replaced it got
                // in the way of touches and of Home's pull to refresh.)
                modifier = Modifier.padding(innerPadding).windowInsetsPadding(barsInsets.only(WindowInsetsSides.Top))
                    .nestedScroll(dockCollapse),
                enterTransition = { EnterTransition.None },
                exitTransition = { ExitTransition.None },
                popEnterTransition = { EnterTransition.None },
                popExitTransition = { ExitTransition.None },
                // No size transform: it clips both pages to the NavHost while they swap, cutting
                // off the strip they draw behind the status bar - that strip blinked black.
                sizeTransform = { null }
            ) {
                composable(Routes.ONBOARDING) {
                    OnboardingScreen(onFinished = {
                        navController.navigate(Routes.HOME) { popUpTo(Routes.ONBOARDING) { inclusive = true } }
                    })
                }
                composable(Routes.HOME) {
                    HomeScreen(
                        viewModel = libraryViewModel,
                        callbacks = libraryCallbacks,
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenCollection = openCollection,
                        onPlayTracks = { tracks, index -> playStreams(tracks, index, false) }
                    )
                }
                composable(Routes.DISCOVER) {
                    DiscoverScreen(
                        onOpenCollection = openCollection,
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) }
                    )
                }
                composable(Routes.SEARCH) {
                    SearchScreen(
                        libraryViewModel = libraryViewModel,
                        callbacks = libraryCallbacks,
                        onOpenPlaylist = openPlaylist,
                        onOpenCollection = openCollection,
                        onPlayTracks = playStreams,
                        focusRequest = searchFocusRequest.intValue
                    )
                }
                composable(Routes.LIBRARY) {
                    LibraryHomeScreen(
                        viewModel = libraryViewModel,
                        callbacks = libraryCallbacks,
                        onOpenSearch = { navController.navigate(Routes.LIBRARY_SEARCH) },
                        onOpenSongs = { navController.navigate(Routes.LIBRARY_SONGS) },
                        onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                        onOpenPlaylist = openPlaylist,
                        onOpenSmartPlaylist = openSmart,
                        onOpenDownloads = { openSmart(SmartPlaylistKind.DOWNLOADED) },
                        onOpenLocalMusic = { navController.navigate(Routes.LIBRARY_LOCAL_MUSIC) },
                        onOpenRecentlyAdded = { navController.navigate(Routes.LIBRARY_RECENTLY_ADDED) },
                        onOpenYouTubePlaylist = openYouTube
                    )
                }
                composable(Routes.LIBRARY_YOUTUBE_PLAYLISTS) {
                    LibraryYouTubePlaylistsScreen(libraryCallbacks.onBack) { browseId, title, params ->
                        openYouTube(browseId, title, params)
                    }
                }
                composable(Routes.LIBRARY_LOCAL_MUSIC) {
                    LibraryLocalMusicScreen(libraryViewModel, libraryCallbacks)
                }
                composable(Routes.LIBRARY_RECENTLY_ADDED) {
                    LibraryRecentlyAddedScreen(libraryViewModel, libraryCallbacks)
                }
                composable(Routes.LIBRARY_SEARCH) {
                    SearchScreen(
                        libraryViewModel = libraryViewModel,
                        callbacks = libraryCallbacks,
                        onOpenPlaylist = openPlaylist,
                        onOpenCollection = openCollection,
                        onPlayTracks = playStreams,
                        startInLibrary = true
                    )
                }
                composable(Routes.LIBRARY_SONGS) {
                    LibrarySongsScreen(
                        viewModel = libraryViewModel,
                        onBack = libraryCallbacks.onBack,
                        onPlay = libraryCallbacks.onPlay,
                        onPlayCollection = libraryCallbacks.onPlayCollection,
                        onPlayNext = libraryCallbacks.onPlayNext,
                        onOpenArtist = libraryCallbacks.onOpenArtist,
                        onOpenAlbum = libraryCallbacks.onOpenAlbum
                    )
                }
                composable(Routes.LIBRARY_ALBUMS) {
                    LibraryAlbumsScreen(libraryViewModel, libraryCallbacks.onBack, libraryCallbacks.onOpenAlbum)
                }
                composable(Routes.LIBRARY_ARTISTS) {
                    LibraryArtistsScreen(libraryViewModel, libraryCallbacks.onBack, libraryCallbacks.onOpenArtist)
                }
                composable(Routes.LIBRARY_PLAYLISTS) {
                    LibraryPlaylistsScreen(
                        viewModel = libraryViewModel,
                        onBack = libraryCallbacks.onBack,
                        onOpenPlaylist = openPlaylist,
                        onOpenSmartPlaylist = openSmart,
                        onOpenYouTubePlaylist = openYouTube
                    )
                }
                composable(Routes.YOUTUBE_BROWSE) { backStackEntry ->
                    val browseId = backStackEntry.arguments?.getString("browseId")?.let { Uri.decode(it) } ?: ""
                    val title = backStackEntry.arguments?.getString("title")?.let { Uri.decode(it) } ?: ""
                    val params = backStackEntry.arguments?.getString("params")?.let { Uri.decode(it) }?.takeIf { it.isNotBlank() && it != "none" }
                    CompositionLocalProvider(com.abn3li.telemusic.ui.library.LocalPageTint provides com.abn3li.telemusic.ui.library.rememberPageTint()) {
                    BrowseCollectionScreen(
                        title = title,
                        browseId = browseId,
                        params = params,
                        onBack = { navController.popBackStack() },
                        onOpenCollection = openCollection,
                        onPlayTracks = playStreams,
                        onPlayNext = { track ->
                            playerViewModel.playNext(app.musicRepository.queueIdsForStreams(listOf(track)).first())
                            AppMessages.show(app, "Playing next")
                        },
                        libraryViewModel = libraryViewModel,
                        libraryCallbacks = libraryCallbacks
                    )
                    }
                }
                composable(Routes.YOUTUBE_SIGN_IN) {
                    com.abn3li.telemusic.ui.youtube.YouTubeSignInScreen(onDone = { navController.popBackStack() })
                }
                composable(Routes.SPOTIFY_SIGN_IN) {
                    com.abn3li.telemusic.ui.spotify.SpotifySignInScreen(onDone = { navController.popBackStack() })
                }
                composable(Routes.SETTINGS) {
                    SettingsScreen(
                        onOpenSpotifyPlaylist = openPlaylist,
                        onYouTubeSignIn = { navController.navigate(Routes.YOUTUBE_SIGN_IN) },
                        onSpotifySignIn = { navController.navigate(Routes.SPOTIFY_SIGN_IN) },
                        onTabsHidden = { settingsHidesTabs = it },
                        onBack = { navController.popBackStack() },
                        onLoggedOut = {
                            navController.navigate(Routes.HOME) { popUpTo(0) { inclusive = true } }
                        }
                    )
                }
                composable(Routes.ALBUM) { backStackEntry ->
                    val album = backStackEntry.arguments?.getString("album")?.let { Uri.decode(it) } ?: ""
                    AlbumDetailScreen(album, libraryViewModel, libraryCallbacks)
                }
                composable(Routes.ARTIST) { backStackEntry ->
                    val artist = backStackEntry.arguments?.getString("artist")?.let { Uri.decode(it) } ?: ""
                    ArtistDetailScreen(artist, libraryViewModel, libraryCallbacks)
                }
                composable(Routes.ARTIST_SONGS) { backStackEntry ->
                    val artist = backStackEntry.arguments?.getString("artist")?.let { Uri.decode(it) } ?: ""
                    ArtistSongsScreen(artist, libraryViewModel, libraryCallbacks)
                }
                composable(Routes.PLAYLIST) { backStackEntry ->
                    val id = backStackEntry.arguments?.getString("id")?.toLongOrNull() ?: 0L
                    val name = backStackEntry.arguments?.getString("name")?.let { Uri.decode(it) } ?: "Playlist"
                    PlaylistDetailScreen(id, name, libraryViewModel, libraryCallbacks)
                }
                composable(Routes.SMART_PLAYLIST) { backStackEntry ->
                    val kind = backStackEntry.arguments?.getString("kind")
                        ?.let { runCatching { SmartPlaylistKind.valueOf(it) }.getOrNull() } ?: SmartPlaylistKind.LIKED
                    SmartPlaylistDetailScreen(kind, libraryViewModel, libraryCallbacks)
                }
            }
            }
        }

        DownloadLocationPrompt(app)
      }
        // A soft shade under the see-through navigation bar, so its handle stays visible over
        // bright pictures. Only as tall as the bar, under the dock and the player.
        val navBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(navBarHeight + 12.dp)
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.4f)))))
        // The page darkens as the player grows over it, and takes no taps meanwhile (they would
        // land on the page and the faded tabs around the card).
        val playerMoving by remember { derivedStateOf { playerTransition.expansion.value.isPartlyOpen() } }
        Box(Modifier.fillMaxSize()
            .then(if (playerMoving) Modifier.pointerInput(Unit) {
                awaitPointerEventScope { while (true) awaitPointerEvent().changes.forEach { it.consume() } }
            } else Modifier)
            .drawBehind {
                val progress = playerTransition.expansion.value
                if (progress.isPartlyOpen()) drawRect(Color.Black.copy(alpha = 0.55f * progress))
            })

        PlayerSheetOverlay(
            viewModel = playerViewModel,
            transition = playerTransition,
            // A YouTube song opens its artist's YouTube Music page (found from the song itself);
            // a Telegram or imported song the library's artist page, where those songs are.
            onOpenArtist = { artist ->
                val song = playerState.song
                val videoId = song?.youtubeVideoId?.takeIf { !song.isLocalImport }
                if (videoId != null) {
                    navController.navigate(Routes.youtubeBrowse(
                        com.abn3li.telemusic.repository.DiscoveryRepository.ARTIST_OF_PREFIX + videoId, artist, artist))
                } else openArtist(artist)
            },
            onOpenAlbum = openAlbum,
            miniPlayerContent = { state, expand, miniModifier ->
                ClassicDock(
                    currentRoute = dockTab,
                    onNavigate = navigateTab,
                    backdrop = backdropHost.active ?: frostedBackdrop,
                    backdropBelow = backdropHost.below,
                    state = state,
                    bottomInset = navBarInset,
                    onExpand = expand,
                    onPlayPause = { playerViewModel.togglePlayPause() },
                    onNext = { playerViewModel.nextSong() },
                    onPrevious = { playerViewModel.previousSong() },
                    transition = playerTransition,
                    showTabs = showBottomBar,
                    collapse = dockCollapse,
                    modifier = miniModifier.windowInsetsPadding(barsInsets.only(WindowInsetsSides.Horizontal))
                )
            },
            modifier = Modifier.fillMaxSize()
        )
    }
    }
}

/** The one-time "where should downloads go?" question, shown the first time any download is
 * started (see DownloadLocationGate). Nothing here runs until a download is actually waiting. */
@Composable
private fun DownloadLocationPrompt(app: TgMusicApp) {
    val gate = app.downloadGate
    val pending by gate.pending.collectAsState()
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri == null) {
            gate.cancel()
        } else {
            gate.useFolder(app.contentResolver, treeUri)
        }
    }
    if (pending != null) {
        AppAlert(
            title = "Where should downloads go?",
            message = "A folder keeps one copy of each song where your file manager and other music apps can see it. App Storage keeps them private to TeleMusic. You can change this in Settings.",
            onDismiss = gate::cancel,
            actions = listOf(
                AlertAction("Choose Folder", bold = true) { folderPicker.launch(null) },
                AlertAction("App Storage", onClick = gate::chooseAppStorage),
                AlertAction("Cancel", onClick = gate::cancel)
            )
        )
    }
}

// The player's expansion at which it covers the whole screen (see the page layer above).
private const val FULLY_OPEN = 0.999f
// How far the page steps back (shrinks) under the open player, and its corners meanwhile.
private const val PAGE_STEP_BACK = 0.08f
private val PageCorner = 22.dp

/** Between closed and fully open: the page and its dimming behind the player are on screen. */
private fun Float.isPartlyOpen() = this > 0.001f && this < FULLY_OPEN

/** How long opening a Library page waits for its songs and colour. */
private const val PAGE_READ_WAIT_MS = 200L
