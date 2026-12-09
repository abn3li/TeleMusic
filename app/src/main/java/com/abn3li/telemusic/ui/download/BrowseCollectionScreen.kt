package com.abn3li.telemusic.ui.download

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.LaunchedEffect
import com.abn3li.telemusic.ui.library.LibrarySortMenu
import com.abn3li.telemusic.ui.library.LibrarySubmenu
import com.abn3li.telemusic.ui.library.LibraryMenuItem
import com.abn3li.telemusic.ui.library.LibraryMenuDivider
import com.abn3li.telemusic.ui.library.LibraryMenuGroupGap
import com.abn3li.telemusic.ui.library.AlertTextField
import com.abn3li.telemusic.ui.library.label
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Delete
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.activity.compose.BackHandler
import com.abn3li.telemusic.ui.library.AppAlert
import com.abn3li.telemusic.ui.library.AlertAction
import androidx.compose.ui.platform.LocalDensity
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import com.abn3li.telemusic.ui.library.rowEntrance
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.ArtistPage
import com.abn3li.telemusic.data.browse.BrowseCollection
import com.abn3li.telemusic.data.browse.BrowseKind
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.data.browse.FULL_ARTWORK_SIZE
import com.abn3li.telemusic.data.browse.googleArtworkAtSize
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.ui.library.CoverTile
import com.abn3li.telemusic.ui.library.feedArtworkBorder
import com.abn3li.telemusic.ui.library.LargeTitleGrid
import com.abn3li.telemusic.ui.library.LargeTitleList
import com.abn3li.telemusic.ui.library.HomeSectionHeader
import com.abn3li.telemusic.ui.library.LibraryDivider

/**
 * One YouTube page - an album, playlist, chart or artist opened from Discovery or search, laid
 * out like an artist's page (see ArtistHeroLayout): the cover, title and buttons up top. The
 * tracks come from a real browse call; Play streams, Download feeds the same yt-dlp flow as
 * search, and Import to Library makes the page a library playlist.
 */
@Composable
fun BrowseCollectionScreen(
    title: String,
    browseId: String,
    params: String?,
    onBack: () -> Unit,
    onOpenCollection: (BrowseCollection) -> Unit,
    // Plays [tracks] as the queue from [index] (shuffled when [shuffle]) - see NavGraph.
    onPlayTracks: (tracks: List<BrowseTrack>, index: Int, shuffle: Boolean) -> Unit,
    onPlayNext: (BrowseTrack) -> Unit,
    // For an artist page's In Your Library section: the artist's songs kept in the app.
    libraryViewModel: com.abn3li.telemusic.ui.library.LibraryViewModel? = null,
    libraryCallbacks: com.abn3li.telemusic.ui.library.LibraryCallbacks? = null
) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    // viewModel(), not remember{}: cleared with this screen's back-stack entry, and kept across
    // rotation.
    val viewModel = viewModel<BrowseCollectionViewModel>(
        key = "browse:$browseId:$params",
        factory = viewModelFactory {
            initializer {
                BrowseCollectionViewModel(
                    app.applicationContext, title, browseId, params,
                    app.discoveryRepository, app.ytDlpRepository, app.musicRepository, app.settingsStore, app.workScope
                )
            }
        }
    )
    val state by viewModel.uiState.collectAsState()
    val artistPage = browseId.startsWith("UC") || browseId.startsWith(com.abn3li.telemusic.repository.DiscoveryRepository.ARTIST_OF_PREFIX)
    val tintHint = remember(title, artistPage) { com.abn3li.telemusic.ui.library.ArtworkTints.hintFor(artistPage, title) }
    // Once the page's own picture is known, the next visit starts on its colour.
    val heroPhoto = state.artist?.thumbnailUrl ?: state.header?.thumbnailUrl
    androidx.compose.runtime.LaunchedEffect(heroPhoto) {
        // Not for an artist: its page shows the tile's profile photo, which the wide banner would replace.
        if (!artistPage && tintHint != null && heroPhoto != null) com.abn3li.telemusic.ui.library.ArtworkTints.settle(artistPage, title, heroPhoto)
    }
    val onDownload: (BrowseTrack) -> Unit = { track -> app.downloadGate.run { viewModel.onDownloadClick(track) } }
    state.downloadConflict?.let { conflict -> DownloadAnywayPrompt(conflict, viewModel::dismissDownloadConflict) }

    state.artist?.let { artist ->
        ArtistHeroPage(artist, browseId, state, onBack, onOpenCollection, onPlayTracks, onPlayNext, onDownload, libraryViewModel, libraryCallbacks,
            onKept = viewModel::markTelegramCopies, tintHint = tintHint)
        return
    }
    // A category still loading: its own page - the title and shelves - not the album one.
    if (state.isLoading && browseId.startsWith(com.abn3li.telemusic.data.browse.InnertubeBrowseClient.GENRES_BROWSE_ID)) {
        LargeTitleList(title = title, onBack = onBack) {
            item("loading") { Column { com.abn3li.telemusic.ui.library.SkeletonShelf(tile = 142.dp); com.abn3li.telemusic.ui.library.SkeletonShelf(tile = 142.dp) } }
        }
        return
    }
    // An artist (a channel id) still loading: the artist page's own frame, not the album one.
    if (state.isLoading && (browseId.startsWith("UC") || browseId.startsWith(com.abn3li.telemusic.repository.DiscoveryRepository.ARTIST_OF_PREFIX))) {
        ArtistHeroLayout(
            name = title, photoUrl = null, loaded = false, canPlay = false, tintHint = tintHint,
            onShuffle = {}, onPlay = {}, onAllSongs = null, onBack = onBack
        ) { _, _ -> item("loading") { CenteredSpinner() } }
        return
    }

    // Categories can return songs beside playlists, albums and artists. Keep all of them
    // visible; a playlist/album with its own header keeps the existing track-list layout.
    val isCategory = browseId.startsWith(com.abn3li.telemusic.data.browse.InnertubeBrowseClient.GENRES_BROWSE_ID)
    if (state.collections.isNotEmpty() && state.tracks.isNotEmpty() && (isCategory || state.header == null)) {
        MixedBrowsePage(state, onBack, onOpenCollection, onPlayTracks, onDownload)
        return
    }

    // A page of cards and no songs (a genre's playlists, say): a grid, like the library's.
    if (state.collections.isNotEmpty() && state.tracks.isEmpty()) {
        LargeTitleGrid(title = state.title, onBack = onBack) {
            items(state.collections, key = { it.browseId + ":" + it.params.orEmpty() }) { collection ->
                Column(Modifier.fillMaxWidth().youtubeCollectionActions(collection) { onOpenCollection(collection) }) {
                    Thumbnail(collection.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f), corner = 7, requestPx = 300)
                    Spacer(Modifier.height(4.dp))
                    Text(collection.title, color = ink.copy(alpha = 0.9f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    collection.subtitle?.let {
                        Text(it, color = ink.copy(alpha = 0.6f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        return
    }

    val header = state.header
    val sort = state.sort
    val tracks = remember(state.tracks, sort) {
        when (sort) {
            PlaylistSort.PLAYLIST -> state.tracks
            PlaylistSort.TITLE -> state.tracks.sortedBy { it.title.lowercase() }
            PlaylistSort.ARTIST -> state.tracks.sortedWith(compareBy({ it.artist.lowercase() }, { it.title.lowercase() }))
            PlaylistSort.LENGTH -> state.tracks.sortedBy { it.durationSeconds }
        }
    }
    val isAlbum = header?.subtitle?.let { it.startsWith("Album") || it.startsWith("Single") || it.startsWith("EP") } == true
    val cover = header?.thumbnailUrl
        ?: googleArtworkAtSize(tracks.firstOrNull { !it.thumbnailUrl.isNullOrEmpty() }?.thumbnailUrl, FULL_ARTWORK_SIZE)
    val artistName = header?.artist
    val artistId = header?.artistBrowseId

    val pageTitle = header?.title ?: state.title
    var chooseImport by remember { mutableStateOf(false) }
    // An album brought in as an album is one the user keeps: it shows in the Library.
    val savedName = state.header?.title ?: state.title
    LaunchedEffect(state.importedAsAlbum) {
        if (state.importedAsAlbum) com.abn3li.telemusic.ui.library.LibraryFollows.setSaved(app, savedName, true,
            artist = state.header?.artist, youtubeId = browseId, coverUrl = state.header?.thumbnailUrl)
    }
    // The album's songs kept in the app, for its In Your Library part.
    val keptAlbum by remember(pageTitle) {
        app.musicRepository.observeSongsByAlbum(pageTitle, com.abn3li.telemusic.repository.SortField.TITLE, true, true)
    }.collectAsState(initial = emptyList())
    // The album's songs you have from Telegram are marked in it (and play from Telegram), even
    // when the file's artist is spelled differently: within one album the title is enough.
    LaunchedEffect(keptAlbum, state.tracks) {
        if (isAlbum && keptAlbum.isNotEmpty() && state.tracks.isNotEmpty()) viewModel.markTelegramCopies(keptAlbum)
    }
    val keptActions = if (libraryViewModel != null && libraryCallbacks != null)
        com.abn3li.telemusic.ui.library.rememberLibrarySongActions(libraryViewModel, libraryCallbacks.onPlayNext,
            libraryCallbacks.onOpenArtist, libraryCallbacks.onOpenAlbum) else null
    val albumSaved = com.abn3li.telemusic.ui.library.AccountLibrary.albums(app).collectAsState().value.any { it.browseId == browseId || it.title.equals(pageTitle, true) } ||
        com.abn3li.telemusic.ui.library.LibraryFollows.albums(app).collectAsState().value.any { it.title.equals(pageTitle, true) }
    val progress = state.importProgress
    val imported = state.importedPlaylistId != null || state.importedAsAlbum
    val canEdit = app.settingsStore.sync.collectAsState().value.playlistsEditable
    val signedIn = app.youtubeAccount.state.collectAsState().value.signedIn
    // The account's own playlist can be changed; someone else's can be saved in its library.
    val account = state.account?.takeIf { signedIn && canEdit }
    // Liked Songs and Episodes for Later are YouTube's own lists: never renamed, deleted or saved.
    val builtIn = browseId == "VLLM" || browseId == "VLSE"
    val own = account?.own == true && !builtIn
    val savable = account != null && !own && !builtIn && account.saved != null
    val playlistPage = browseId.startsWith("VL")
    // An album is known by its id before it loads: the page keeps the album's shape from the start.
    val albumPage = isAlbum || browseId.startsWith("MPREb")
    var renaming by remember { mutableStateOf<String?>(null) }
    var confirmDelete by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val clipboard = androidx.compose.ui.platform.LocalClipboardManager.current
    val link = "https://music.youtube.com/playlist?list=${android.net.Uri.encode(browseId.removePrefix("VL"))}"
    val removeTrack = remember(viewModel, canEdit) { if (canEdit) { track: BrowseTrack -> viewModel.removeFromPlaylist(track, app.youtubeLibrary) } else null }
    androidx.compose.runtime.CompositionLocalProvider(LocalRemoveFromYouTubePlaylist provides removeTrack) {
    ArtistHeroLayout(
        name = pageTitle,
        photoUrl = cover,
        tintHint = tintHint,
        loaded = !state.isLoading,
        coverHero = playlistPage || albumPage,
        placeholder = if (isAlbum) Icons.Rounded.Album else Icons.AutoMirrored.Rounded.QueueMusic,
        // An album's artist line keeps its place while it loads, so the title doesn't move.
        subtitle = artistName ?: if (albumPage && state.isLoading) "" else null,
        onSubtitleClick = if (artistName != null && artistId != null) {
            { onOpenCollection(BrowseCollection(artistId, null, artistName, null, null, BrowseKind.ARTIST)) }
        } else null,
        // An album's song count and length are in its footer, under the songs.
        detail = listOfNotNull(header?.subtitle, header?.detail?.takeIf { !albumPage || tracks.isEmpty() }).joinToString(" · ")
            .ifBlank { if (state.isLoading) "" else "${tracks.size} ${if (tracks.size == 1) "Song" else "Songs"}" },
        canPlay = tracks.isNotEmpty(),
        onShuffle = { onPlayTracks(tracks, tracks.indices.random(), true) },
        onPlay = { onPlayTracks(tracks, 0, false) },
        onAllSongs = null,
        onBack = onBack,
        pillPlay = true,
        // Import to Library: a tick once it's in, a spinner while the songs go in. An album can go
        // in as an album (Library > Albums) or as a playlist.
        trailing = {
            RoundGlassButton(
                if (imported) Icons.Rounded.Check else Icons.Rounded.LibraryAdd,
                if (imported) "Imported to Library" else "Import to Library",
                enabled = tracks.isNotEmpty(),
                loading = progress != null,
                done = imported
            ) {
                if (isAlbum) chooseImport = true else viewModel.importToLibrary()
            }
        },
        searchHint = "Search in $pageTitle",
        // Import is in the menu there.
        // Search beside Play on albums too: an album is added to the Library from its ••• menu,
        // so the old Import button there is gone.
        searchBesidePlay = playlistPage || albumPage,
        menu = if (!playlistPage) {
            if (!albumPage) null else { close ->
                LibraryMenuItem(if (albumSaved) "Remove from Library" else "Add to Library",
                    if (albumSaved) Icons.Rounded.Check else Icons.Rounded.LibraryAdd, enabled = !state.isLoading) {
                    com.abn3li.telemusic.ui.library.LibraryFollows.setSaved(app, pageTitle, !albumSaved,
                        artist = artistName, youtubeId = browseId, coverUrl = cover)
                    com.abn3li.telemusic.ui.library.AccountLibrary.sendAlbum(app, pageTitle, artistName, browseId, state.albumPlaylistId, !albumSaved)
                    close()
                }
            }
        } else { close ->
            LibrarySortMenu(sort.label, gapBefore = false) {
                PlaylistSort.entries.forEachIndexed { index, option ->
                    if (index > 0) LibraryMenuDivider()
                    LibraryMenuItem(option.label, null, checked = sort == option) { viewModel.setSort(option); close() }
                }
            }
            LibraryMenuGroupGap()
            if (own) {
                LibraryMenuItem("Rename", Icons.Rounded.Edit) { renaming = pageTitle; close() }
                LibraryMenuDivider()
                val privacy = account?.privacy
                LibrarySubmenu("Who Can See It", privacy?.label ?: "", gapBefore = false) {
                    com.abn3li.telemusic.data.settings.PlaylistPrivacy.entries.forEachIndexed { index, option ->
                        if (index > 0) LibraryMenuDivider()
                        LibraryMenuItem(option.label, null, checked = privacy == option) {
                            if (privacy != option) viewModel.setPrivacy(option, app.youtubeLibrary)
                            close()
                        }
                    }
                }
                LibraryMenuDivider()
            }
            if (savable) {
                val saved = account?.saved == true
                LibraryMenuItem(if (saved) "Remove from YouTube Library" else "Save to YouTube Library",
                    if (saved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder) { viewModel.setSaved(!saved, app.youtubeLibrary); close() }
                LibraryMenuDivider()
            }
            LibraryMenuItem(if (imported) "Imported to App Library" else "Import to App Library", Icons.Rounded.LibraryAdd,
                enabled = !imported && progress == null && tracks.isNotEmpty()) { viewModel.importToLibrary(); close() }
            LibraryMenuDivider()
            LibraryMenuItem("Copy Link", Icons.Rounded.Link) {
                clipboard.setText(androidx.compose.ui.text.AnnotatedString(link))
                android.widget.Toast.makeText(context, "Link copied", android.widget.Toast.LENGTH_SHORT).show()
                close()
            }
            LibraryMenuDivider()
            LibraryMenuItem("Share", Icons.Rounded.Share) {
                close()
                runCatching {
                    context.startActivity(android.content.Intent.createChooser(android.content.Intent(android.content.Intent.ACTION_SEND)
                        .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, link), pageTitle)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            if (own) {
                LibraryMenuGroupGap()
                LibraryMenuItem("Delete Playlist", Icons.Rounded.Delete, destructive = true) { confirmDelete = true; close() }
            }
        }
    ) { searching, query ->
        if (searching) {
            val found = if (query.isBlank()) tracks else tracks.filter { it.title.contains(query, true) || it.artist.contains(query, true) }
            if (found.isEmpty() && query.isNotBlank()) item("no_results") { NoResults() }
            trackRows(found, state, onPlayTracks, onPlayNext, onDownload)
            return@ArtistHeroLayout
        }
        if (state.isLoading) item("loading") { CenteredSpinner() }
        if (!state.isLoading && tracks.isEmpty()) {
            item("empty") {
                Text(
                    state.errorMessage ?: "Nothing here",
                    color = ink.copy(alpha = 0.55f),
                    fontSize = 15.sp,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)
                )
            }
        }
        if (progress != null) {
            item("import_progress") {
                Text(
                    "Importing ${progress.first}/${progress.second}…",
                    color = ink.copy(alpha = 0.6f),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )
            }
        }
        // Your own copies first; then the whole album, yours marked in it.
        if (isAlbum && keptAlbum.isNotEmpty() && keptActions != null && libraryCallbacks != null) {
            val keptIds = keptAlbum.map { it.telegramMessageId }
            item("library_header") {
                Text("In Your Library", color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 8.dp))
            }
            keptAlbum.forEachIndexed { index, song ->
                item("library_${song.telegramMessageId}") {
                    androidx.compose.runtime.CompositionLocalProvider(com.abn3li.telemusic.ui.library.LocalSongSourceMark provides { s -> listOf(com.abn3li.telemusic.ui.library.songSourceMark(s)) }) {
                        com.abn3li.telemusic.ui.library.LibrarySongRow(song = song, actions = keptActions,
                        onClick = { libraryCallbacks.onPlay(keptIds, index) },
                        subtitle = when {
                            song.telegramFileId != 0 -> "Telegram"
                            song.isLocalImport -> "On this phone"
                            song.isExplicitDownload -> "Downloaded"
                            else -> "In your library"
                        },
                        horizontalPadding = 18.dp, showDownloadMark = false)
                    }
                }
            }
        }
        if (isAlbum && keptAlbum.isNotEmpty() && keptActions != null && libraryCallbacks != null && tracks.isNotEmpty()) {
            item("all_songs_header") {
                Text("All Songs", color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 24.dp, bottom = 8.dp))
            }
        }
        trackRows(tracks, state, onPlayTracks, onPlayNext, onDownload, numbered = albumPage)
        // An album ends with its year, song count and length, then the artist's other releases.
        if (albumPage && !state.isLoading && tracks.isNotEmpty()) {
            val year = header?.subtitle?.let { Regex("""\b(19|20)\d{2}\b""").find(it)?.value }
            val length = header?.detail?.replace(" • ", ", ")
            val lines = listOfNotNull(year, length)
            item("album_footer") {
                // More by is fetched only once someone reaches the end of the album.
                LaunchedEffect(Unit) { viewModel.loadMoreBy() }
                if (lines.isNotEmpty()) Text(lines.joinToString("\n"), color = ink.copy(alpha = 0.55f), fontSize = 13.sp, lineHeight = 18.sp,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp))
            }
            if (state.moreBy.isNotEmpty()) {
                item("more_by_header") {
                    com.abn3li.telemusic.ui.library.SectionHeader(artistName?.let { "More by $it" } ?: "More Albums", null)
                }
                item("more_by") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                        items(state.moreBy, key = { it.browseId }) { card -> CollectionCard(card) { onOpenCollection(card) } }
                    }
                }
            }
        }
    }
    }
    renaming?.let { name ->
        AppAlert(
            title = "Rename Playlist",
            message = "The new name shows on YouTube too.",
            onDismiss = { renaming = null },
            actions = listOf(
                AlertAction("Cancel") { renaming = null },
                AlertAction("Save", bold = true, enabled = name.isNotBlank() && name.trim() != pageTitle) {
                    viewModel.rename(name.trim(), app.youtubeLibrary); renaming = null
                }
            )
        ) { AlertTextField(name, { renaming = it }, "Playlist name") }
    }
    if (confirmDelete) AppAlert(
        title = "Delete \"$pageTitle\"?",
        message = "It's deleted from your YouTube account. Your songs stay in the app.",
        onDismiss = { confirmDelete = false },
        actions = listOf(
            AlertAction("Cancel") { confirmDelete = false },
            AlertAction("Delete", bold = true, destructive = true) { confirmDelete = false; viewModel.delete(app.youtubeLibrary, onBack) }
        )
    )
    if (chooseImport) AppAlert(
        title = "Import to Library",
        message = "Save \"$pageTitle\" as an album, or as a playlist.",
        onDismiss = { chooseImport = false },
        actions = listOf(
            AlertAction("As Album", bold = true) { chooseImport = false; viewModel.importToLibrary(asAlbum = true) },
            AlertAction("As Playlist") { chooseImport = false; viewModel.importToLibrary(asAlbum = false) },
            AlertAction("Cancel") { chooseImport = false }
        )
    )
}

@Composable
internal fun MixedBrowsePage(
    state: BrowseCollectionUiState,
    onBack: () -> Unit,
    onOpenCollection: (BrowseCollection) -> Unit,
    onPlayTracks: (List<BrowseTrack>, Int, Boolean) -> Unit,
    onDownload: (BrowseTrack) -> Unit
) {
    val groups = remember(state.collections) { state.collections.groupBy { it.kind } }
    var expandedSection by rememberSaveable { mutableStateOf<BrowseSection?>(null) }
    val section = expandedSection
    val pageStates = rememberSaveableStateHolder()
    BackHandler(section != null) { expandedSection = null }
    // Opening the complete section uses the content already loaded. Keep each page's scroll
    // position so returning to the preview does not jump back to the top.
    pageStates.SaveableStateProvider(section?.name ?: "overview") {
        if (section != null) {
            LargeTitleGrid(title = section.title, onBack = { expandedSection = null }) {
                if (section == BrowseSection.SONGS) {
                    itemsIndexed(state.tracks, key = { _, track -> track.videoId }) { index, track ->
                        BrowseSongCard(track, Modifier.fillMaxWidth(), { onDownload(track) }) {
                            onPlayTracks(state.tracks, index, false)
                        }
                    }
                } else {
                    items(section.kind?.let { groups[it] }.orEmpty(), key = { it.browseId + ":" + it.params.orEmpty() }) { card ->
                        CollectionCard(card, artworkBorder = true, modifier = Modifier.fillMaxWidth()) { onOpenCollection(card) }
                    }
                }
            }
        } else {
            LargeTitleList(title = state.title, onBack = onBack) {
                for (group in BrowseSection.entries) {
                    val kind = group.kind ?: continue
                    val cards = groups[kind].orEmpty()
                    if (cards.isEmpty()) continue
                    item("collections_header_$kind") {
                        HomeSectionHeader(group.title,
                            onSeeAll = if (cards.size > BROWSE_PREVIEW_SIZE) { { expandedSection = group } } else null)
                    }
                    item("collections_$kind") {
                        LazyRow(
                            Modifier.graphicsLayer(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp)
                        ) {
                            items(cards.take(BROWSE_PREVIEW_SIZE), key = { it.browseId + ":" + it.params.orEmpty() }) { card ->
                                CollectionCard(card, artworkBorder = true) { onOpenCollection(card) }
                            }
                        }
                    }
                }
                if (state.tracks.isNotEmpty()) {
                    item("songs_header") {
                        HomeSectionHeader("Songs",
                            onSeeAll = if (state.tracks.size > BROWSE_PREVIEW_SIZE) { { expandedSection = BrowseSection.SONGS } } else null)
                    }
                    item("songs") {
                        LazyRow(
                            Modifier.graphicsLayer(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(horizontal = 16.dp)
                        ) {
                            itemsIndexed(state.tracks.take(BROWSE_PREVIEW_SIZE), key = { _, track -> track.videoId }) { index, track ->
                                BrowseSongCard(track, onDownload = { onDownload(track) }) {
                                    onPlayTracks(state.tracks, index, false)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val BROWSE_PREVIEW_SIZE = 6

private enum class BrowseSection(val title: String, val kind: BrowseKind? = null) {
    PLAYLISTS("Playlists", BrowseKind.PLAYLIST),
    ARTISTS("Artists", BrowseKind.ARTIST),
    ALBUMS("Albums", BrowseKind.ALBUM),
    MORE("More", BrowseKind.OTHER),
    SONGS("Songs")
}

internal fun LazyListScope.trackRows(
    tracks: List<BrowseTrack>,
    state: BrowseCollectionUiState,
    onPlay: (List<BrowseTrack>, Int, Boolean) -> Unit,
    onPlayNext: (BrowseTrack) -> Unit,
    onDownload: (BrowseTrack) -> Unit,
    numbered: Boolean = false
) {
    itemsIndexed(tracks, key = { _, t -> t.videoId }, contentType = { _, _ -> "track" }) { index, track ->
        androidx.compose.foundation.layout.Column(Modifier.rowEntrance(index)) {
        TrackResultRow(
            track = track,
            title = track.title,
            artist = track.artist,
            thumbnailUrl = track.thumbnailUrl,
            isDownloading = track.videoId in state.downloadingIds,
            ownMark = state.ownCopies[track.videoId]?.let { onPhone -> if (onPhone) com.abn3li.telemusic.ui.library.PhoneMark else com.abn3li.telemusic.ui.library.TelegramMark },
            onDownloadClick = { onDownload(track) },
            // The whole list is the queue, starting here: Next/Previous work as in the library.
            onPlayClick = { onPlay(tracks, index, false) },
            onPlayNext = { onPlayNext(track) },
            number = if (numbered) index + 1 else null
        )
        if (index < tracks.lastIndex) LibraryDivider(start = if (numbered) 56.dp else 88.dp)
        }
    }
}

/** An album / playlist / artist card in a shelf, sized like the library artist page's album
 * cards; an artist's picture is round. */
@Composable
internal fun CollectionCard(item: BrowseCollection, artworkBorder: Boolean = false,
    modifier: Modifier = Modifier.width(142.dp), onClick: () -> Unit) {
    val round = item.kind == BrowseKind.ARTIST
    Column(
        modifier.youtubeCollectionActions(item, onClick),
        horizontalAlignment = if (round) Alignment.CenterHorizontally else Alignment.Start
    ) {
        val artworkShape = if (round) CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
        Box(Modifier.fillMaxWidth().aspectRatio(1f)
            .then(if (artworkBorder) Modifier.feedArtworkBorder(artworkShape) else Modifier)
            .then(if (round) Modifier.clip(CircleShape) else Modifier)) {
            CoverTile(
                item.thumbnailUrl,
                Modifier.fillMaxWidth().aspectRatio(1f),
                corner = if (round) 0 else 12,
                placeholder = if (round) Icons.Rounded.Person else Icons.Rounded.Album
            )
        }
        BrowseCardLabels(item.title, item.subtitle, centered = round)
    }
}

@Composable
private fun BrowseSongCard(track: BrowseTrack, modifier: Modifier = Modifier.width(142.dp),
    onDownload: () -> Unit, onClick: () -> Unit) {
    Column(modifier.youtubeTrackActions(track, onClick, onDownload)) {
        CoverTile(track.thumbnailUrl,
            Modifier.fillMaxWidth().aspectRatio(1f)
                .feedArtworkBorder(androidx.compose.foundation.shape.RoundedCornerShape(12.dp)),
            corner = 12, placeholder = Icons.Rounded.Album)
        BrowseCardLabels(track.title, track.artist)
    }
}

@Composable
private fun BrowseCardLabels(title: String, subtitle: String?, centered: Boolean = false) {
    // Reserve the same text height for songs and collections so a long title does not move
    // the following shelf when it scrolls into view.
    val textHeight = with(LocalDensity.current) { CardTitleLineHeight.toDp() * 2 + CardSubtitleLineHeight.toDp() } + 8.dp
    Column(
        Modifier.fillMaxWidth().height(textHeight).padding(top = 8.dp),
        horizontalAlignment = if (centered) Alignment.CenterHorizontally else Alignment.Start
    ) {
        Text(
            title,
            color = ink.copy(alpha = 0.94f),
            fontSize = 15.sp,
            lineHeight = CardTitleLineHeight,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = if (centered) TextAlign.Center else TextAlign.Start
        )
        subtitle?.let {
            Text(
                it,
                color = ink.copy(alpha = 0.6f),
                fontSize = 13.sp,
                lineHeight = CardSubtitleLineHeight,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = if (centered) TextAlign.Center else TextAlign.Start
            )
        }
    }
}

private val CardTitleLineHeight = 18.sp
private val CardSubtitleLineHeight = 17.sp
