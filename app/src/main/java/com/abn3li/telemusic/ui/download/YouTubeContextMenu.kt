package com.abn3li.telemusic.ui.download

import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.*
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.download.ytDlpStableSongId
import com.abn3li.telemusic.repository.DiscoveryRepository
import com.abn3li.telemusic.ui.library.*
import com.abn3li.telemusic.ui.theme.ink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.abn3li.telemusic.ui.theme.MenuIcons
import com.abn3li.telemusic.ui.message.AppMessages

private data class YouTubeMenuRequest(val track: BrowseTrack?, val collection: BrowseCollection?,
    val anchor: Float, val play: () -> Unit, val download: (() -> Unit)? = null,
    val beforeOpen: () -> Unit = {}, val remove: (() -> Unit)? = null,
    val removeTrack: ((BrowseTrack) -> Unit)? = null, val button: androidx.compose.ui.geometry.Rect? = null)

/** Only the open menu observes library state; cards hold no timers or network jobs. */
@Stable
internal class YouTubeMenus internal constructor(
    private val show: (BrowseTrack?, BrowseCollection?, Float, () -> Unit, (() -> Unit)?, () -> Unit, (() -> Unit)?, ((BrowseTrack) -> Unit)?, androidx.compose.ui.geometry.Rect?) -> Unit
) {
    fun track(track: BrowseTrack, anchor: Float, play: () -> Unit, download: (() -> Unit)? = null,
        beforeOpen: () -> Unit = {}, removeTrack: ((BrowseTrack) -> Unit)? = null, button: androidx.compose.ui.geometry.Rect? = null) =
        show(track, null, anchor, play, download, beforeOpen, null, removeTrack, button)
    fun collection(collection: BrowseCollection, anchor: Float, open: () -> Unit, remove: (() -> Unit)? = null) =
        show(null, collection, anchor, open, null, {}, remove, null, null)
}

/** On a playlist's own page: takes one of its songs out (offered only where the account can). */
internal val LocalRemoveFromYouTubePlaylist = staticCompositionLocalOf<((BrowseTrack) -> Unit)?> { null }

internal val LocalYouTubeMenus = staticCompositionLocalOf<YouTubeMenus> {
    error("YouTube menu provider is missing")
}

/** A YouTube track's ••• at the end of its row, after its download mark (it follows the library, so
 * it shows as soon as the download ends and goes when the download is deleted): opens the same menu as a long press, beside the button. */
@Composable
internal fun YouTubeTrackMoreButton(track: BrowseTrack, onClick: () -> Unit, onDownload: (() -> Unit)?, downloading: Boolean) {
    val menus = LocalYouTubeMenus.current
    val removeTrack = LocalRemoveFromYouTubePlaylist.current?.takeIf { track.setVideoId != null }
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    val repository = (LocalContext.current.applicationContext as TgMusicApp).musicRepository
    // Only the row whose own state changes is drawn again.
    val downloadedIds = repository.downloadedVideoIds.collectAsState()
    val downloaded by remember(track.videoId) { derivedStateOf { track.videoId in downloadedIds.value } }
    androidx.compose.foundation.layout.Row(verticalAlignment = Alignment.CenterVertically) {
        if (downloaded) DownloadedMark()
        else if (downloading) CalmSpinner(color = ink.copy(alpha = 0.5f), strokeWidth = 1.5.dp, modifier = Modifier.size(14.dp))
        Box(
            Modifier.size(44.dp)
                .onPlaced { coordinates[0] = it }
                .clickable(onClickLabel = "Options for ${track.title}",
                    interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    val c = coordinates[0]?.takeIf { it.isAttached }
                    menus.track(track, c?.positionInWindow()?.y ?: 0f, onClick, onDownload, removeTrack = removeTrack,
                        button = c?.boundsInWindow())
                },
            contentAlignment = Alignment.Center
        ) { MoreDots(lit = false) }
    }
}

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.youtubeTrackActions(track: BrowseTrack, onClick: () -> Unit,
    onDownload: (() -> Unit)? = null, beforeOpen: () -> Unit = {},
    // Given by a card that presses in under the finger (see pressIn).
    interaction: MutableInteractionSource? = null): Modifier = composed {
    val menus = LocalYouTubeMenus.current
    val removeTrack = LocalRemoveFromYouTubePlaylist.current?.takeIf { track.setVideoId != null }
    val haptics = LocalHapticFeedback.current
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onPlaced { coordinates[0] = it }.combinedClickable(
        interactionSource = interaction ?: remember { MutableInteractionSource() }, indication = null,
        onClick = onClick, onLongClickLabel = "Options for ${track.title}", onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            menus.track(track, coordinates[0]?.takeIf { it.isAttached }?.positionInWindow()?.y ?: 0f, onClick, onDownload, beforeOpen, removeTrack)
        })
}

@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.youtubeCollectionActions(collection: BrowseCollection, onClick: () -> Unit): Modifier =
    youtubeCollectionActions(collection, onClick, null)

/** [youtubeCollectionActions] whose hold menu also offers [onRemove] (an imported playlist). */
@OptIn(ExperimentalFoundationApi::class)
internal fun Modifier.youtubeCollectionActions(collection: BrowseCollection, onClick: () -> Unit,
    onRemove: (() -> Unit)? = null, interaction: MutableInteractionSource? = null): Modifier = composed {
    val menus = LocalYouTubeMenus.current
    val haptics = LocalHapticFeedback.current
    val coordinates = remember { arrayOfNulls<LayoutCoordinates>(1) }
    onPlaced { coordinates[0] = it }.combinedClickable(
        interactionSource = interaction ?: remember { MutableInteractionSource() }, indication = null,
        onClick = onClick, onLongClickLabel = "Options for ${collection.title}", onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            menus.collection(collection, coordinates[0]?.takeIf { it.isAttached }?.positionInWindow()?.y ?: 0f, onClick, onRemove)
        })
}

internal fun youtubeCollectionLink(collection: BrowseCollection): String? = when {
    collection.browseId.startsWith("VL") -> "https://music.youtube.com/playlist?list=${java.net.URLEncoder.encode(collection.browseId.removePrefix("VL"), "UTF-8")}"
    collection.browseId.startsWith("UC") -> "https://music.youtube.com/channel/${java.net.URLEncoder.encode(collection.browseId, "UTF-8")}"
    collection.browseId.startsWith("MPRE") -> "https://music.youtube.com/browse/${java.net.URLEncoder.encode(collection.browseId, "UTF-8")}"
    else -> null // Local synthetic shelves have no public link to share.
}

private data class YouTubeMenuActions(val open: (BrowseCollection) -> Unit,
    val play: (List<BrowseTrack>, Int, Boolean) -> Unit, val playNext: (List<Long>) -> Unit)

private val LocalYouTubeMenuActions = staticCompositionLocalOf<YouTubeMenuActions> {
    error("YouTube menu actions are missing")
}

@Composable
internal fun YouTubeContextProvider(onOpen: (BrowseCollection) -> Unit,
    onPlay: (List<BrowseTrack>, Int, Boolean) -> Unit, onPlayNext: (List<Long>) -> Unit,
    content: @Composable () -> Unit) {
    val actions = remember(onOpen, onPlay, onPlayNext) { YouTubeMenuActions(onOpen, onPlay, onPlayNext) }
    CompositionLocalProvider(LocalYouTubeMenuActions provides actions) { YouTubeContextHost(content) }
}

/** Dialogs need their own host so the popup belongs to the window above the page. */
@Composable
internal fun YouTubeContextHost(content: @Composable () -> Unit) {
    val actions = LocalYouTubeMenuActions.current
    var request by remember { mutableStateOf<YouTubeMenuRequest?>(null) }
    var conflict by remember { mutableStateOf<DownloadConflict?>(null) }
    val downloads = remember { mutableStateListOf<String>() }
    val imports = remember { mutableStateListOf<String>() }
    val menus = remember { YouTubeMenus { track, collection, anchor, play, download, beforeOpen, remove, removeTrack, button ->
        request = YouTubeMenuRequest(track, collection, anchor, play, download, beforeOpen, remove, removeTrack, button)
    } }
    CompositionLocalProvider(LocalYouTubeMenus provides menus) {
        content()
        request?.let { selected ->
            key(selected) {
                YouTubeOptions(selected, onDismiss = { request = null }, actions.open, actions.play, actions.playNext,
                    onConflict = { conflict = it }, downloads = downloads, imports = imports)
            }
        }
        conflict?.let { DownloadAnywayPrompt(it) { conflict = null } }
    }
}

/** What the account can tell YouTube about a Home item: "Not interested" takes it off Home, with Undo. */
@Composable
private fun OpinionItems(id: String, opinions: List<FeedOpinion>, onAction: (() -> Unit) -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TgMusicApp
    opinions.forEach { opinion ->
        CardDivider()
        CardItem(opinion.label, if (opinion.hides) MenuIcons.NotInterested else MenuIcons.Check) { onAction {
            app.workScope.launch {
                val sent = app.discoveryRepository.sendOpinion(id, opinion)
                when {
                    !sent -> AppMessages.show(app, "Couldn't tell YouTube. Pull down to refresh Home and try again.")
                    !opinion.hides -> AppMessages.show(app, "Saved. You'll get more like this")
                    opinion.undoToken == null -> AppMessages.show(app, "Removed from Home")
                    else -> AppMessages.show(app, "Removed from Home", long = true, action = "Undo") {
                        app.workScope.launch {
                            if (!app.discoveryRepository.undoOpinion(id, opinion)) AppMessages.show(app, "Couldn't undo. Try again.")
                        }
                    }
                }
            }
        } }
    }
}

@Composable
private fun YouTubeOptions(request: YouTubeMenuRequest, onDismiss: () -> Unit,
    onOpen: (BrowseCollection) -> Unit, onPlay: (List<BrowseTrack>, Int, Boolean) -> Unit,
    onPlayNext: (List<Long>) -> Unit, onConflict: (DownloadConflict) -> Unit,
    downloads: MutableList<String>, imports: MutableList<String>) {
    val context = LocalContext.current
    val app = context.applicationContext as TgMusicApp
    val repository = app.musicRepository
    val track = request.track
    val collection = request.collection
    val title = track?.title ?: collection!!.title
    val subtitle = track?.artist ?: collection?.subtitle
    val artwork = track?.thumbnailUrl ?: collection?.thumbnailUrl
    var song by remember { mutableStateOf<SongEntity?>(null) }
    var loaded by remember { mutableStateOf(track == null) }
    var playlistsOpen by remember { mutableStateOf(false) }
    val playlistFlow = remember(repository) { repository.observePlaylists() }
    val playlists by playlistFlow.collectAsState(initial = emptyList())
    LaunchedEffect(track?.videoId) {
        if (track != null) song = repository.getSongById(ytDlpStableSongId(track.videoId))
        loaded = true
    }
    fun toast(message: String) = AppMessages.show(context, message)
    fun work(action: suspend () -> Unit) {
        app.workScope.launch {
            try { action() }
            catch (e: CancellationException) { throw e }
            catch (_: Exception) { toast("Couldn't complete this action. Try again.") }
        }
    }
    fun share(link: String) {
        context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, link), title))
    }
    suspend fun savedSong(): SongEntity = repository.importPlaylistTrackAsStreamable(track!!)
    suspend fun collectionTracks(): List<BrowseTrack> {
        val page = app.discoveryRepository.browse(collection!!.browseId, collection.params)
        return page.tracks.ifEmpty { page.artist?.topSongs.orEmpty() }
    }
    LibraryContextMenu(request.anchor, onDismiss, button = request.button) { maxHeight, onAction ->
        Column(Modifier.fillMaxWidth().heightIn(max = maxHeight)
            .graphicsLayer { shape = RoundedCornerShape(18.dp); clip = true }
            .background(LibraryCardColor)
            .border(0.5.dp, ink.copy(alpha = 0.12f), RoundedCornerShape(18.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = {})) {
            Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Thumbnail(artwork, Modifier.size(44.dp), 6, 150)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
                    Text(title, color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(subtitle ?: collection?.kind?.name?.lowercase()?.replaceFirstChar { it.uppercase() }.orEmpty(),
                        color = ink.copy(alpha = .55f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            CardDivider()
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                if (track != null) {
                    CardItem("Play", MenuIcons.Play) { onAction(request.play) }
                    CardDivider()
                    CardItem("Play Next", MenuIcons.PlayNext) { onAction { work {
                        val id = withContext(Dispatchers.Default) { repository.queueIdsForStreams(listOf(track)).single() }
                        onPlayNext(listOf(id)); toast("Playing next")
                    } } }
                    CardDivider()
                    CardItem("Add to Playlist", MenuIcons.AddToPlaylist, expandable = true, expanded = playlistsOpen) {
                        playlistsOpen = !playlistsOpen
                    }
                    AnimatedVisibility(playlistsOpen) {
                        PlaylistPicker(playlists, onPick = { playlist -> onAction { work {
                            repository.addSongToPlaylist(playlist.id, savedSong()); toast("Added to ${playlist.name}")
                        } } }, onCreate = { name -> onAction { work {
                            val saved = savedSong()
                            repository.addSongToPlaylist(repository.createPlaylist(name), saved); toast("Added to $name")
                        } } }, youtubeIds = listOf(track.videoId), onAction = onAction)
                    }
                    CardDivider()
                    CardItem(if (song?.isFavorite == true) "Remove from Favorites" else "Add to Favorites",
                        if (song?.isFavorite == true) MenuIcons.StarFilled else MenuIcons.Star, enabled = loaded) {
                        onAction { work { val saved = savedSong(); repository.setFavorite(saved, !saved.isFavorite) } }
                    }
                    CardDivider()
                    CardItem(when { track.videoId in downloads -> "Downloading…"; song?.isExplicitDownload == true -> "Downloaded"; else -> "Download" }, MenuIcons.Download,
                        enabled = loaded && song?.isExplicitDownload != true && track.videoId !in downloads) { onAction {
                        fun download() { app.downloadGate.run {
                            if (track.videoId !in downloads) {
                                downloads.add(track.videoId)
                                work {
                                    try {
                                        val id = withContext(Dispatchers.Default) { repository.queueIdsForStreams(listOf(track)).single() }
                                        val current = repository.getSongById(id) ?: error("Song unavailable")
                                        repository.downloadExplicitly(current)
                                        toast("Downloaded")
                                    } finally { downloads.remove(track.videoId) }
                                }
                            }
                        } }
                        if (request.download != null) request.download.invoke() else work {
                            val existing = repository.betterCopyInLibrary(track.videoId, track.title, track.artist, track.durationSeconds)
                            if (existing == null) download() else onConflict(DownloadConflict(track.title, existing.higherQuality) {
                                repository.keepBothCopies(track.videoId); download()
                            })
                        }
                    } }
                    CardDivider()
                    CardItem("Go to Artist", MenuIcons.Artist) { onAction {
                        request.beforeOpen()
                        onOpen(BrowseCollection(DiscoveryRepository.ARTIST_OF_PREFIX + track.videoId,
                            track.artist, track.artist, null, track.thumbnailUrl, BrowseKind.ARTIST))
                    } }
                    CardDivider()
                    CardItem("Share", MenuIcons.Share) { onAction { share("https://music.youtube.com/watch?v=${android.net.Uri.encode(track.videoId)}") } }
                    request.removeTrack?.let { remove ->
                        CardDivider()
                        CardItem("Remove from Playlist", MenuIcons.Trash, destructive = true) { onAction { remove(track) } }
                    }
                    OpinionItems(track.videoId, track.opinions, onAction)
                } else if (collection != null) {
                    CardItem("Open", MenuIcons.Open) { onAction(request.play) }
                    if (collection.kind == BrowseKind.ALBUM || collection.kind == BrowseKind.PLAYLIST) {
                        CardDivider()
                        CardItem("Play", MenuIcons.Play) { onAction { work {
                            val tracks = collectionTracks()
                            if (tracks.isEmpty()) toast("No songs available") else onPlay(tracks, 0, false)
                        } } }
                        CardDivider()
                        CardItem("Shuffle", MenuIcons.Shuffle) { onAction { work {
                            val tracks = collectionTracks()
                            if (tracks.isEmpty()) toast("No songs available") else onPlay(tracks, 0, true)
                        } } }
                        CardDivider()
                        CardItem("Play Next", MenuIcons.PlayNext) { onAction { work {
                            val tracks = collectionTracks()
                            val ids = withContext(Dispatchers.Default) { repository.queueIdsForStreams(tracks) }
                            if (ids.isNotEmpty()) onPlayNext(ids)
                            toast(if (ids.isEmpty()) "No songs available" else "Playing next")
                        } } }
                        CardDivider()
                        // An album is kept the way its page's Add to Library keeps it: in the Library's
                        // albums (and the account's), not as loose songs.
                        if (collection.kind == BrowseKind.ALBUM) {
                            val albumSaved = com.abn3li.telemusic.ui.library.AccountLibrary.albums(app).collectAsState().value
                                .any { it.browseId == collection.browseId || it.title.equals(title, true) } ||
                                com.abn3li.telemusic.ui.library.LibraryFollows.albums(app).collectAsState().value.any { it.title.equals(title, true) }
                            CardItem(if (albumSaved) "Remove from Library" else "Add to Library",
                                if (albumSaved) MenuIcons.Check else MenuIcons.AddToLibrary) { onAction {
                                val artist = collection.subtitle?.split(" • ")?.map { it.trim() }
                                    ?.firstOrNull { it.isNotBlank() && it !in setOf("Album", "Single", "EP") && !Regex("""\d{4}""").matches(it) }
                                com.abn3li.telemusic.ui.library.LibraryFollows.setSaved(app, title, !albumSaved,
                                    artist = artist, youtubeId = collection.browseId, coverUrl = collection.thumbnailUrl)
                                com.abn3li.telemusic.ui.library.AccountLibrary.sendAlbum(app, title, artist, collection.browseId, null, !albumSaved)
                                toast(if (albumSaved) "Removed from Library" else "Added to Library")
                            } }
                        } else CardItem(if (collection.browseId in imports) "Importing…" else "Import to Library", MenuIcons.AddToLibrary,
                            enabled = collection.browseId !in imports) { onAction {
                            if (collection.browseId !in imports) {
                                imports.add(collection.browseId)
                                work {
                                    try {
                                        val tracks = collectionTracks()
                                        if (tracks.isEmpty()) toast("No songs available") else {
                                            if (collection.kind == BrowseKind.ALBUM) {
                                                tracks.forEach { repository.importPlaylistTrackAsStreamable(it, title) }
                                            } else {
                                                val playlistId = repository.createPlaylist(title)
                                                // Library playlists sort newest first; preserve the collection's order.
                                                val startedAt = System.currentTimeMillis()
                                                tracks.forEachIndexed { index, item ->
                                                    val saved = repository.importPlaylistTrackAsStreamable(item)
                                                    repository.addSongToPlaylistAt(playlistId, saved.telegramMessageId, startedAt - index)
                                                }
                                            }
                                            repository.backfillThumbnails()
                                            repository.mergeCrossSourceDuplicates()
                                            toast("Added to Library")
                                        }
                                    } finally { imports.remove(collection.browseId) }
                                    }
                            }
                        } }
                    }
                    youtubeCollectionLink(collection)?.let { link ->
                        CardDivider()
                        CardItem("Share", MenuIcons.Share) { onAction { share(link) } }
                    }
                    OpinionItems(collection.browseId, collection.opinions, onAction)
                    request.remove?.let { remove ->
                        CardDivider()
                        CardItem("Remove from Discover", MenuIcons.Trash, destructive = true) { onAction(remove) }
                    }
                }
            }
        }
    }
}
