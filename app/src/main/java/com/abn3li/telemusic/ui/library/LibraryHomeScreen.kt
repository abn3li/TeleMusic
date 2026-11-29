package com.abn3li.telemusic.ui.library

import android.content.Context
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import com.abn3li.telemusic.TgMusicApp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.abn3li.telemusic.ui.theme.ink

/** What the Library's list holds: a playlist (the built-in ones too), an artist or an album. */
private enum class EntryKind { PLAYLIST, ARTIST, ALBUM, PAGE }

/** Where a playlist lives. */
private enum class EntrySource(val label: String) { PHONE("On this phone"), YOUTUBE("YouTube"), TELEGRAM("Telegram") }

/** One row (or tile) of the Library. [key] is also its pin key. */
private class LibraryEntry(
    val key: String,
    val title: String,
    val subtitle: String,
    val kind: EntryKind,
    val source: EntrySource?,
    val covers: List<String>,
    val icon: ImageVector?,
    val creator: String,
    val addedAtMillis: Long,
    val offline: Boolean,
    val onOpen: () -> Unit
)

private enum class LibraryFilter(val label: String) { PLAYLISTS("Playlists"), ARTISTS("Artists"), ALBUMS("Albums") }

private enum class LibrarySort(val label: String) { DEFAULT("Default"), RECENTLY_ADDED("Recently added"), ALPHABETICAL("Alphabetical"), CREATOR("Creator") }

/** The page's own choices, kept on the phone so the Library opens as it was left. */
private class LibraryViewPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("library_view", Context.MODE_PRIVATE)
    var filter: LibraryFilter? = LibraryFilter.entries.firstOrNull { it.name == prefs.getString("filter", null) }
        set(value) { field = value; prefs.edit { putString("filter", value?.name) } }
    var sort: LibrarySort = LibrarySort.entries.firstOrNull { it.name == prefs.getString("sort_order", null) } ?: LibrarySort.RECENTLY_ADDED
        set(value) { field = value; prefs.edit { putString("sort_order", value.name) } }
    var grid: Boolean = prefs.getBoolean("grid", false)
        set(value) { field = value; prefs.edit { putBoolean("grid", value) } }
    /** The one-time "new look" sheet has been answered (or wasn't needed). */
    var mergeDone: Boolean = prefs.getBoolean("merge_done_v2", false)
        set(value) { field = value; prefs.edit { putBoolean("merge_done_v2", value) } }
}

/**
 * The Library tab: one list of everything kept - playlists (the built-in ones too), artists and
 * albums - with filters along the top, a sort line, and a switch between a list and a grid.
 * Pinned items come first.
 */
@Composable
fun LibraryHomeScreen(
    viewModel: LibraryViewModel,
    callbacks: LibraryCallbacks,
    onOpenSearch: () -> Unit,
    onOpenSongs: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPlaylist: (Long, String) -> Unit,
    onOpenSmartPlaylist: (SmartPlaylistKind) -> Unit,
    onOpenDownloads: () -> Unit,
    onOpenLocalMusic: () -> Unit,
    onOpenRecentlyAdded: () -> Unit,
    onOpenYouTubePlaylist: (String, String, String?) -> Unit
) {
    val context = LocalContext.current
    val app = context.applicationContext as TgMusicApp
    val account by app.youtubeAccount.state.collectAsState()
    // What's already known shows at once - from memory, else saved on the phone - and the fresh
    // list from YouTube replaces it quietly (nothing redraws when it's the same).
    val showYouTube = account.signedIn && app.settingsStore.sync.collectAsState().value.showPlaylists
    var youtubePlaylists by remember(account.sessionId, showYouTube) {
        mutableStateOf(if (showYouTube) app.discoveryRepository.accountPlaylistsIfLoaded().orEmpty() else emptyList())
    }
    val playlistsChanged by app.discoveryRepository.accountPlaylistsChanged.collectAsState()
    LaunchedEffect(account.sessionId, showYouTube, playlistsChanged) {
        if (!showYouTube) { youtubePlaylists = emptyList(); return@LaunchedEffect }
        if (youtubePlaylists.isEmpty()) app.discoveryRepository.savedAccountPlaylists(account.sessionId)?.let { youtubePlaylists = it }
        app.discoveryRepository.accountPlaylists(account.sessionId)?.let { if (it != youtubePlaylists) youtubePlaylists = it }
    }
    val home by viewModel.home.collectAsState()
    val playlists by viewModel.playlistSummaries.collectAsState()
    val artists by viewModel.artists.collectAsState()
    val albums by viewModel.albums.collectAsState()
    val smartCounts by viewModel.smartCounts.collectAsState()
    val telegramCovers by viewModel.telegramCovers.collectAsState()
    val pinnedKeys by viewModel.pinnedKeys.collectAsState()
    // Only artists followed and albums saved show here; the Songs list reaches all the others.
    val followedArtists by LibraryFollows.artists(context).collectAsState()
    // The YouTube account's likes, saved on the phone: counted into Liked Songs, refreshed here.
    val youtubeLikes by YouTubeLikes.tracks(context).collectAsState()
    LaunchedEffect(account.signedIn) { if (account.signedIn) YouTubeLikes.refresh(app) }
    // Counted as Liked Songs shows them: a YouTube like the app already has (the same video, or a
    // Telegram song's YouTube copy) counts once.
    val likedTotal by produceState(smartCounts.liked, smartCounts.liked, youtubeLikes, account.signedIn) {
        if (!account.signedIn) { value = smartCounts.liked; return@produceState }
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            val favorites = app.musicRepository.observeFavorites(com.abn3li.telemusic.repository.SortField.TITLE, true).first()
            val inApp = favorites.mapNotNullTo(HashSet()) { it.youtubeVideoId ?: com.abn3li.telemusic.data.youtube.SongTwins.youtubeTwin(context, it) }
            favorites.size + youtubeLikes.count { it.videoId !in inApp }
        }
    }
    val savedAlbums by LibraryFollows.albums(context).collectAsState()
    // Albums saved and artists subscribed in the YouTube account, kept on the phone too.
    val accountAlbums by AccountLibrary.albums(context).collectAsState()
    val accountArtists by AccountLibrary.artists(context).collectAsState()
    LaunchedEffect(account.signedIn) { if (account.signedIn) AccountLibrary.refresh(app) }
    val songCountAll = home.allIds.size

    val prefs = remember { LibraryViewPrefs(context) }
    var filter by remember { mutableStateOf(prefs.filter) }
    var sort by remember { mutableStateOf(prefs.sort) }
    var grid by remember { mutableStateOf(prefs.grid) }
    var createPlaylist by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val entries = remember(songCountAll, likedTotal, playlists, artists, albums, smartCounts, telegramCovers, youtubePlaylists, showYouTube, followedArtists, savedAlbums, accountAlbums, accountArtists) {
        buildList {
            add(LibraryEntry("page:songs", "Songs", songCount(songCountAll), EntryKind.PLAYLIST, EntrySource.PHONE, emptyList(),
                Icons.Rounded.MusicNote, "You", Long.MAX_VALUE, false, onOpenSongs))
            add(LibraryEntry(smartPinKey(SmartPlaylistKind.LIKED), SmartPlaylistKind.LIKED.label, songCount(likedTotal),
                EntryKind.PLAYLIST, EntrySource.PHONE, emptyList(), SmartPlaylistKind.LIKED.icon(), "You", 0, false) { onOpenSmartPlaylist(SmartPlaylistKind.LIKED) })
            add(LibraryEntry(smartPinKey(SmartPlaylistKind.TELEGRAM), SmartPlaylistKind.TELEGRAM.label, songCount(smartCounts.telegram),
                EntryKind.PLAYLIST, EntrySource.TELEGRAM, telegramCovers, SmartPlaylistKind.TELEGRAM.icon(), "Telegram", 0, false) { onOpenSmartPlaylist(SmartPlaylistKind.TELEGRAM) })
            add(LibraryEntry(smartPinKey(SmartPlaylistKind.DOWNLOADED), "Downloads", songCount(smartCounts.downloaded),
                EntryKind.PLAYLIST, EntrySource.PHONE, emptyList(), Icons.Rounded.FileDownload, "You", 0, true, onOpenDownloads))
            if (smartCounts.local > 0) {
                add(LibraryEntry("page:local", "Local music", songCount(smartCounts.local), EntryKind.PLAYLIST, EntrySource.PHONE,
                    emptyList(), Icons.Outlined.Folder, "You", 0, true, onOpenLocalMusic))
            }
            playlists.sortedByDescending { it.createdAtMillis }.forEach { p ->
                add(LibraryEntry(playlistPinKey(p.id), p.name, if (showYouTube) "Playlist • On this phone" else "Playlist",
                    EntryKind.PLAYLIST, EntrySource.PHONE, p.covers, null, "You", p.createdAtMillis, false) { onOpenPlaylist(p.id, p.name) })
            }
            // YouTube's Liked Music is inside Liked Songs, not a second item.
            youtubePlaylists.filter { it.browseId != "VLLM" }.forEach { p ->
                add(LibraryEntry("y:${p.browseId}", p.title, "Playlist • YouTube", EntryKind.PLAYLIST, EntrySource.YOUTUBE,
                    listOfNotNull(p.thumbnailUrl), if (p.browseId == "VLLM") Icons.Rounded.Star else null, "YouTube", 0, false) {
                    onOpenYouTubePlaylist(p.browseId, p.title, p.params)
                })
            }
            // Saved albums and followed artists open their YouTube Music page (its In Your Library
            // part lists the songs kept here); one added from the Library's own page is looked up
            // the first time. Without internet, or with nothing found, the Library's page opens if
            // songs of it are kept, else a note says it needs internet.
            fun needsInternet() = android.widget.Toast.makeText(context, "Needs internet", android.widget.Toast.LENGTH_SHORT).show()
            val albumsByName = albums.associateBy { it.album.lowercase() }
            // The account's albums and artists join the ones added in the app, once each.
            val albumsInApp = savedAlbums.map { it.title.lowercase() }.toSet()
            val allAlbums = savedAlbums + accountAlbums.filter { it.title.lowercase() !in albumsInApp }.map {
                SavedAlbum(it.title, it.subtitle?.split("•")?.getOrNull(1)?.trim()?.ifBlank { null }, it.browseId, it.thumbnailUrl)
            }
            allAlbums.forEachIndexed { i, saved ->
                val local = albumsByName[saved.title.lowercase()]
                val artist = saved.artist ?: local?.artist
                val open: () -> Unit = {
                    val online = LibraryFollows.isOnline(context)
                    when {
                        !online && local != null -> callbacks.onOpenAlbum(local.album)
                        !online -> needsInternet()
                        saved.youtubeId != null -> onOpenYouTubePlaylist(saved.youtubeId, saved.title, null)
                        else -> scope.launch {
                            val found = app.discoveryRepository.searchCollections(listOfNotNull(saved.title, artist).joinToString(" "),
                                com.abn3li.telemusic.data.browse.SearchFilter.ALBUMS)
                                .firstOrNull { it.title.equals(saved.title, true) }
                            when {
                                found != null -> {
                                    LibraryFollows.setAlbumYouTubeId(context, saved.title, found.browseId, found.thumbnailUrl)
                                    onOpenYouTubePlaylist(found.browseId, saved.title, null)
                                }
                                local != null -> callbacks.onOpenAlbum(local.album)
                                else -> needsInternet()
                            }
                        }
                    }
                }
                add(LibraryEntry("al:${saved.title.lowercase()}", saved.title, listOfNotNull("Album", artist).joinToString(" • "),
                    EntryKind.ALBUM, null, listOfNotNull(saved.coverUrl ?: local?.albumArtUrl), null, artist ?: "", -i.toLong(), false, open))
            }
            val artistsByName = artists.associateBy { it.artist.lowercase() }
            val artistsInApp = followedArtists.map { it.name.lowercase() }.toSet()
            val allArtists = followedArtists + accountArtists.filter { it.title.lowercase() !in artistsInApp }.map {
                FollowedArtist(it.title, it.browseId, it.thumbnailUrl)
            }
            allArtists.forEachIndexed { i, f ->
                val kept = artistsByName[f.name.lowercase()]
                val open: () -> Unit = {
                    val online = LibraryFollows.isOnline(context)
                    when {
                        !online && kept != null -> callbacks.onOpenArtist(kept.artist)
                        !online -> needsInternet()
                        f.youtubeId != null -> onOpenYouTubePlaylist(f.youtubeId, f.name, null)
                        else -> scope.launch {
                            val found = app.discoveryRepository.searchCollections(f.name, com.abn3li.telemusic.data.browse.SearchFilter.ARTISTS)
                                .firstOrNull { it.title.equals(f.name, true) }
                            when {
                                found != null -> {
                                    LibraryFollows.setYouTubeId(context, f.name, found.browseId, found.thumbnailUrl)
                                    onOpenYouTubePlaylist(found.browseId, f.name, null)
                                }
                                kept != null -> callbacks.onOpenArtist(kept.artist)
                                else -> needsInternet()
                            }
                        }
                    }
                }
                add(LibraryEntry("ar:${f.name.lowercase()}", f.name, "Artist", EntryKind.ARTIST, null,
                    listOfNotNull(f.photoUrl ?: kept?.albumArtUrl), null, f.name, -i.toLong(), false, open))
            }
        }
    }
    val shown = remember(entries, filter, sort, pinnedKeys) {
        val picked = entries.filter { e ->
            when (filter) {
                null -> true
                LibraryFilter.PLAYLISTS -> e.kind == EntryKind.PLAYLIST
                LibraryFilter.ARTISTS -> e.kind == EntryKind.ARTIST
                LibraryFilter.ALBUMS -> e.kind == EntryKind.ALBUM
            }
        }
        val sorted = when (sort) {
            LibrarySort.DEFAULT -> picked
            LibrarySort.RECENTLY_ADDED -> picked.sortedByDescending { it.addedAtMillis }
            LibrarySort.ALPHABETICAL -> picked.sortedBy { it.title.lowercase() }
            LibrarySort.CREATOR -> picked.sortedWith(compareBy({ it.creator.lowercase() }, { it.title.lowercase() }))
        }
        val pinnedOrder = pinnedKeys.withIndex().associate { (i, k) -> k to i }
        sorted.filter { it.key in pinnedOrder }.sortedBy { pinnedOrder[it.key] } + sorted.filter { it.key !in pinnedOrder }
    }

    LargeTitleList(
        title = "Library",
        showTopBar = false,
        pinnedButton = { AccountBadge(account, null, PinnedAccountSize) },
        onPinnedClick = onOpenSettings,
        pinnedDescription = "Settings",
        titleTrailing = {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LibraryHeaderButton(Icons.Rounded.Search, "Search Library", onOpenSearch)
                LibraryHeaderButton(Icons.Rounded.Add, "Create Playlist") { createPlaylist = true }
            }
        },
        stickyHeight = 46.dp,
        stickyContent = {
            Column(Modifier.fillMaxSize().padding(top = 6.dp)) {
                // Every filter stays: tapping another switches to it, tapping the picked one again
                // shows everything.
                FilterRow {
                    items(LibraryFilter.entries, key = { it.name }) { f ->
                        FilterChip(f.label, null, selected = filter == f) {
                            val next = if (filter == f) null else f
                            filter = next; prefs.filter = next
                        }
                    }
                }
            }
        }
    ) {
        item("sort_line", contentType = "library_sort") {
            SortLine(sort, grid,
                onSort = { sort = it; prefs.sort = it },
                onToggleView = { grid = !grid; prefs.grid = grid })
        }
        if (shown.isEmpty()) {
            item("empty") {
                Text(when (filter) {
                    null -> "Songs and playlists you add appear here."
                    LibraryFilter.ARTISTS -> "Artists you follow appear here. Open an artist and tap ••• then Follow."
                    LibraryFilter.ALBUMS -> "Albums you add appear here. Open an album and tap ••• then Add to Library."
                    else -> "Nothing here yet."
                },
                    color = ink.copy(alpha = 0.55f), fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp))
            }
        }
        val canCreate = filter == null || filter == LibraryFilter.PLAYLISTS
        if (grid) {
            val rows = (shown.map<LibraryEntry, LibraryEntry?> { it } + if (canCreate) listOf(null) else emptyList()).chunked(3)
            items(rows.size, key = { "grid_${rows[it].firstOrNull()?.key ?: "create"}" }, contentType = { "library_grid_row" }) { i ->
                Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp).padding(bottom = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    for (column in 0 until 3) {
                        val entry = rows[i].getOrNull(column)
                        Box(Modifier.weight(1f)) {
                            when {
                                entry != null -> LibraryGridTile(entry, entry.key in pinnedKeys) { viewModel.togglePin(entry.key) }
                                column == rows[i].size - 1 && canCreate && i == rows.lastIndex -> CreateGridTile { createPlaylist = true }
                            }
                        }
                    }
                }
            }
        } else {
            items(shown, key = { it.key }, contentType = { "library_row" }) { entry ->
                LibraryEntryRow(entry, entry.key in pinnedKeys) { viewModel.togglePin(entry.key) }
            }
            if (canCreate) item("create", contentType = "library_row") {
                CreateRow { createPlaylist = true }
            }
        }
    }
    // Once, for someone who had songs before this Library: choose which albums and artists to
    // keep. An empty library on first open means a new install, which never needs it.
    var mergeOpen by remember { mutableStateOf(false) }
    LaunchedEffect(home.loaded) {
        if (!home.loaded || prefs.mergeDone) return@LaunchedEffect
        if (home.allIds.isEmpty()) prefs.mergeDone = true else mergeOpen = true
    }
    if (mergeOpen) LibraryMergeSheet(
        albums = albums.filter { a -> savedAlbums.none { it.title.equals(a.album, true) } },
        artists = artists.filter { a -> followedArtists.none { it.name.equals(a.artist, true) } },
        signedIn = account.signedIn,
        onAdd = { pickedAlbums, pickedArtists ->
            pickedAlbums.forEach { LibraryFollows.setSaved(context, it.album, true, artist = it.artist, coverUrl = it.albumArtUrl) }
            pickedArtists.forEach { LibraryFollows.setFollowed(context, it.artist, true, photoUrl = it.albumArtUrl) }
            AccountLibrary.sendMany(app, pickedArtists.map { it.artist to null }, pickedAlbums.map { it.album to it.artist })
            prefs.mergeDone = true; mergeOpen = false
        },
        onStartFresh = { prefs.mergeDone = true; mergeOpen = false }
    )
    if (createPlaylist) NewPlaylistDialog(
        onCreate = { name -> viewModel.createPlaylist(name); createPlaylist = false },
        onDismiss = { createPlaylist = false }
    )
}

private fun songCount(n: Int) = if (n == 1) "1 song" else "$n songs"

@Composable
internal fun LibraryHeaderButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    Box(
        Modifier.size(38.dp).clip(CircleShape).background(ink.copy(alpha = 0.09f))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = ink, modifier = Modifier.size(21.dp)) }
}

@Composable
private fun FilterRow(content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    LazyRow(Modifier.fillMaxWidth().height(36.dp), contentPadding = PaddingValues(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
internal fun FilterChip(label: String?, icon: ImageVector?, selected: Boolean, contentDescription: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.height(36.dp).clip(RoundedCornerShape(18.dp))
            .background(if (selected) AppAccent else ink.copy(alpha = 0.09f))
            .clickable(onClick = onClick)
            .then(if (label == null) Modifier.width(36.dp) else Modifier.padding(horizontal = 16.dp)),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) Icon(icon, contentDescription, tint = if (selected) Color.White else ink, modifier = Modifier.size(17.dp))
        if (label != null) Text(label, color = if (selected) Color.White else ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun SortLine(sort: LibrarySort, grid: Boolean, onSort: (LibrarySort) -> Unit, onToggleView: () -> Unit) {
    var menuOpen by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 10.dp, top = 0.dp, bottom = 0.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Row(
                Modifier.clip(RoundedCornerShape(8.dp)).clickable { menuOpen = true }.padding(vertical = 8.dp, horizontal = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.SwapVert, null, tint = ink, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(sort.label, color = ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            LibraryFloatingMenu(expanded = menuOpen, onDismiss = { menuOpen = false }, alignStart = true) {
                LibraryMenuHeader("Sort by")
                LibrarySort.entries.forEachIndexed { i, s ->
                    if (i > 0) LibraryMenuDivider()
                    LibraryMenuItem(s.label, null, checked = s == sort) { onSort(s); menuOpen = false }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Box(Modifier.size(40.dp).clip(CircleShape).clickable(onClick = onToggleView), contentAlignment = Alignment.Center) {
            Icon(if (grid) Icons.Rounded.ViewList else Icons.Rounded.GridView,
                if (grid) "Show as list" else "Show as grid", tint = ink, modifier = Modifier.size(21.dp))
        }
    }
}

/** Soft two-colour covers for the built-in items, so they read as covers rather than empty tiles. */
private val BuiltInTints = mapOf(
    "page:songs" to listOf(Color(0xFF6A5CFF), Color(0xFF2B1F8F)),
    smartPinKey(SmartPlaylistKind.LIKED) to listOf(Color(0xFFFF5F7E), Color(0xFF9C1F4A)),
    smartPinKey(SmartPlaylistKind.TELEGRAM) to listOf(Color(0xFF2AA3DF), Color(0xFF1C4F7A)),
    smartPinKey(SmartPlaylistKind.DOWNLOADED) to listOf(Color(0xFF2FB39A), Color(0xFF11604F)),
    "page:local" to listOf(Color(0xFF7D8597), Color(0xFF2E3440))
)

/** An entry's picture: its covers (a 2x2 grid of four, or one), a round photo for an artist, or
 * an icon on a tile for the built-in ones. */
@Composable
private fun EntryCover(entry: LibraryEntry, size: Dp?, modifier: Modifier = Modifier) {
    val sized = if (size != null) modifier.size(size) else modifier.fillMaxWidth().aspectRatio(1f)
    when {
        entry.kind == EntryKind.ARTIST -> Box(sized.clip(CircleShape).background(Color(0xFF8E8E93)), contentAlignment = Alignment.BottomCenter) {
            Icon(Icons.Rounded.Person, null, tint = Color(0xFFE5E5EA), modifier = Modifier.fillMaxSize(0.8f))
            CoverImages(entry.covers, Modifier.fillMaxSize())
        }
        entry.covers.isNotEmpty() -> CoverTile(entry.covers, sized, corner = if (size != null) 6 else 9,
            placeholder = entry.icon ?: Icons.AutoMirrored.Rounded.QueueMusic)
        else -> {
            val tint = BuiltInTints[entry.key]
            Box(
                sized.clip(RoundedCornerShape(if (size != null) 6.dp else 9.dp))
                    .then(if (tint != null) Modifier.background(Brush.linearGradient(tint)) else Modifier.background(ink.copy(alpha = 0.1f))),
                contentAlignment = Alignment.Center
            ) {
                Icon(entry.icon ?: Icons.AutoMirrored.Rounded.QueueMusic, null,
                    tint = if (tint != null) Color.White else AppAccent, modifier = Modifier.fillMaxSize(0.44f))
            }
        }
    }
}

@Composable
private fun EntrySubtitle(entry: LibraryEntry, pinned: Boolean, fontSize: Float) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (pinned) {
            Icon(Icons.Rounded.PushPin, "Pinned", tint = AppAccent, modifier = Modifier.size((fontSize + 1).dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(entry.subtitle, color = ink.copy(alpha = 0.55f), fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Long-press on an entry: pin it to the top or take it off. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PinnableEntry(entry: LibraryEntry, pinned: Boolean, onTogglePin: () -> Unit, modifier: Modifier,
    content: @Composable () -> Unit) {
    val haptics = LocalHapticFeedback.current
    var menuOpen by remember { mutableStateOf(false) }
    var heightPx by remember { mutableIntStateOf(0) }
    Box(modifier.onSizeChanged { heightPx = it.height }) {
        Box(Modifier.combinedClickable(onClick = entry.onOpen, onLongClick = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress); menuOpen = true
        })) { content() }
        LibraryFloatingMenu(expanded = menuOpen, onDismiss = { menuOpen = false }, alignStart = true, offsetYPx = heightPx) {
            LibraryMenuItem(if (pinned) "Unpin" else "Pin to Top", Icons.Rounded.PushPin) { menuOpen = false; onTogglePin() }
        }
    }
}

@Composable
private fun LibraryEntryRow(entry: LibraryEntry, pinned: Boolean, onTogglePin: () -> Unit) {
    PinnableEntry(entry, pinned, onTogglePin, Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            EntryCover(entry, 56.dp)
            Column(Modifier.weight(1f).padding(start = 13.dp)) {
                Text(entry.title, color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(3.dp))
                EntrySubtitle(entry, pinned, 13f)
            }
        }
    }
}

@Composable
private fun LibraryGridTile(entry: LibraryEntry, pinned: Boolean, onTogglePin: () -> Unit) {
    PinnableEntry(entry, pinned, onTogglePin, Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            EntryCover(entry, null)
            Spacer(Modifier.height(7.dp))
            Text(entry.title, color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(2.dp))
            EntrySubtitle(entry, pinned, 11.5f)
        }
    }
}

@Composable
private fun CreateRow(onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(56.dp).clip(RoundedCornerShape(6.dp)).background(ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, null, tint = ink, modifier = Modifier.size(26.dp))
        }
        Text("New Playlist", color = ink, fontSize = 16.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(start = 13.dp))
    }
}

@Composable
private fun CreateGridTile(onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(9.dp)).background(ink.copy(alpha = 0.08f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Add, null, tint = ink, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(7.dp))
        Text("New Playlist", color = ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/** Every playlist of the signed-in YouTube Music account, as a grid. */
@Composable
fun LibraryYouTubePlaylistsScreen(onBack: () -> Unit, onOpenYouTubePlaylist: (String, String, String?) -> Unit) {
    val app = LocalContext.current.applicationContext as TgMusicApp
    // The Library page loaded the same list, so this is answered from memory.
    val sessionId = app.youtubeAccount.state.collectAsState().value.sessionId
    val playlistsChanged by app.discoveryRepository.accountPlaylistsChanged.collectAsState()
    val playlists by produceState(app.discoveryRepository.accountPlaylistsIfLoaded().orEmpty(), sessionId, playlistsChanged) {
        if (value.isEmpty()) app.discoveryRepository.savedAccountPlaylists(sessionId)?.let { value = it }
        app.discoveryRepository.accountPlaylists(sessionId)?.let { if (it != value) value = it }
    }
    LargeTitleGrid(title = "YouTube Playlists", onBack = onBack) {
        items(playlists, key = { it.browseId }) { playlist ->
            Column(Modifier.fillMaxWidth().clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                onOpenYouTubePlaylist(playlist.browseId, playlist.title, playlist.params)
            }) {
                CoverTile(playlist.thumbnailUrl, Modifier.fillMaxWidth().aspectRatio(1f)
                    .feedArtworkBorder(RoundedCornerShape(12.dp)), corner = 12,
                    placeholder = if (playlist.browseId == "VLLM") Icons.Rounded.Star else Icons.AutoMirrored.Rounded.QueueMusic)
                Spacer(Modifier.height(7.dp))
                Text(playlist.title, color = ink, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text(playlist.subtitle ?: "YouTube Music", color = ink.copy(alpha = 0.5f),
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
