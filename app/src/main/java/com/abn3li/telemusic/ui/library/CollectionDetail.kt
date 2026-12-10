package com.abn3li.telemusic.ui.library

import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PersonRemove
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.QueuePlayNext
import androidx.compose.material.icons.outlined.Album
import androidx.compose.runtime.CompositionLocalProvider
import com.abn3li.telemusic.ui.download.NoResults
import com.abn3li.telemusic.ui.download.heroTopInset
import com.abn3li.telemusic.ui.navigation.FrostedHeaderBackground
import com.abn3li.telemusic.ui.navigation.frostedBackdropSource
import com.abn3li.telemusic.ui.navigation.rememberFrostedBackdrop
import com.abn3li.telemusic.ui.navigation.LocalFrostedDockVisible
import com.abn3li.telemusic.ui.navigation.FrostedBackdrop
import com.abn3li.telemusic.ui.theme.SystemBarsState
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.layout.layout
import kotlin.math.roundToInt
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.runtime.DisposableEffect
import com.abn3li.telemusic.ui.download.ArtistHeroLayout
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import com.abn3li.telemusic.data.local.displayArtwork
import androidx.compose.material.icons.rounded.Abc
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Check
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.PushPin
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.ArrowBackIos
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import android.widget.Toast
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.animation.animateColorAsState
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.material.icons.rounded.QueuePlayNext
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SortByAlpha
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.repository.SortField
import com.abn3li.telemusic.ui.nowplaying.LocalMiniPlayerInset
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Navigation and playback hooks every detail page needs. */
class LibraryCallbacks(
    val onBack: () -> Unit,
    val onPlay: (List<Long>, Int) -> Unit,
    val onPlayCollection: (List<Long>, Boolean) -> Unit,
    val onPlayNext: (Long) -> Unit,
    val onOpenArtist: (String) -> Unit,
    val onOpenAlbum: (String) -> Unit,
    val onOpenArtistSongs: (String) -> Unit,
    // For a page whose own list is the one playing: flip shuffle / play-pause without
    // starting the list over.
    val onToggleShuffle: () -> Unit = {},
    val onTogglePlayPause: () -> Unit = {},
    // Several songs after what's playing, as one queue change.
    val onPlayNextAll: (List<Long>) -> Unit = { ids -> ids.forEach(onPlayNext) }
)

/** What's playing, for a collection page's Shuffle and Play buttons: the list the queue was
 * started from (PlaybackQueue.sourceIds), and whether it's playing and shuffled. */
class CollectionPlayback(
    val sourceIds: List<Long>,
    val isPlaying: Boolean,
    val isShuffled: Boolean,
    // The song in the player (playing or paused), by library id and YouTube video id.
    val currentSongId: Long? = null,
    val currentVideoId: String? = null
) {
    /** Whether a row's song is the one in the player: same library song, or same YouTube video. */
    fun isCurrent(songId: Long?, videoId: String?) =
        (songId != null && songId == currentSongId) || (videoId != null && videoId == currentVideoId)
}

val LocalCollectionPlayback = compositionLocalOf { CollectionPlayback(emptyList(), isPlaying = false, isShuffled = false) }

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun AlbumDetailScreen(album: String, viewModel: LibraryViewModel, callbacks: LibraryCallbacks) {
    val albumApp = LocalContext.current.applicationContext as TgMusicApp
    // Albums always open in their own track order; a sort picked here lasts only while the page is open.
    var sortField by rememberSaveable { mutableStateOf(SortField.TITLE) }
    var trackOrder by rememberSaveable(album) { mutableStateOf(true) }
    var ascending by rememberSaveable { mutableStateOf(true) }
    val albumOrder = trackOrder && ascending
    val songs by keptState(PageCache.albumKey(album), remember(album, sortField, ascending, trackOrder) {
        if (albumOrder) PageCache.albumSongs(albumApp, album)
        else albumApp.musicRepository.observeSongsByAlbum(album, sortField, ascending, trackOrder)
    }, keep = albumOrder)
    val list = songs.orEmpty()
    val actions = rememberLibrarySongActions(viewModel, callbacks.onPlayNext, callbacks.onOpenArtist, callbacks.onOpenAlbum)
    val albumArtist = list.firstOrNull()?.artist
    val cover = remember(list) { albumCover(list) }
    // The artist's other albums in the library, under the songs: matched on the main artist (the
    // one most of this album's songs have, without "feat." guests), never the untagged pile.
    val albums by viewModel.albums.collectAsState()
    val mainArtist = remember(list) { list.groupingBy { leadArtist(it.artist) }.eachCount().maxByOrNull { it.value }?.key }
    val moreBy = remember(albums, mainArtist, album) {
        if (mainArtist.isNullOrBlank()) emptyList()
        else albums.filter { it.album != album && it.album != "Unknown Album" && leadArtist(it.artist).equals(mainArtist, true) }
    }
    val allFavorite = list.isNotEmpty() && list.all { it.isFavorite }
    var confirmDelete by remember { mutableStateOf(false) }

    CollectionDetailPage(
        title = album,
        actions = actions,
        collectionKey = "album:$album",
        customSortIncluded = true,
        sortToken = "$trackOrder:$sortField:$ascending",
        // The artist's line keeps its place until the songs are read, so the buttons don't move down.
        subtitle = albumArtist ?: if (songs == null) "" else null,
        onSubtitleClick = albumArtist?.let { artist -> { callbacks.onOpenArtist(artist) } },
        detailLine = if (songs == null) "" else songCountLine(list),
        hero = { HeroImage(listOfNotNull(cover), Icons.Rounded.Album, showPlaceholder = songs != null) },
        coverHero = true,
        tintUrls = listOfNotNull(cover),
        songs = list,
        loaded = songs != null,
        callbacks = callbacks,
        favorite = allFavorite,
        onFavorite = {
            list.filter { it.isFavorite == allFavorite }.forEach { viewModel.toggleFavorite(it) }
        },
        menu = { close ->
            val editing = LocalLibraryEditing.current
            val context = LocalContext.current
            val app = context.applicationContext as TgMusicApp
            val onAccount = AccountLibrary.albums(context).collectAsState().value.any { it.title.equals(album, true) }
            val saved = onAccount || LibraryFollows.albums(context).collectAsState().value.any { it.title.equals(album, true) }
            LibraryMenuItem(if (saved) "Remove from Library" else "Add to Library", if (saved) Icons.Rounded.Check else Icons.Rounded.LibraryAdd) {
                LibraryFollows.setSaved(context, album, !saved, artist = albumArtist,
                    coverUrl = cover)
                AccountLibrary.sendAlbum(app, album, albumArtist, null, null, !saved)
                close()
            }
            LibraryMenuDivider()
            LibraryMenuItem("Play Next", Icons.Outlined.QueuePlayNext) { list.forEach { callbacks.onPlayNext(it.telegramMessageId) }; close() }
            val custom = editing?.isCustom == true
            val current = when {
                custom -> "Custom"
                trackOrder -> "Track Order"
                sortField == SortField.DATE_ADDED -> "Recently Added"
                else -> "Title"
            }
            LibrarySortMenu(current) {
                LibraryMenuItem("Track Order", Icons.Outlined.Album,
                    checked = trackOrder && !custom) { editing?.resetOrder(); trackOrder = true; close() }
                LibraryMenuDivider()
                LibraryMenuItem("Title", Icons.Rounded.SortByAlpha,
                    checked = !trackOrder && sortField == SortField.TITLE && !custom) { editing?.resetOrder(); trackOrder = false; sortField = SortField.TITLE; close() }
                LibraryMenuDivider()
                LibraryMenuItem("Recently Added", Icons.Rounded.Schedule,
                    checked = !trackOrder && sortField == SortField.DATE_ADDED && !custom) { editing?.resetOrder(); trackOrder = false; sortField = SortField.DATE_ADDED; close() }
                CustomSortMenuItem(close)
                LibraryMenuGroupGap()
                LibraryMenuItem("Ascending", Icons.Rounded.ArrowUpward, checked = ascending && !custom) { editing?.resetOrder(); ascending = true; close() }
                LibraryMenuDivider()
                LibraryMenuItem("Descending", Icons.Rounded.ArrowDownward, checked = !ascending && !custom) { editing?.resetOrder(); ascending = false; close() }
            }
        },
        menuEnd = { close ->
            LibraryMenuGroupGap()
            LibraryMenuItem("Delete Album", Icons.Outlined.Delete, destructive = true) { confirmDelete = true; close() }
        }
    ) { shown, searching ->
        if (!searching && shown.isNotEmpty()) {
            item("album_songs_heading") {
                if (LocalLibraryEditing.current?.active != true) {
                    Text("Songs", color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp, bottom = 12.dp))
                }
            }
        }
        val ids = shown.map { it.telegramMessageId }
        itemsIndexed(shown, key = { _, s -> s.telegramMessageId }, contentType = { _, _ -> "track" }) { index, song ->
            Column(librarySongPlacement(song.telegramMessageId).rowEntrance(index)) {
            LibrarySongRow(
                song = song,
                actions = actions,
                onClick = { callbacks.onPlay(ids, index) },
                leading = SongRowLeading.TrackNumber(index + 1),
                subtitle = song.artist.takeIf { it != albumArtist },
                horizontalPadding = 22.dp
            )
            if (index < shown.lastIndex) LibraryDivider(start = 62.dp, end = 22.dp)
            }
        }
        if (!searching && moreBy.isNotEmpty()) {
            item("more_by_header") { if (LocalLibraryEditing.current?.active != true) SectionHeader("More by $mainArtist", null) }
            item("more_by") {
                if (LocalLibraryEditing.current?.active != true) LazyRow(horizontalArrangement = Arrangement.spacedBy(16.dp), contentPadding = PaddingValues(horizontal = 16.dp)) {
                    items(moreBy, key = { it.album }) { other ->
                        Column(Modifier.width(142.dp).clickable { callbacks.onOpenAlbum(other.album) }) {
                            CoverTile(other.albumArtUrl, Modifier.fillMaxWidth().aspectRatio(1f), corner = 8)
                            Text(other.album, color = ink.copy(alpha = 0.94f), fontSize = 15.sp, lineHeight = 18.sp, maxLines = 2,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AppAlert(
            title = "Delete \"$album\"?",
            message = "This album and its songs will be deleted from your library. Your liked and downloaded songs stay.",
            onDismiss = { confirmDelete = false },
            actions = listOf(
                AlertAction("Cancel", bold = true) { confirmDelete = false },
                AlertAction("Delete", destructive = true) {
                    confirmDelete = false
                    viewModel.deleteAlbum(album)
                    callbacks.onBack()
                }
            )
        )
    }
}

@Composable
fun ArtistDetailScreen(artist: String, viewModel: LibraryViewModel, callbacks: LibraryCallbacks) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val songs by keptState(PageCache.artistKey(artist), remember(artist) { PageCache.artistSongs(app, artist) })
    val list = songs.orEmpty()
    val albums by viewModel.albums.collectAsState()
    val artistAlbums = remember(albums, artist) { albums.filter { it.artist == artist } }
    val actions = rememberLibrarySongActions(viewModel, callbacks.onPlayNext, callbacks.onOpenArtist, callbacks.onOpenAlbum)

    val ids = remember(list) { list.map { it.telegramMessageId } }
    // The artist's own profile photo, looked up the first time. A song's cover stands in only when
    // there's none to be had; it isn't shown first, to turn into the photo a moment later.
    val profilePhoto by produceState(remember(artist) { AccountLibrary.knownPhoto(app, artist) }, artist) {
        if (value == null) value = AccountLibrary.lookUpPhoto(app, artist)
    }
    val songCover = list.firstNotNullOfOrNull { it.displayArtwork }
    val photo = profilePhoto?.ifEmpty { songCover }
    ArtistHeroLayout(
        name = artist,
        photoUrl = photo,
        tintFallback = listOfNotNull(songCover),
        canPlay = list.isNotEmpty(),
        onShuffle = { callbacks.onPlayCollection(ids, true) },
        onPlay = { callbacks.onPlayCollection(ids, false) },
        onAllSongs = { callbacks.onOpenArtistSongs(artist) },
        onBack = callbacks.onBack,
        loaded = songs != null && profilePhoto != null,
        searchHint = "Search in $artist",
        menu = { close ->
            val context = LocalContext.current
            val app = context.applicationContext as TgMusicApp
            val onAccount = AccountLibrary.artists(context).collectAsState().value.any { it.title.equals(artist, true) }
            val followed = onAccount || LibraryFollows.artists(context).collectAsState().value.any { it.name.equals(artist, true) }
            LibraryMenuItem(if (followed) "Unfollow" else "Follow", if (followed) Icons.Rounded.PersonRemove else Icons.Rounded.PersonAdd) {
                // No song's cover kept as their photo: it turned into the real one later.
                LibraryFollows.setFollowed(context, artist, !followed, photoUrl = profilePhoto?.ifEmpty { null })
                AccountLibrary.sendArtist(app, artist, LibraryFollows.artists(context).value.firstOrNull { it.name.equals(artist, true) }?.youtubeId, !followed)
                if (!followed) AccountLibrary.findPhoto(app, artist, null)
                close()
            }
            LibraryMenuDivider()
            LibraryMenuItem("Play Next", Icons.Rounded.QueuePlayNext) { list.forEach { callbacks.onPlayNext(it.telegramMessageId) }; close() }
        }
    ) { searching, query ->
        val shown = when {
            !searching -> list
            query.isBlank() -> list
            else -> list.filter { it.title.contains(query, true) || it.artist.contains(query, true) || it.album.orEmpty().contains(query, true) }
        }
        if (searching && shown.isEmpty() && query.isNotBlank()) item("no_results") { NoResults() }
        if (!searching && list.isNotEmpty()) {
            item("songs_header") { SectionHeader("Songs") { callbacks.onOpenArtistSongs(artist) } }
        }
        val shownIds = shown.map { it.telegramMessageId }
        val visible = if (searching) shown else shown.take(5)
        itemsIndexed(visible, key = { _, s -> s.telegramMessageId }, contentType = { _, _ -> "song" }) { index, song ->
            LibrarySongRow(song = song, actions = actions, onClick = { callbacks.onPlay(shownIds, index) })
            if (index < visible.lastIndex) LibraryDivider(start = 88.dp)
        }
        if (!searching && artistAlbums.isNotEmpty()) {
            item("albums_header") { SectionHeader("Albums", null) }
            item("albums_row") {
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    items(artistAlbums, key = { it.album }) { album ->
                        Column(Modifier.width(142.dp).clickable { callbacks.onOpenAlbum(album.album) }) {
                            CoverTile(album.albumArtUrl, Modifier.fillMaxWidth().aspectRatio(1f), corner = 8)
                            Text(
                                album.album,
                                color = ink.copy(alpha = 0.94f),
                                fontSize = 15.sp,
                                lineHeight = 18.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistSongsScreen(artist: String, viewModel: LibraryViewModel, callbacks: LibraryCallbacks) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val songs = keptState(PageCache.artistKey(artist), remember(artist) { PageCache.artistSongs(app, artist) }).value.orEmpty()
    val actions = rememberLibrarySongActions(viewModel, callbacks.onPlayNext, callbacks.onOpenArtist, callbacks.onOpenAlbum)
    SongListPage(
        title = artist,
        songs = songs,
        actions = actions,
        onBack = callbacks.onBack,
        onPlay = callbacks.onPlay,
        onPlayCollection = callbacks.onPlayCollection
    )
}

@Composable
fun PlaylistDetailScreen(playlistId: Long, playlistName: String, viewModel: LibraryViewModel, callbacks: LibraryCallbacks) {
    val repository = (LocalContext.current.applicationContext as TgMusicApp).musicRepository
    val scope = rememberCoroutineScope()
    val songs by keptState(PageCache.playlistKey(playlistId), remember(playlistId) { repository.observeSongsInPlaylist(playlistId) })
    // Wrapped so "not loaded yet" (null) differs from a loaded row: the cover waits for it
    // instead of flashing the automatic one before a picked photo.
    val playlistApp = LocalContext.current.applicationContext as TgMusicApp
    val loadedPlaylist by keptState(PageCache.playlistRowKey(playlistId), remember(playlistId) { PageCache.playlistRow(playlistApp, playlistId) })
    val playlist = loadedPlaylist?.firstOrNull()
    val hidden = playlist?.hiddenFromTracks == true
    var confirmDelete by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    // The saved name, so a rename shows here straight away.
    val shownName = playlist?.name ?: playlistName
    var coverOptions by remember { mutableStateOf(false) }
    var pickingCoverSong by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val list = songs.orEmpty()
    val covers = remember(loadedPlaylist, songs) { playlistCovers(playlist, list) }
    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val appContext = context.applicationContext
        if (uri != null) viewModel.setPlaylistCoverPhoto(playlistId, uri) {
            Toast.makeText(appContext, "Couldn't use that photo", Toast.LENGTH_SHORT).show()
        }
    }
    BackHandler(pickingCoverSong) { pickingCoverSong = false }
    val pinnedKeys by viewModel.pinnedKeys.collectAsState()
    val pinned = playlistPinKey(playlistId) in pinnedKeys
    val downloadGate = (LocalContext.current.applicationContext as TgMusicApp).downloadGate
    // Only a playlist with YouTube songs (one imported from YouTube) gets Download All.
    val notDownloaded = remember(list) { list.count { it.youtubeVideoId != null && it.localFilePath == null && !it.isExplicitDownload } }
    val downloadProgress = viewModel.playlistDownloads.collectAsState().value[playlistId]
    // Songs a Spotify import couldn't find, to look up by hand.
    val notFound by remember(playlistId) { (context.applicationContext as TgMusicApp).spotifyDao.observeMissing(playlistId) }
        .collectAsState(initial = emptyList())
    var showNotFound by remember { mutableStateOf(false) }

    // A cover chosen here recolours the page.
    CompositionLocalProvider(LocalChosenCover provides playlist?.let { "${it.coverImagePath}|${it.coverSongId}" }) {
    Box(Modifier.fillMaxSize()) {
    PlaylistLikePage(
        title = shownName,
        collectionKey = "playlist:$playlistId",
        songs = songs,
        placeholder = Icons.AutoMirrored.Rounded.QueueMusic,
        viewModel = viewModel,
        callbacks = callbacks,
        titleOrderByDefault = false,
        covers = covers,
        coversReady = loadedPlaylist != null,
        heroFooter = if (notFound.isEmpty()) null else { {
            com.abn3li.telemusic.ui.spotify.NotFoundButton(notFound.size) { showNotFound = true }
        } },
        onRemoveFromPlaylist = remember(playlistId) { { song: SongEntity -> viewModel.removeFromPlaylist(playlistId, song); Unit } },
        onPickSong = if (!pickingCoverSong) null else { song ->
            pickingCoverSong = false
            scope.launch { repository.setPlaylistCoverSong(playlistId, song.telegramMessageId) }
        },
        menu = { close ->
            LibraryMenuItem("Play Next", Icons.Outlined.QueuePlayNext) { list.forEach { callbacks.onPlayNext(it.telegramMessageId) }; close() }
            if (downloadProgress != null) {
                LibraryMenuDivider()
                LibraryMenuItem(
                    "Stop All",
                    Icons.Rounded.Close,
                    destructive = true,
                    detail = "${downloadProgress.first + 1}/${downloadProgress.second}"
                ) { viewModel.stopPlaylistDownload(playlistId); close() }
            } else if (notDownloaded > 0) {
                LibraryMenuDivider()
                LibraryMenuItem("Download All", Icons.Outlined.FileDownload, detail = "$notDownloaded") {
                    downloadGate.run { viewModel.downloadAllInPlaylist(playlistId, list) }; close()
                }
            }
            LibraryMenuGroupGap()
            PinMenuItem(pinned) { viewModel.togglePin(playlistPinKey(playlistId)); close() }
            LibraryMenuDivider()
            LibraryMenuItem(
                if (hidden) "Show in Songs" else "Hide from Songs",
                if (hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff
            ) { scope.launch { repository.setPlaylistHiddenFromTracks(playlistId, !hidden) }; close() }
            LibraryMenuDivider()
            LibraryMenuItem("Change Cover", Icons.Outlined.Image) { coverOptions = true; close() }
            LibraryMenuDivider()
            LibraryMenuItem("Rename", Icons.Outlined.Edit) { renaming = true; close() }
        },
        menuEnd = { close ->
            LibraryMenuGroupGap()
            LibraryMenuItem("Delete Playlist", Icons.Outlined.Delete, destructive = true) { confirmDelete = true; close() }
        }
    )
    if (pickingCoverSong) CoverPickBar { pickingCoverSong = false }
    }
    }

    if (showNotFound && notFound.isNotEmpty()) {
        com.abn3li.telemusic.ui.spotify.NotFoundSongs(notFound, onDismiss = { showNotFound = false })
    }

    if (coverOptions) {
        // A chosen song only counts while it's still here (the cover is automatic otherwise).
        val custom = playlist?.coverImagePath != null || list.any { it.telegramMessageId == playlist?.coverSongId }
        AppAlert(
            title = "Playlist Cover",
            message = "Automatic shows the artwork of the newest songs.",
            onDismiss = { coverOptions = false },
            actions = listOfNotNull(
                AlertAction("Choose Photo") {
                    coverOptions = false
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                AlertAction("Choose a Song") {
                    coverOptions = false
                    pickingCoverSong = true
                },
                if (!custom) null else AlertAction("Use Automatic Cover") {
                    coverOptions = false
                    scope.launch { repository.clearPlaylistCover(playlistId) }
                },
                AlertAction("Cancel", bold = true) { coverOptions = false }
            )
        )
    }

    if (renaming) {
        var name by remember { mutableStateOf(shownName) }
        AppAlert(
            title = "Rename Playlist",
            onDismiss = { renaming = false },
            actions = listOf(
                AlertAction("Cancel") { renaming = false },
                AlertAction("Rename", bold = true, enabled = name.isNotBlank() && name.trim() != shownName) {
                    renaming = false
                    viewModel.renamePlaylist(playlistId, name.trim())
                }
            )
        ) { AlertTextField(name, { name = it }, "Playlist name") }
    }

    if (confirmDelete) {
        AppAlert(
            title = "Delete \"$shownName\"?",
            message = "\"Playlist only\" keeps all the songs in your library. \"Playlist and songs\" deletes them too, but your liked and downloaded songs stay.",
            onDismiss = { confirmDelete = false },
            actions = listOf(
                AlertAction("Delete Playlist Only", destructive = true) {
                    confirmDelete = false
                    viewModel.deletePlaylist(playlistId, removeSongs = false)
                    callbacks.onBack()
                },
                AlertAction("Delete Playlist and Songs", destructive = true) {
                    confirmDelete = false
                    viewModel.deletePlaylist(playlistId, removeSongs = true)
                    callbacks.onBack()
                },
                AlertAction("Cancel", bold = true) { confirmDelete = false }
            )
        )
    }
}

/** A playlist's cover: its chosen photo, else its chosen song's, else the automatic one. */
internal fun playlistCovers(playlist: com.abn3li.telemusic.data.local.PlaylistEntity?, songs: List<SongEntity>): List<String> =
    playlist?.coverImagePath?.let(::listOf)
        ?: songs.firstOrNull { it.telegramMessageId == playlist?.coverSongId }?.displayArtwork?.let(::listOf)
        ?: autoPlaylistCovers(songs)

/** Stays up while choosing a cover song, so a tap that picks instead of plays is never a surprise. */
@Composable
private fun BoxScope.CoverPickBar(onCancel: () -> Unit) {
    Row(
        Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = 16.dp)
            .padding(bottom = LocalMiniPlayerInset.current + 8.dp)
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(LibraryCardColor)
            .border(0.5.dp, ink.copy(alpha = 0.12f), CircleShape)
            .padding(start = 24.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text("Tap a song to use its artwork", color = ink, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(
            "Cancel", color = AppAccent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.clip(CircleShape).clickable(onClick = onCancel).padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun PinMenuItem(pinned: Boolean, onClick: () -> Unit) {
    LibraryMenuItem(
        if (pinned) "Unpin from Library" else "Pin to Library",
        Icons.Outlined.PushPin,
        onClick = onClick
    )
}

@Composable
fun SmartPlaylistDetailScreen(kind: SmartPlaylistKind, viewModel: LibraryViewModel, callbacks: LibraryCallbacks) {
    val context = LocalContext.current
    val repository = (context.applicationContext as TgMusicApp).musicRepository
    val scope = rememberCoroutineScope()
    // Downloads has a second list: songs kept as they played (they play without internet too).
    // One page for both, so switching swaps only the list.
    var showCached by rememberSaveable { mutableStateOf(false) }
    val cachedTab = kind == SmartPlaylistKind.DOWNLOADED && showCached
    val cached by remember(cachedTab) {
        if (cachedTab) repository.observeCachedSongs() else kotlinx.coroutines.flow.emptyFlow()
    }.collectAsState(initial = null)
    val songs by keptState(PageCache.smartKey(kind), remember(kind) { PageCache.smartSongs(context.applicationContext as TgMusicApp, kind) })
    val hidden by remember(kind) {
        when (kind) {
            SmartPlaylistKind.LIKED -> repository.observeHideLikedFromTracks()
            SmartPlaylistKind.TELEGRAM -> repository.observeHideTelegramFromTracks()
            SmartPlaylistKind.DOWNLOADED -> repository.observeHideDownloadedFromTracks()
        }
    }.collectAsState()
    // Liked Songs, signed in: the YouTube account's likes too, in one list with the app's, newest
    // like first. Read from YouTube each time the page opens; nothing waits on it.
    val app = context.applicationContext as TgMusicApp
    val signedIn = app.youtubeAccount.state.collectAsState().value.signedIn
    // Saved on the phone, so they show with the page; refreshed from YouTube as it opens.
    val youtubeTracks by YouTubeLikes.tracks(context).collectAsState()
    LaunchedEffect(kind, signedIn) { if (kind == SmartPlaylistKind.LIKED && signedIn) YouTubeLikes.refresh(app) }
    // Null until they're read the first time.
    val youtubeLikedRead by produceState(
        lastYouTubeLiked?.takeIf { kind == SmartPlaylistKind.LIKED && signedIn && it.first === youtubeTracks }?.second,
        kind, signedIn, youtubeTracks
    ) {
        if (kind != SmartPlaylistKind.LIKED || !signedIn) { value = emptyList(); return@produceState }
        val read = repository.queueIdsForStreams(youtubeTracks, useTelegramCopies = false).mapNotNull { repository.getSongById(it) }
        value = read
        lastYouTubeLiked = youtubeTracks to read
    }
    val youtubeLiked = youtubeLikedRead.orEmpty()
    val likedResult = remember(songs, youtubeLiked) {
        val local = songs ?: return@remember null
        if (kind != SmartPlaylistKind.LIKED) return@remember MergedLikes(local, emptyMap())
        mergeLikes(context, local, youtubeLiked)
    }
    val likedMerged = likedResult?.songs
    // Songs that are both a Telegram (or phone) file and a YouTube song: one row, both marks.
    val twins = likedResult?.twins.orEmpty()
    // Liked Songs' Show choice: everything, Telegram (with songs from the phone's files), or
    // YouTube. Kept on the phone; the order stays newest like first.
    val showPrefs = remember { context.getSharedPreferences("liked_show", android.content.Context.MODE_PRIVATE) }
    var likedShow by remember { mutableStateOf(showPrefs.getString("show", "ALL") ?: "ALL") }
    // A song in both places counts under Telegram and under YouTube.
    fun inTelegram(song: SongEntity) = song.telegramFileId != 0 || song.isLocalImport
    fun inYouTube(song: SongEntity) = !inTelegram(song) || song.telegramMessageId in twins
    val likedShown = remember(likedMerged, likedShow, twins) {
        when {
            kind != SmartPlaylistKind.LIKED || likedShow == "ALL" -> likedMerged
            likedShow == "TELEGRAM" -> likedMerged?.filter(::inTelegram)
            else -> likedMerged?.filter(::inYouTube)
        }
    }
    val cachedSongs = cached
    val list = (if (cachedTab) cachedSongs?.songs else likedShown).orEmpty()
    val pinnedKeys by viewModel.pinnedKeys.collectAsState()
    val pinned = smartPinKey(kind) in pinnedKeys
    var confirmClear by remember { mutableStateOf(false) }
    fun size(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
    fun toast(text: String) = android.widget.Toast.makeText(context, text, android.widget.Toast.LENGTH_SHORT).show()

    val sourceMark: ((SongEntity) -> List<Pair<androidx.compose.ui.graphics.vector.ImageVector, androidx.compose.ui.graphics.Color>>)? =
        if (kind != SmartPlaylistKind.LIKED) null else { song ->
            if (song.telegramMessageId in twins) listOf(songSourceMark(song), YouTubeMark) else listOf(songSourceMark(song))
        }
    CompositionLocalProvider(LocalSongSourceMark provides sourceMark) {
    PlaylistLikePage(
        title = if (kind == SmartPlaylistKind.DOWNLOADED) "Downloads" else kind.label,
        collectionKey = if (cachedTab) "smart:CACHED" else "smart:${kind.name}",
        songs = if (cachedTab) cachedSongs?.songs else likedShown,
        placeholder = kind.icon(),
        coversReady = kind != SmartPlaylistKind.LIKED || youtubeLikedRead != null,
        fixedOrder = kind == SmartPlaylistKind.LIKED,
        viewModel = viewModel,
        callbacks = callbacks,
        // Cached: the song played last first, like the cache keeps them.
        titleOrderByDefault = !cachedTab && kind != SmartPlaylistKind.LIKED,
        recentLabel = if (cachedTab) "Recently Played" else "Recently Added",
        detailLine = if (cachedTab) cachedSongs?.let { songCountLine(it.songs) + if (it.bytes > 0) " · " + size(it.bytes) else "" } else null,
        heroFooter = if (kind == SmartPlaylistKind.DOWNLOADED) { { DownloadsTabs(cached = showCached, onSelect = { showCached = it }) } } else null,
        listHeader = if (cachedTab && list.isNotEmpty()) { {
            item("cached_note", contentType = "note") {
                Text(
                    "Kept on the phone as they played, so they play without internet. The oldest go when the cache is full.",
                    color = ink.copy(alpha = 0.5f), fontSize = 13.sp, lineHeight = 17.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 4.dp, bottom = 12.dp)
                )
            }
        } } else null,
        emptyText = if (cachedTab) "Songs you play all the way through stay here and play without internet." else "No songs here yet",
        songSubtitle = if (cachedTab) { song -> cachedSongs?.sizes?.get(song.telegramMessageId)?.let { "${song.artist} · ${size(it)}" } } else null,
        onRemoveFromCache = if (cachedTab) { song ->
            scope.launch {
                val freed = repository.removeFromCache(song)
                toast(if (freed == null) "It's playing now" else "Removed from the cache (${size(freed)})")
            }
        } else null,
        menu = { close ->
            LibraryMenuItem("Play Next", Icons.Outlined.QueuePlayNext) { list.forEach { callbacks.onPlayNext(it.telegramMessageId) }; close() }
            if (cachedTab) return@PlaylistLikePage
            if (kind == SmartPlaylistKind.LIKED) {
                val all = likedMerged.orEmpty()
                val labels = listOf("ALL" to "All", "TELEGRAM" to "Telegram", "YOUTUBE" to "YouTube")
                LibraryMenuGroupGap()
                LibrarySubmenu("Show", labels.first { it.first == likedShow }.second, gapBefore = false) {
                    // Counted only while this page of the menu is open.
                    val counts = remember(all, twins) { mapOf("TELEGRAM" to all.count(::inTelegram), "YOUTUBE" to all.count(::inYouTube)) }
                    labels.forEachIndexed { i, (key, label) ->
                        if (i == 1) LibraryMenuGroupGap() else if (i > 1) LibraryMenuDivider()
                        LibraryMenuItem(label, null, checked = likedShow == key,
                            detail = "${if (key == "ALL") all.size else counts[key] ?: 0}") {
                            likedShow = key; showPrefs.edit().putString("show", key).apply(); close()
                        }
                    }
                }
            }
            LibraryMenuGroupGap()
            PinMenuItem(pinned) { viewModel.togglePin(smartPinKey(kind)); close() }
            LibraryMenuDivider()
            LibraryMenuItem(
                if (hidden) "Show in Songs" else "Hide from Songs",
                if (hidden) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff
            ) {
                scope.launch {
                    when (kind) {
                        SmartPlaylistKind.LIKED -> repository.setHideLikedFromTracks(!hidden)
                        SmartPlaylistKind.TELEGRAM -> repository.setHideTelegramFromTracks(!hidden)
                        SmartPlaylistKind.DOWNLOADED -> repository.setHideDownloadedFromTracks(!hidden)
                    }
                }
                close()
            }
        },
        menuEnd = if (cachedTab && list.isNotEmpty()) { close ->
            LibraryMenuGroupGap()
            LibraryMenuItem("Clear Cached Songs", Icons.Outlined.Delete, destructive = true) { confirmClear = true; close() }
        } else null
    )
    }

    if (confirmClear) {
        val shown = cachedSongs
        AppAlert(
            title = "Clear Cached Songs?",
            message = "Removes the ${shown?.songs?.size ?: 0} songs kept as they played" +
                (shown?.let { " (${size(it.bytes)})" } ?: "") + ". They stream again when played. Downloads stay.",
            onDismiss = { confirmClear = false },
            actions = listOf(
                AlertAction("Cancel", bold = true) { confirmClear = false },
                AlertAction("Clear", destructive = true) {
                    confirmClear = false
                    scope.launch {
                        val (count, bytes) = repository.clearCachedSongs()
                        toast(if (count == 0) "Nothing to clear" else "Cleared ${size(bytes)}")
                    }
                }
            )
        )
    }
}

/** Downloads' two lists: what was downloaded, and what was kept as it played. */
@Composable
private fun DownloadsTabs(cached: Boolean, onSelect: (cached: Boolean) -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(36.dp).clip(shape)
            .background(ink.copy(alpha = 0.08f)).padding(4.dp)
    ) {
        for ((label, isCached) in listOf("Downloaded" to false, "Cached" to true)) {
            val selected = cached == isCached
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(8.dp))
                    .background(if (selected) ink.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(enabled = !selected) { onSelect(isCached) },
                contentAlignment = Alignment.Center
            ) {
                Text(label, color = ink.copy(alpha = if (selected) 1f else 0.6f), fontSize = 15.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

/**
 * A playlist's page. [songs] arrive in the playlist's own order - newest-added first for a real
 * playlist, by title for the smart ones ([titleOrderByDefault]). The ••• menu can switch between
 * Title and Recently Added, and turn on the A–Z strip (shared with the Songs page), which shows
 * only while sorted by title.
 */
@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun PlaylistLikePage(
    title: String,
    collectionKey: String,
    songs: List<SongEntity>?,
    placeholder: ImageVector,
    viewModel: LibraryViewModel,
    callbacks: LibraryCallbacks,
    titleOrderByDefault: Boolean,
    // Null: the automatic cover from the songs, newest-added first (see autoPlaylistCovers).
    covers: List<String>? = null,
    // False while some of the songs are still being read: the cover they made last time stays,
    // instead of changing to one made from part of the list and back.
    coversReady: Boolean = true,
    // Set while choosing a cover song: a tap picks the song instead of playing it.
    onPickSong: ((SongEntity) -> Unit)? = null,
    // Null: the song count and length.
    detailLine: String? = null,
    // Under the Play / Shuffle buttons (Downloads' tabs).
    heroFooter: (@Composable ColumnScope.() -> Unit)? = null,
    // The second sort's name: what the songs' own order is when not by title.
    recentLabel: String = "Recently Added",
    fixedOrder: Boolean = false,
    // Rows above the songs.
    listHeader: (LazyListScope.() -> Unit)? = null,
    emptyText: String = "No songs here yet",
    // A song's second line, when it isn't just its artist (null: the artist).
    songSubtitle: ((SongEntity) -> String?)? = null,
    // Set on the Cached list: the song card offers Remove from Cache.
    onRemoveFromCache: ((SongEntity) -> Unit)? = null,
    // Set on a playlist on this phone: the song card offers Remove from Playlist.
    onRemoveFromPlaylist: ((SongEntity) -> Unit)? = null,
    menu: @Composable ColumnScope.(close: () -> Unit) -> Unit,
    menuEnd: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null
) {
    val source = songs.orEmpty()
    val context = LocalContext.current
    // Until the songs are read, the cover they made last time: the page opens in its own colour
    // and picture instead of grey with a placeholder for its first frames.
    val coverPrefs = remember { context.getSharedPreferences("page_covers", android.content.Context.MODE_PRIVATE) }
    val coversKnown = songs != null && coversReady
    val heroCovers = remember(collectionKey, source, covers, coversKnown) {
        if (!coversKnown) coverPrefs.getString(collectionKey, null)?.split('\n')?.filter { it.isNotEmpty() }.orEmpty()
        else covers ?: autoPlaylistCovers(source)
    }
    LaunchedEffect(collectionKey, heroCovers, coversKnown) {
        if (coversKnown && coverPrefs.getString(collectionKey, null) != heroCovers.joinToString("\n"))
            coverPrefs.edit().putString(collectionKey, heroCovers.joinToString("\n")).apply()
    }
    // The chosen sort is kept on the phone for each list, so it's still there next time the page
    // opens. Telegram Songs starts newest first.
    val sortPrefs = remember { context.getSharedPreferences("library_sort", android.content.Context.MODE_PRIVATE) }
    var byTitle by rememberSaveable(collectionKey) {
        mutableStateOf(sortPrefs.getBoolean("$collectionKey:title", titleOrderByDefault && collectionKey != "smart:TELEGRAM"))
    }
    // A list with one set order (Liked Songs: newest like first) offers no sort choices.
    if (fixedOrder) { byTitle = titleOrderByDefault }
    // Flips the chosen order. Title starts A to Z; the other order starts newest first.
    var reversed by rememberSaveable(collectionKey) { mutableStateOf(sortPrefs.getBoolean("$collectionKey:reversed", false)) }
    fun saveSort() {
        if (!fixedOrder) sortPrefs.edit().putBoolean("$collectionKey:title", byTitle).putBoolean("$collectionKey:reversed", reversed).apply()
    }
    val list = remember(source, byTitle, reversed) {
        val sorted = when {
            byTitle == titleOrderByDefault -> source
            byTitle -> source.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            else -> source.sortedByDescending { it.addedAtMillis }
        }
        if (reversed) sorted.asReversed() else sorted
    }
    val ascending = if (byTitle) !reversed else reversed
    val showIndex by viewModel.showAlphabetIndex.collectAsState()
    val songActions = rememberLibrarySongActions(viewModel, callbacks.onPlayNext, callbacks.onOpenArtist, callbacks.onOpenAlbum)
    val actions = remember(songActions, onRemoveFromCache, onRemoveFromPlaylist) {
        songActions.withRemoveFromCache(onRemoveFromCache).withRemoveFromPlaylist(onRemoveFromPlaylist)
    }
    CollectionDetailPage(
        title = title,
        actions = actions,
        collectionKey = collectionKey,
        customSortIncluded = true,
        sortToken = "$byTitle:$reversed",
        subtitle = null,
        onSubtitleClick = null,
        // Nothing said about the songs before they're read (it said "0 songs").
        detailLine = detailLine ?: if (songs == null) "" else songCountLine(list),
        hero = { HeroImage(heroCovers, placeholder, showPlaceholder = coversKnown) },
        coverHero = true,
        tintUrls = heroCovers,
        heroFooter = heroFooter,
        songs = list,
        loaded = songs != null,
        callbacks = callbacks,
        indexKey = if (showIndex && byTitle) { song -> song.title } else null,
        emptyText = emptyText,
        menuEnd = menuEnd,
        menu = { close ->
            menu(close)
            val editing = LocalLibraryEditing.current
            val custom = editing?.isCustom == true
            if (!fixedOrder) LibrarySortMenu(if (custom) "Custom" else if (byTitle) "Title" else recentLabel) {
                LibraryMenuItem("Title", Icons.Rounded.SortByAlpha,
                    checked = byTitle && !custom) { editing?.resetOrder(); byTitle = true; reversed = false; saveSort(); close() }
                LibraryMenuDivider()
                LibraryMenuItem(recentLabel, Icons.Rounded.Schedule,
                    checked = !byTitle && !custom) { editing?.resetOrder(); byTitle = false; reversed = false; saveSort(); close() }
                CustomSortMenuItem(close)
                LibraryMenuGroupGap()
                LibraryMenuItem("Ascending", Icons.Rounded.ArrowUpward, checked = ascending && !custom) {
                    editing?.resetOrder(); reversed = !byTitle; saveSort(); close()
                }
                LibraryMenuDivider()
                LibraryMenuItem("Descending", Icons.Rounded.ArrowDownward, checked = !ascending && !custom) {
                    editing?.resetOrder(); reversed = byTitle; saveSort(); close()
                }
                LibraryMenuGroupGap()
                AlphabetIndexMenuItem(showIndex, usable = byTitle && !custom, unusableText = "Title only") {
                    viewModel.setShowAlphabetIndex(!showIndex); close()
                }
            }
        }
    ) { shown, searching ->
        val ids = shown.map { it.telegramMessageId }
        if (!searching) listHeader?.invoke(this)
        itemsIndexed(shown, key = { _, s -> s.telegramMessageId }, contentType = { _, _ -> "song" }) { index, song ->
            Column(librarySongPlacement(song.telegramMessageId).rowEntrance(index)) {
            LibrarySongRow(song = song, actions = actions, onClick = { if (onPickSong != null) onPickSong(song) else callbacks.onPlay(ids, index) },
                subtitle = songSubtitle?.invoke(song) ?: song.artist)
            if (index < shown.lastIndex) LibraryDivider(start = 88.dp)
            }
        }
    }
}

/** Empty rows up to [place] while a page come back to reads its songs again: with no rows there for
 * a moment, the list fell back to its top and lost its place. */
internal fun LazyListScope.holdPlace(place: Int) {
    if (place > 0) items(place + 20, key = { "place_$it" }, contentType = { "place" }) { Spacer(Modifier.height(80.dp)) }
}

/** The YouTube likes as songs, as last read, so Liked Songs is whole at once when come back to. */
private var lastYouTubeLiked: Pair<Any, List<SongEntity>>? = null

/** Liked Songs' list, and which of its songs also have a YouTube copy (song id to video id). */
private class MergedLikes(val songs: List<SongEntity>, val twins: Map<Long, String>)

/**
 * One Liked Songs list from the app's likes and the YouTube account's: newest like first. Likes
 * made in the app since their time was kept come first, newest first; then YouTube's list in its
 * own order (newest first), using the app's copy of a song when it has one; then the app's older
 * likes that aren't on YouTube.
 *
 * A song in both places shows once, as the app's copy (a Telegram or phone file plays without
 * internet and falls back to YouTube): the same video, or a Telegram song whose YouTube copy is
 * known (see SongTwins).
 */
private fun mergeLikes(context: android.content.Context, local: List<SongEntity>, youtube: List<SongEntity>): MergedLikes {
    val twins = HashMap<Long, String>()
    fun key(song: SongEntity): String {
        song.youtubeVideoId?.let { return "v:$it" }
        val twin = com.abn3li.telemusic.data.youtube.SongTwins.youtubeTwin(context, song)
        if (twin != null) { twins[song.telegramMessageId] = twin; return "v:$twin" }
        return com.abn3li.telemusic.data.youtube.SongTwins.key(song).takeIf { it.isNotEmpty() }?.let { "n:$it" } ?: "id:${song.telegramMessageId}"
    }
    val localKeys = local.associateWith(::key)
    val timed = local.mapNotNull { s -> LibraryFollows.likeTime(context, s.telegramMessageId)?.let { s to it } }
        .sortedByDescending { it.second }.map { it.first }
    // Several app copies of one song: the first liked one stands for it.
    val localByKey = HashMap<String, SongEntity>().apply { local.forEach { putIfAbsent(localKeys.getValue(it), it) } }
    val seen = HashSet<String>()
    val out = ArrayList<SongEntity>(local.size + youtube.size)
    timed.forEach { if (seen.add(localKeys.getValue(it))) out += it }
    youtube.forEach { yt -> val k = key(yt); if (seen.add(k)) out += localByKey[k] ?: yt }
    local.forEach { if (seen.add(localKeys.getValue(it))) out += it }
    // Only songs actually shown keep a twin.
    val shown = out.mapTo(HashSet()) { it.telegramMessageId }
    return MergedLikes(out, twins.filterKeys { it in shown })
}

/** Liked Songs as its page lists them (the app's and the YouTube account's likes, newest first), as queue ids. */
internal suspend fun likedSongIds(app: TgMusicApp): List<Long> {
    val repository = app.musicRepository
    val local = repository.observeFavorites(SortField.TITLE, true).first()
    if (!app.youtubeAccount.state.value.signedIn) return local.map { it.telegramMessageId }
    val youtube = repository.queueIdsForStreams(YouTubeLikes.tracks(app).value, useTelegramCopies = false).mapNotNull { repository.getSongById(it) }
    return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { mergeLikes(app, local, youtube).songs.map { it.telegramMessageId } }
}

/** The phone mark: a song saved on this phone. */
internal val PhoneMark = Icons.Rounded.PhoneAndroid to androidx.compose.ui.graphics.Color(0xFF8E8E93)

/** The Telegram mark. */
internal val TelegramMark = Icons.AutoMirrored.Rounded.Send to androidx.compose.ui.graphics.Color(0xFF2AA3DF)

/** The YouTube mark, beside a Telegram or phone song's own when it has a YouTube copy too. */
internal val YouTubeMark = Icons.Rounded.PlayCircle to androidx.compose.ui.graphics.Color(0xFFFF3B5C)

/** Where a song comes from, as a small coloured mark: Telegram, the phone, or YouTube. */
internal fun songSourceMark(song: SongEntity): Pair<androidx.compose.ui.graphics.vector.ImageVector, androidx.compose.ui.graphics.Color> = when {
    song.telegramFileId != 0 -> TelegramMark
    song.isLocalImport -> PhoneMark
    else -> Icons.Rounded.PlayCircle to androidx.compose.ui.graphics.Color(0xFFFF3B5C)
}

/** "Drake feat. Future" / "Drake, Future" -> "Drake". */
private fun leadArtist(artist: String): String =
    artist.split(Regex("""\s+(?:feat\.?|ft\.?|featuring)\s+|,\s*""", RegexOption.IGNORE_CASE)).first().trim()

private fun songCountLine(songs: List<SongEntity>): String {
    val minutes = songs.sumOf { it.durationSeconds.toLong() } / 60
    val count = "${songs.size} ${if (songs.size == 1) "Song" else "Songs"}"
    return if (minutes > 0) "$count, about $minutes minutes" else count
}

/** A page's cover from [urls]: four make a 2x2 one. The icon only when there's no picture: behind
 * one, it showed through as the picture faded in. */
@Composable
internal fun BoxScope.HeroImage(urls: List<String>, placeholder: ImageVector, showPlaceholder: Boolean = true) {
    var failed by remember(urls) { mutableStateOf(false) }
    Box(Modifier.matchParentSize().background(LocalPalette.current.raised), contentAlignment = Alignment.Center) {
        // A share of the width: the same size as before on a full-width page, smaller in a cover.
        if (showPlaceholder && (urls.isEmpty() || failed)) Icon(placeholder, null, tint = ink.copy(alpha = 0.25f), modifier = Modifier.fillMaxWidth(0.3f).aspectRatio(1f))
    }
    CoverImages(urls, Modifier.matchParentSize(), onFailed = { failed = true }, fade = true)
}

@Composable
internal fun SectionHeader(title: String, onMore: (() -> Unit)?) {
    // The title itself opens the section, with a chevron after it.
    Row(
        Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 8.dp).heightIn(min = 48.dp)
            .then(
                if (onMore != null) Modifier
                    .semantics { contentDescription = "See all $title" }
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onMore)
                else Modifier
            )
            .padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        if (onMore != null) {
            Spacer(Modifier.width(4.dp))
            Icon(androidx.compose.material.icons.Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = ink.copy(alpha = 0.55f), modifier = Modifier.size(26.dp))
        }
    }
}

/**
 * Album / artist / playlist page: a full-bleed hero (artwork fading into black, title, subtitle,
 * detail line, Shuffle / Play / Search), then the songs. The floating back button and actions
 * gain a solid bar as the hero scrolls away. Search swaps the hero for a search field.
 */
@Composable
internal fun CollectionDetailPage(
    title: String,
    actions: LibrarySongActions,
    collectionKey: String,
    sortToken: String = "",
    customSortIncluded: Boolean = false,
    subtitle: String?,
    onSubtitleClick: (() -> Unit)?,
    detailLine: String,
    hero: @Composable BoxScope.() -> Unit,
    // The artwork the page takes its colour from (see ArtworkTintedPage).
    tintUrls: List<String> = emptyList(),
    songs: List<SongEntity>,
    loaded: Boolean,
    callbacks: LibraryCallbacks,
    favorite: Boolean? = null,
    onFavorite: () -> Unit = {},
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    // Rows after Reorder, at the very end of the menu (a red Delete).
    menuEnd: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    // Set to show the A–Z strip (only for a title-sorted list): which text of a song it indexes.
    indexKey: ((SongEntity) -> String)? = null,
    // Under the Play / Shuffle buttons.
    heroFooter: (@Composable ColumnScope.() -> Unit)? = null,
    emptyText: String = "No songs here yet",
    coverHero: Boolean = false,
    body: LazyListScope.(shown: List<SongEntity>, searching: Boolean) -> Unit
) {
    val editing = rememberLibraryEditing(collectionKey, sortToken)
    val ordered = remember(songs, editing.order, editing.isCustom, editing.draft, editing.reordering) { editing.ordered(songs) }
    val listState = rememberLazyListState()
    LaunchedEffect(editing.active) {
        if (editing.selecting && listState.firstVisibleItemIndex == 0) listState.scrollToItem(0)
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalLibraryEditing provides editing, LocalEditingListState provides listState, LocalEditingSongs provides songs) {
    Box(Modifier.fillMaxSize()) {
    DetailPageScaffold(
    title = title,
    tintUrls = tintUrls,
    subtitle = subtitle,
    onSubtitleClick = onSubtitleClick,
    detailLine = detailLine,
    hero = hero,
    coverHero = coverHero,
    items = ordered,
    listState = listState,
    loaded = loaded,
    onBack = { if (editing.active) editing.cancel() else callbacks.onBack() },
    emptyText = emptyText,
    matches = { song, query -> song.title.contains(query, true) || song.artist.contains(query, true) || song.album.orEmpty().contains(query, true) },
    favorite = favorite,
    onFavorite = onFavorite,
    menu = { close -> menu?.invoke(this, close); if (!customSortIncluded) CustomSortMenuItem(close); EditingMenuItem(editing, songs, close); menuEnd?.invoke(this, close) },
    indexKey = if (editing.active || editing.isCustom) null else indexKey,
    heroActions = { shown, openSearch ->
        val ids = remember(shown) { shown.map { it.telegramMessageId } }
        // This page's own list is the one playing (in any order - the page may be sorted
        // differently from when it was started): Shuffle and Play then show and change the
        // current playback instead of starting the list over.
        val playback = LocalCollectionPlayback.current
        val isThisPlaying = remember(playback.sourceIds, ids) {
            ids.isNotEmpty() && playback.sourceIds.size == ids.size && playback.sourceIds.toSet() == ids.toSet()
        }
        val shuffleOn = isThisPlaying && playback.isShuffled
        val playingNow = isThisPlaying && playback.isPlaying
        HeroButtonRow {
            HeroButton(Icons.Rounded.Shuffle, if (shuffleOn) "Shuffle on" else "Shuffle", enabled = songs.isNotEmpty() && !editing.active, active = shuffleOn) {
                if (isThisPlaying) callbacks.onToggleShuffle() else callbacks.onPlayCollection(ids, true)
            }
            HeroButton(
                if (playingNow) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                if (playingNow) "Pause" else "Play",
                enabled = songs.isNotEmpty() && !editing.active,
                primary = true
            ) {
                if (isThisPlaying) callbacks.onTogglePlayPause() else callbacks.onPlayCollection(ids, false)
            }
            HeroButton(Icons.Rounded.Search, "Search", enabled = songs.isNotEmpty() && !editing.active, onClick = openSearch)
        }
        // Always takes its room, so the title doesn't jump when it appears.
        Box(Modifier.fillMaxWidth().height(30.dp), contentAlignment = Alignment.BottomCenter) {
            if (isThisPlaying) PlaybackStatusLine(playing = playingNow, shuffled = shuffleOn)
        }
        heroFooter?.let { footer ->
            Spacer(Modifier.height(16.dp))
            footer()
            Spacer(Modifier.height(4.dp))
        }
    },
    body = { shown, searching ->
        body(shown, searching)
        if (editing.selecting) item("editing_space") { Spacer(Modifier.height(96.dp)) }
    }
)
    LibraryEditingBar(editing, ordered, actions, callbacks.onPlayCollection)
    }
    }
}

/** The Shuffle / Play / Search row under a detail page's title. */
@Composable
internal fun HeroButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
        content = content
    )
}

/**
 * The layout every album / artist / playlist page shares, library or YouTube alike: the hero
 * (artwork fading into black, title, [subtitle], [detailLine], then [heroActions] - its buttons),
 * the rows from [body], the top bar that becomes frosted as the hero scrolls away, and in-page
 * search ([matches] decides which [items] a query keeps; [heroActions] gets openSearch).
 */
@Composable
internal fun <T> DetailPageScaffold(
    title: String,
    tintUrls: List<String> = emptyList(),
    subtitle: String?,
    onSubtitleClick: (() -> Unit)?,
    detailLine: String,
    hero: @Composable BoxScope.() -> Unit,
    items: List<T>,
    loaded: Boolean,
    onBack: () -> Unit,
    matches: (T, String) -> Boolean,
    heroActions: @Composable ColumnScope.(shown: List<T>, openSearch: () -> Unit) -> Unit,
    favorite: Boolean? = null,
    onFavorite: () -> Unit = {},
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)? = null,
    indexKey: ((T) -> String)? = null,
    emptyText: String = "No songs here yet",
    // False when the page has other content below (an artist's album shelves): no empty-list
    // message over it. An in-page search with no matches still says "No results".
    showEmptyText: Boolean = true,
    listState: androidx.compose.foundation.lazy.LazyListState = rememberLazyListState(),
    // A playlist: [hero] as a square cover in the middle of the coloured page, the title under it.
    coverHero: Boolean = false,
    body: LazyListScope.(shown: List<T>, searching: Boolean) -> Unit
) = ArtworkTintedPage(tintUrls) { tinted ->
    val scope = rememberCoroutineScope()
    val configuration = LocalConfiguration.current
    val statusBar = heroTopInset()
    val backdrop = rememberFrostedBackdrop()
    val captureForDock = LocalFrostedDockVisible.current
    val heroHeight = (configuration.screenHeightDp.dp * 0.6f).coerceIn(380.dp, 560.dp) + statusBar
    // A cover hero is as tall as what it holds: measured once it's laid out.
    val fixedHeroPx = with(LocalDensity.current) { heroHeight.toPx() }
    var heroHeightPx by remember(fixedHeroPx) { androidx.compose.runtime.mutableFloatStateOf(fixedHeroPx) }
    val coverSize = (configuration.screenWidthDp.dp * 0.75f).coerceIn(200.dp, 320.dp)
    // A coloured playlist page fades from a lighter shade of its colour at the top to a deeper one below.
    val pagePaper = paper
    val fadeTop = remember(pagePaper, coverHero, tinted) { if (coverHero && tinted) pagePaper.atLightness { (it + 0.14f).coerceAtMost(0.44f) } else pagePaper }
    val fadeBottom = remember(pagePaper, coverHero, tinted) { if (coverHero && tinted) pagePaper.atLightness { it * 0.55f } else pagePaper }
    var searching by rememberSaveable { mutableStateOf(false) }
    var searchText by rememberSaveable { mutableStateOf("") }
    // Where the list was when the page was left, if it's being come back to.
    val place = remember { listState.firstVisibleItemIndex }
    val editing = LocalLibraryEditing.current
    LaunchedEffect(editing?.active) { if (editing?.active == true) { searchText = ""; searching = false } }
    val query by produceState(searchText, searchText) {
        if (searchText.isNotBlank()) delay(150)
        value = searchText
    }
    val shown = remember(items, query) {
        if (query.isBlank()) items else items.filter { matches(it, query) }
    }
    val collapse by remember(searching) {
        derivedStateOf {
            when {
                searching || editing?.active == true -> 1f
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> ((listState.firstVisibleItemScrollOffset - heroHeightPx * 0.55f) / (heroHeightPx * 0.2f)).coerceIn(0f, 1f)
            }
        }
    }
    val showFrostedHeader by remember(searching) { derivedStateOf { collapse > 0f } }
    val closeSearch = {
        searchText = ""
        searching = false
        scope.launch { listState.scrollToItem(0) }
    }
    if (searching) BackHandler { closeSearch() }

    // A–Z strip: letter -> first song under it, rebuilt only when the list changes.
    var barHeightPx by remember { mutableIntStateOf(0) }
    // Where the top bar ends on screen: the big title and buttons fade out before they reach it.
    val barBottom = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val indexActive = indexKey != null && !searching && shown.isNotEmpty()
    val firstIndexOf = remember(shown, indexKey) {
        if (indexKey == null) emptyMap()
        else HashMap<String, Int>().apply { shown.forEachIndexed { i, song -> putIfAbsent(indexLetterOf(indexKey(song)), i) } }
    }
    var jumpRequest by remember { mutableStateOf<JumpRequest?>(null) }
    LaunchedEffect(listState) {
        // Conflated like the Songs page: a fast slide costs one jump per frame. Item 0 is the
        // hero; the negative offset parks the song just under the solid top bar.
        snapshotFlow { jumpRequest }.collect { request ->
            if (request != null) listState.scrollToItem(1 + request.index, -barHeightPx)
        }
    }
    val showStrip by remember { derivedStateOf { collapse >= 1f } }
    // The status bar goes see-through over the cover: light icons over it, the theme's own once
    // the bar has filled in (flips only then - not every scrolled frame).
    val heroToken = remember { Any() }
    DisposableEffect(Unit) {
        SystemBarsState.heroPages++
        onDispose {
            SystemBarsState.heroPages--
            SystemBarsState.heroesOverPhoto.remove(heroToken)
        }
    }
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
            .then(if (coverHero && tinted) Modifier.background(Brush.verticalGradient(listOf(pagePaper, fadeBottom))) else Modifier.background(paper))
    ) {
        val barsLayer = remember { PlayingBarsLayer() }
        val entrance = rememberRowEntrance()
        CompositionLocalProvider(LocalPlayingBarsLayer provides barsLayer, LocalRowEntrance provides entrance) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().playingBarsLayer(barsLayer).libraryReorderGestures(editing, listState).then(
            if ((captureForDock || showFrostedHeader) && !SystemBarsState.playerOpen) Modifier.frostedBackdropSource(backdrop, paper) else Modifier
        )) {
            if (editing?.active == true || !searching) {
                item("hero") {
                    val editingNow = editing?.active == true
                    // Back from Select/Reorder: the songs snap into place and only the cover fades in.
                    val heroAlpha = remember { Animatable(if (editingNow || editing?.returning == true) 0f else 1f) }
                    LaunchedEffect(editingNow) {
                        if (editingNow) heroAlpha.snapTo(0f)
                        else if (heroAlpha.value < 1f) heroAlpha.animateTo(1f, tween(240, easing = FastOutSlowInEasing))
                    }
                    Box(Modifier.fillMaxWidth().layout { measurable, constraints ->
                        val placeable = if (coverHero) measurable.measure(constraints.copy(minHeight = 0))
                            else measurable.measure(constraints.copy(minHeight = heroHeightPx.roundToInt(), maxHeight = heroHeightPx.roundToInt()))
                        if (coverHero && heroHeightPx != placeable.height.toFloat()) heroHeightPx = placeable.height.toFloat()
                        val full = placeable.height
                        // Editing keeps the cover composed and measured but unplaced (nothing drawn or
                        // tappable), so Done/Cancel only places it again instead of building it.
                        layout(placeable.width, if (editingNow) (statusBar + LibraryBarHeight).roundToPx() else full) {
                            if (!editingNow) placeable.place(0, 0)
                        }
                    }.clipToBounds().graphicsLayer { alpha = heroAlpha.value }) {
                        if (coverHero) Box(
                            // A little light from above, as if the cover glowed onto the page.
                            Modifier.matchParentSize().background(
                                if (tinted) Brush.verticalGradient(0f to fadeTop, 1f to pagePaper)
                                else Brush.verticalGradient(0f to Color.White.copy(alpha = 0.07f), 0.7f to Color.Transparent)
                            )
                        ) else {
                        Box(
                            Modifier.matchParentSize().graphicsLayer {
                                // Slower than the page: the cover lags behind as it scrolls away.
                                translationY = if (listState.firstVisibleItemIndex == 0) listState.firstVisibleItemScrollOffset * 0.45f else 0f
                            }
                        ) { hero() }
                        // Only where the fades show: a shade under the status bar and the fade into
                        // the page. (One full-size overlay also painted the clear middle every frame.)
                        Box(
                            Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.18f).background(
                                Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.32f), Color.Transparent))
                            )
                        )
                        Box(
                            // Deep enough under the title and buttons that white text reads on any artwork.
                            Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.62f).background(
                                Brush.verticalGradient(0f to Color.Transparent, 0.32f to paper.copy(alpha = 0.45f),
                                    0.6f to paper.copy(alpha = 0.86f), 1f to paper)
                            )
                        )
                        }
                        Column(
                            Modifier.then(if (coverHero) Modifier.fillMaxWidth() else Modifier.fillMaxSize()).padding(horizontal = 16.dp).padding(bottom = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (coverHero) {
                                Spacer(Modifier.height(statusBar + 58.dp))
                                Box(
                                    Modifier.size(coverSize).slideUnderBar(barBottom, 18.dp, RoundedCornerShape(12.dp))
                                ) { hero() }
                                Spacer(Modifier.height(16.dp))
                                Text(
                                    title,
                                    color = ink,
                                    fontSize = (if (title.length <= 18) 30 else if (title.length <= 32) 26 else 22).sp,
                                    lineHeight = (if (title.length <= 18) 34 else if (title.length <= 32) 30 else 26).sp,
                                    letterSpacing = (-0.6).sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fadeBeforeBar(barBottom)
                                )
                            } else {
                            Spacer(Modifier.height(88.dp))
                            Spacer(Modifier.weight(1f))
                            val titleSize = when {
                                title.length <= 6 -> 64
                                title.length <= 10 -> 54
                                title.length <= 15 -> 44
                                title.length <= 28 -> 36
                                else -> 30
                            }
                            Text(
                                title,
                                color = ink,
                                fontSize = titleSize.sp,
                                lineHeight = (titleSize * 1.02f).sp,
                                letterSpacing = (-1.2).sp,
                                fontWeight = FontWeight.Black,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fadeBeforeBar(barBottom)
                            )
                            }
                            if (subtitle != null) {
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    subtitle,
                                    color = ink,
                                    fontSize = 17.sp,
                                    fontWeight = FontWeight.Medium,
                                    textAlign = TextAlign.Center,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fadeBeforeBar(barBottom).then(if (onSubtitleClick != null) Modifier.clickable(onClick = onSubtitleClick) else Modifier)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                detailLine,
                                color = ink.copy(alpha = 0.6f),
                                fontSize = 15.sp,
                                lineHeight = 20.sp,
                                textAlign = TextAlign.Center,
                                maxLines = 2,
                                modifier = Modifier.fadeBeforeBar(barBottom)
                            )
                            Spacer(Modifier.height(24.dp))
                            Column(Modifier.fadeBeforeBar(barBottom), horizontalAlignment = Alignment.CenterHorizontally) {
                                heroActions(shown) {
                                    searching = true
                                    scope.launch { listState.scrollToItem(0) }
                                }
                            }
                        }
                    }
                }
            } else {
                item("search") {
                    Box(Modifier.fillMaxWidth().padding(top = 64.dp + statusBar)) {
                        LibrarySearchField(searchText, "Search in $title", { searchText = it })
                    }
                }
            }
            if (loaded && shown.isEmpty() && (searching || showEmptyText)) {
                item("empty") {
                    Text(
                        if (searching) "No results" else emptyText,
                        color = ink.copy(alpha = 0.55f),
                        fontSize = 15.sp,
                        // Under the centred cover, the line sits in the middle too.
                        textAlign = if (coverHero) TextAlign.Center else null,
                        modifier = Modifier.then(if (coverHero) Modifier.fillMaxWidth() else Modifier)
                            .padding(horizontal = 24.dp, vertical = 16.dp)
                    )
                }
            }
            if (!loaded) holdPlace(place)
            body(shown, searching)
            item("bottom_inset") { Spacer(Modifier.height(LocalMiniPlayerInset.current + 24.dp)) }
        }
        }

        // Fades in once the cover has scrolled away, so it never sits on top of the artwork.
        if (indexActive) {
            AnimatedVisibility(
                visible = showStrip,
                enter = fadeIn(tween(150)),
                exit = fadeOut(tween(150)),
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(
                        top = with(LocalDensity.current) { barHeightPx.toDp() } + 8.dp,
                        bottom = LocalMiniPlayerInset.current + 8.dp
                    )
            ) {
                AlphabetIndexBar(
                    letters = IndexLetters,
                    onLetter = { letter ->
                        val at = IndexLetters.indexOf(letter)
                        val index = (IndexLetters.drop(at) + IndexLetters.take(at).reversed()).firstNotNullOfOrNull { firstIndexOf[it] }
                        if (index != null) jumpRequest = JumpRequest(index)
                    }
                )
            }
        }

        DetailTopBar(
            title = title,
            collapse = { collapse },
            onBack = if (searching) { { closeSearch(); Unit } } else onBack,
            favorite = favorite,
            onFavorite = onFavorite,
            menu = menu,
            statusBar = statusBar,
            backdrop = backdrop,
            modifier = Modifier.onSizeChanged { barHeightPx = it.height }
                .onGloballyPositioned { barBottom.floatValue = it.positionInRoot().y + it.size.height }
        )
    }
}

@Composable
internal fun HeroButton(
    icon: ImageVector,
    description: String,
    enabled: Boolean,
    active: Boolean = false,
    // The wide Play in the middle: filled with the ink, its icon and word in the page colour.
    primary: Boolean = false,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    // [active] (Shuffle while it's on): filled with the accent, so the state reads at a glance.
    val fill by animateColorAsState(
        when {
            primary -> ink
            active -> AppAccent
            else -> ink.copy(alpha = 0.1f)
        },
        tween(200),
        label = "heroButtonFill"
    )
    val interaction = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(interaction)
            .alpha(if (enabled) 1f else 0.42f)
            .then(if (primary) Modifier.width(168.dp).height(56.dp) else Modifier.size(54.dp))
            .clip(CircleShape)
            .background(fill)
            .clickable(
                enabled = enabled,
                interactionSource = interaction,
                indication = null
            ) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) {
        if (primary) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = paper, modifier = Modifier.size(32.dp))
                Spacer(Modifier.width(8.dp))
                Text(description, color = paper, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            }
        } else {
            Icon(icon, description, tint = if (active) Color.White else ink, modifier = Modifier.size(26.dp))
        }
    }
}

/** "Playing · Shuffled" under the buttons of the list that's playing - pink while shuffled. A
 * still icon, not moving bars: an endless animation would keep the screen redrawing. */
@Composable
private fun PlaybackStatusLine(playing: Boolean, shuffled: Boolean) {
    val color = if (shuffled) AppAccent else ink.copy(alpha = 0.75f)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = color, modifier = Modifier.size(16.dp))
        Text(
            (if (playing) "Playing" else "Paused") + (if (shuffled) " · Shuffled" else " · In order"),
            color = color,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun DetailTopBar(
    title: String,
    collapse: () -> Float,
    onBack: () -> Unit,
    favorite: Boolean?,
    onFavorite: () -> Unit,
    menu: (@Composable ColumnScope.(close: () -> Unit) -> Unit)?,
    statusBar: Dp,
    backdrop: FrostedBackdrop,
    modifier: Modifier = Modifier
) {
    val progress = collapse()
    // Over the cover the buttons are white on a dark disc; once the bar has filled in with the
    // page colour they take the theme's own ink.
    val inkNow = ink
    val barInk = lerp(Color.White, ink, progress)
    var menuOpen by remember { mutableStateOf(false) }
    val editing = LocalLibraryEditing.current
    Box(modifier.fillMaxWidth()) {
        FrostedHeaderBackground(backdrop, collapse)
        if (editing?.active == true) {
            LibraryEditingTopBar(editing, Modifier.padding(top = statusBar))
            return@Box
        }
        Box(
            Modifier.fillMaxWidth()
                .padding(top = statusBar)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Text(
                title,
                color = ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 110.dp)
                    .graphicsLayer { alpha = ((collapse() - 0.85f) / 0.15f).coerceIn(0f, 1f) }
            )
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .drawBehind { drawBarDisc(progress, inkNow) }
                        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onBack),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBackIos, "Back", tint = barInk, modifier = Modifier.padding(start = 4.dp).size(18.dp))
                }
                Spacer(Modifier.weight(1f))
                Row(
                    Modifier.height(38.dp).clip(RoundedCornerShape(19.dp)).drawBehind { drawBarDisc(progress, inkNow) }.padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (favorite != null) {
                        Box(
                            Modifier.size(34.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onFavorite),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                                contentDescription = "Favorite",
                                tint = if (favorite) AppAccent else barInk,
                                modifier = Modifier.size(22.dp)
                            )
                        }
                        if (menu != null) {
                            Spacer(Modifier.width(1.dp).height(18.dp).background(barInk.copy(alpha = 0.25f)))
                        }
                    }
                    if (menu != null) {
                        Box {
                            Box(
                                Modifier.size(34.dp).clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { menuOpen = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Rounded.MoreHoriz, "More", tint = barInk, modifier = Modifier.size(26.dp))
                            }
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
