package com.abn3li.telemusic.ui.library

import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.blur
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import androidx.compose.ui.platform.LocalContext
import com.abn3li.telemusic.TgMusicApp
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow
import com.abn3li.telemusic.ui.nowplaying.LocalMiniPlayerInset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.abn3li.telemusic.data.local.AlbumSummary
import com.abn3li.telemusic.data.local.ArtistSummary
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.repository.SortField
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import com.abn3li.telemusic.ui.theme.SmallIcons
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.theme.EmptyIcons
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import com.abn3li.telemusic.ui.theme.MenuIcons
import androidx.compose.foundation.layout.width

/** Builds the song-row actions every library page shares. */
@Composable
internal fun rememberLibrarySongActions(
    viewModel: LibraryViewModel,
    onPlayNext: (Long) -> Unit,
    onGoToArtist: (String) -> Unit,
    onGoToAlbum: (String) -> Unit
): LibrarySongActions {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val playlists by viewModel.playlists.collectAsState()
    val downloadingIds by viewModel.downloadingIds.collectAsState()
    return remember(playlists, downloadingIds, viewModel, onPlayNext, onGoToArtist, onGoToAlbum) {
        LibrarySongActions(
            playlists = playlists,
            downloadingIds = downloadingIds,
            onPlayNext = { onPlayNext(it.telegramMessageId) },
            onToggleFavorite = { viewModel.toggleFavorite(it) },
            onDownload = { song -> app.downloadGate.run { viewModel.downloadSong(song) } },
            onRemoveDownload = { viewModel.removeDownload(it) },
            onClearSong = { viewModel.clearSong(it) },
            onAddToPlaylist = { id, song -> viewModel.addSongToPlaylist(id, song) },
            onCreatePlaylistAndAdd = { name, song -> viewModel.createPlaylistAndAddSong(name, song) },
            onCreatePlaylistAndAddSongs = { name, songs -> viewModel.createPlaylistAndAddSongs(name, songs) },
            onFindArtwork = ArtworkFinder(
                // The stores' covers with YouTube Music's album covers among them (best for
                // Arabic and songs the stores don't have), each picture once.
                search = { title, artist, album ->
                    kotlinx.coroutines.coroutineScope {
                        val stores = async { viewModel.artworkChoices(title, artist, album) }
                        val youtube = async {
                            val query = listOf(album.ifBlank { title }, artist).filter { it.isNotBlank() }.joinToString(" ")
                            runCatching { app.discoveryRepository.searchCollections(query, com.abn3li.telemusic.data.browse.SearchFilter.ALBUMS) }
                                .getOrDefault(emptyList()).take(12).mapNotNull { c ->
                                    com.abn3li.telemusic.data.browse.googleArtworkAtSize(c.thumbnailUrl, 1200)?.let { url ->
                                        com.abn3li.telemusic.repository.ArtworkChoice(url, c.title,
                                            c.subtitle?.split("•")?.getOrNull(1)?.trim()?.ifBlank { null }, "YouTube")
                                    }
                                }
                        }
                        val a = stores.await(); val b = youtube.await()
                        // One cover per album: the same album from two places (or its deluxe
                        // edition) shows once, whichever came first.
                        val brackets = Regex("""\s*[(\[][^)\]]*[)\]]""")
                        val notWord = Regex("""[^\p{L}\p{N}]+""")
                        fun albumKey(c: com.abn3li.telemusic.repository.ArtworkChoice): String? {
                            val album = c.album?.lowercase()?.replace(brackets, "")?.replace(notWord, " ")?.trim()
                                ?.takeIf { it.isNotEmpty() } ?: return null
                            return album + "|" + (c.artist ?: artist).lowercase().replace(notWord, " ").trim()
                        }
                        val seen = HashSet<String>()
                        buildList {
                            for (i in 0 until maxOf(a.size, b.size)) {
                                listOfNotNull(a.getOrNull(i), b.getOrNull(i)).forEach { c ->
                                    val key = albumKey(c)
                                    if (seen.add(c.artworkUrl) && (key == null || seen.add(key))) add(c)
                                }
                            }
                        }
                    }
                },
                use = viewModel::setSongArtwork,
                usePhoto = viewModel::setSongArtworkPhoto,
                hasOriginal = viewModel::hasOriginalArtwork,
                restore = viewModel::restoreOriginalArtwork,
                albumSize = viewModel::albumSongCount,
                originalInfo = viewModel::originalInfo,
                originalArtwork = viewModel::originalArtwork,
                saveInfo = viewModel::editSongInfo
            ),
            onGoToArtist = onGoToArtist,
            onGoToAlbum = onGoToAlbum,
            onDownloadSongs = { songs -> app.downloadGate.run { viewModel.downloadSongs(songs) } }
        )
    }
}

/** Debounced search text, so filtering a large library doesn't run on every keystroke. */
@Composable
private fun debounced(text: String): String {
    val value by produceState(text, text) {
        if (text.isNotBlank()) delay(150)
        value = text
    }
    return value
}

/**
 * A plain song list page (all Songs, or an artist's full list): large title, sticky search,
 * Play/Shuffle, rows. [menu] fills the title bar's "⋯" menu when given.
 */
@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun SongListPage(
    title: String,
    songs: List<SongEntity>,
    actions: LibrarySongActions,
    onBack: () -> Unit,
    onPlay: (List<Long>, Int) -> Unit,
    onPlayCollection: (List<Long>, Boolean) -> Unit,
    menu: (@Composable (close: () -> Unit) -> Unit)? = null,
    // Set to show the A–Z strip: which text of a song it indexes (title/artist/album), and
    // whether the list runs Z→A.
    indexKey: ((SongEntity) -> String)? = null,
    indexDescending: Boolean = false,
    collectionKey: String = "list:$title",
    sortToken: String = "",
    customSortIncluded: Boolean = false,
    emptyText: String = "No songs yet",
    emptyIcon: ImageVector = EmptyIcons.Note,
    // Buttons under the title that narrow the list, and which one is on.
    filters: List<String> = emptyList(),
    filter: Int = 0,
    onFilter: (Int) -> Unit = {},
    // How the songs are sorted, over the list, and the menu that changes it.
    sortLabel: (@Composable () -> String)? = null,
    sortMenu: (@Composable (close: () -> Unit) -> Unit)? = null
) {
    val editing = rememberLibraryEditing(collectionKey, sortToken)
    val orderedSongs = remember(songs, editing.order, editing.isCustom, editing.draft, editing.reordering) { editing.ordered(songs) }
    val search = rememberTitleSearch()
    LaunchedEffect(editing.active) { if (editing.active) search.close() }
    val query = debounced(search.text)
    val shown = remember(orderedSongs, query) {
        if (query.isBlank()) orderedSongs
        else orderedSongs.filter {
            it.title.contains(query, true) || it.artist.contains(query, true) || it.album.orEmpty().contains(query, true)
        }
    }
    val shownIds = remember(shown) { shown.map { it.telegramMessageId } }
    var menuOpen by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val hasFilters = filters.isNotEmpty() && !editing.active
    val stickyPx = with(LocalDensity.current) { if (hasFilters) FilterStickyHeight.toPx() else 0f }

    // Letter -> position of the first song under it. One pass over the list, only redone when the
    // list or sort changes - never while scrolling.
    val indexActive = indexKey != null && query.isBlank() && shown.isNotEmpty() && !editing.active && !editing.isCustom
    val barLetters = remember(indexDescending) { if (indexDescending) IndexLetters.dropLast(1).reversed() + "#" else IndexLetters }
    val firstIndexOf = remember(shown, indexKey) {
        if (indexKey == null) emptyMap()
        else HashMap<String, Int>().apply {
            shown.forEachIndexed { i, song -> putIfAbsent(indexLetterOf(indexKey(song)), i) }
        }
    }
    // Latest song position the strip asked for. Collected through snapshotFlow, so a fast slide
    // that crosses several letters within one frame costs one jump (to the newest), not several.
    // A fresh JumpRequest per tap (compared by identity), so tapping the same letter again after
    // scrolling away still jumps - a plain Int state wouldn't change and snapshotFlow wouldn't emit.
    var jumpRequest by remember { mutableStateOf<JumpRequest?>(null) }
    LaunchedEffect(listState, hasFilters) {
        snapshotFlow { jumpRequest }.collect { request ->
            // Items before the songs: the title's place, the filters' and the sort line. The negative
            // offset leaves the song just below the filters in a single layout pass.
            if (request != null) listState.scrollToItem((if (hasFilters) 3 else 2) + request.index, -stickyPx.toInt())
        }
    }
    fun jumpTo(letter: String) {
        // A letter with no songs lands on the next one that has some (then the previous).
        val at = barLetters.indexOf(letter)
        val index = (barLetters.drop(at) + barLetters.take(at).reversed()).firstNotNullOfOrNull { firstIndexOf[it] } ?: return
        jumpRequest = JumpRequest(index)
    }

    CompositionLocalProvider(LocalLibraryEditing provides editing, LocalEditingListState provides listState, LocalEditingSongs provides songs) {
    Box(Modifier.fillMaxSize()) {
    LargeTitleList(
        title = title,
        onBack = { if (editing.active) editing.cancel() else if (search.open) search.close() else onBack() },
        listState = listState,
        titleInBar = true,
        barSearch = search.bar(title),
        overlay = if (!indexActive) null else {
            {
                AlphabetIndexBar(
                    letters = barLetters,
                    onLetter = ::jumpTo,
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(top = LibraryBarHeight + (if (hasFilters) FilterStickyHeight else 0.dp) + 8.dp, bottom = LocalMiniPlayerInset.current + 8.dp)
                )
            }
        },
        barActions = {
                TitleSearchButton(search, title)
                Spacer(Modifier.width(12.dp))
                Box {
                    LibraryHeaderButton(MenuIcons.More, "More") { menuOpen = true }
                    LibraryFloatingMenu(expanded = menuOpen, onDismiss = { menuOpen = false }) {
                        menu?.invoke { menuOpen = false }
                        if (!customSortIncluded) CustomSortMenuItem { menuOpen = false }
                        EditingMenuItem(editing, songs, first = menu == null && (customSortIncluded || editing.order.isEmpty())) { menuOpen = false }
                    }
                }
        },
        stickyHeight = FilterStickyHeight,
        stickyContent = if (!hasFilters) null else { {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                FilterRow {
                    items(filters.size, key = { filters[it] }) { i ->
                        // The Library's pills: the picked one tapped again shows everything.
                        FilterChip(filters[i], null, selected = i == filter) {
                            onFilter(if (i == filter) 0 else i)
                            scope.launch { listState.scrollToItem(0) }
                        }
                    }
                }
            }
        } }
    ) {
        item("sort_line") {
            if (!editing.active) SongsSortLine(shown.size, sortLabel, sortMenu,
                onPlay = { onPlayCollection(shownIds, false) },
                onShuffle = { onPlayCollection(shownIds, true) })
        }
        if (shown.isEmpty()) {
            item("empty") {
                if (query.isBlank()) EmptyMessage(emptyText, emptyIcon) else EmptyMessage("No results", EmptyIcons.Search)
            }
        }
        itemsIndexed(shown, key = { _, song -> song.telegramMessageId }, contentType = { _, _ -> "song" }) { index, song ->
            Box(librarySongPlacement(song.telegramMessageId)) {
                LibrarySongRow(song = song, actions = actions, onClick = { onPlay(shownIds, index) })
            }
        }
        if (editing.selecting) item("editing_space") { Spacer(Modifier.height(96.dp)) }
    }
    LibraryEditingBar(editing, shown, actions, onPlayCollection)
    }
    }
}

internal val FilterStickyHeight = 52.dp

/** Over the songs: how they're sorted (tap to change) and how many there are, with Shuffle and Play. */
@Composable
private fun SongsSortLine(count: Int, label: (@Composable () -> String)?, menu: (@Composable (close: () -> Unit) -> Unit)?,
    onPlay: () -> Unit, onShuffle: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 18.dp, end = 16.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (label != null && menu != null) {
            Box {
                Row(
                    Modifier.clip(RoundedCornerShape(8.dp)).clickable { open = true }.padding(vertical = 8.dp, horizontal = 2.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(SmallIcons.Reorder, null, tint = ink, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(label(), color = ink, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
                LibraryFloatingMenu(expanded = open, onDismiss = { open = false }, alignStart = true) { menu { open = false } }
            }
            Spacer(Modifier.width(10.dp))
        }
        Text(if (count > 0) songCount(count) else "", color = ink.copy(alpha = 0.5f), fontSize = 14.sp, lineHeight = 20.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(start = 2.dp))
        SongsRoundButton(MenuIcons.Shuffle, "Shuffle", count > 0, ink.copy(alpha = 0.09f), ink, onShuffle)
        Spacer(Modifier.width(11.dp))
        SongsRoundButton(MenuIcons.Play, "Play", count > 0, AppAccent, Color.White, onPlay)
    }
}

@Composable
private fun SongsRoundButton(icon: ImageVector, description: String, enabled: Boolean, fill: Color, tint: Color, onClick: () -> Unit) {
    val haptics = LocalHapticFeedback.current
    val press = remember { MutableInteractionSource() }
    Box(
        Modifier.pressIn(press, to = 0.92f).size(42.dp).alpha(if (enabled) 1f else 0.4f).clip(CircleShape).background(fill)
            .clickable(press, indication = null, enabled = enabled) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
        contentAlignment = Alignment.Center
    ) { Icon(icon, description, tint = tint, modifier = Modifier.size(21.dp)) }
}

@Composable
fun LibrarySongsScreen(
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onPlay: (List<Long>, Int) -> Unit,
    onPlayCollection: (List<Long>, Boolean) -> Unit,
    onPlayNext: (Long) -> Unit,
    onOpenArtist: (String) -> Unit,
    onOpenAlbum: (String) -> Unit
) {
    val allSongs by viewModel.tracks.collectAsState()
    val filter by viewModel.songsFilter.collectAsState()
    val songs = remember(allSongs, filter) { if (filter == SongsFilter.ALL) allSongs else allSongs.filter(filter::matches) }
    val sortField by viewModel.sortField.collectAsState()
    val ascending by viewModel.ascending.collectAsState()
    val showIndex by viewModel.showAlphabetIndex.collectAsState()
    val actions = rememberLibrarySongActions(viewModel, onPlayNext, onOpenArtist, onOpenAlbum)
    // The strip follows the current sort; "Recently Added" has no letters to index.
    val indexKey: ((SongEntity) -> String)? = if (!showIndex) null else when (sortField) {
        SortField.TITLE -> { song -> song.title }
        SortField.ARTIST -> { song -> song.artist }
        SortField.ALBUM -> { song -> song.album.orEmpty() }
        else -> null
    }

    SongListPage(
        title = "Songs",
        songs = songs,
        actions = actions,
        onBack = onBack,
        onPlay = onPlay,
        onPlayCollection = onPlayCollection,
        indexKey = indexKey,
        indexDescending = !ascending,
        sortToken = "$sortField:$ascending",
        customSortIncluded = true,
        emptyText = when (filter) {
            SongsFilter.ALL -> "No songs yet"
            SongsFilter.DOWNLOADED -> "No downloaded songs"
            SongsFilter.TELEGRAM -> "No Telegram songs"
            SongsFilter.YOUTUBE -> "No YouTube songs"
            SongsFilter.DEVICE -> "No songs from this device"
        },
        emptyIcon = when (filter) {
            SongsFilter.ALL -> EmptyIcons.Note
            SongsFilter.DOWNLOADED -> EmptyIcons.Download
            SongsFilter.TELEGRAM -> EmptyIcons.Telegram
            SongsFilter.YOUTUBE -> EmptyIcons.YouTube
            SongsFilter.DEVICE -> EmptyIcons.Phone
        },
        filters = SongsFilter.entries.map { it.label },
        filter = filter.ordinal,
        onFilter = { viewModel.setSongsFilter(SongsFilter.entries[it]) },
        sortLabel = { if (LocalLibraryEditing.current?.isCustom == true) "Custom" else sortField.label },
        sortMenu = { close ->
            val custom = LocalLibraryEditing.current?.isCustom == true
            LibraryMenuHeader("Sort by")
            SortMenuItem("Title", SmallIcons.Letters, sortField == SortField.TITLE) { viewModel.selectSortField(SortField.TITLE); close() }
            LibraryMenuDivider()
            SortMenuItem("Artist", SmallIcons.Person, sortField == SortField.ARTIST) { viewModel.selectSortField(SortField.ARTIST); close() }
            LibraryMenuDivider()
            SortMenuItem("Album", SmallIcons.Album, sortField == SortField.ALBUM) { viewModel.selectSortField(SortField.ALBUM); close() }
            LibraryMenuDivider()
            SortMenuItem("Recently Added", SmallIcons.Recent, sortField == SortField.DATE_ADDED) { viewModel.selectSortField(SortField.DATE_ADDED); close() }
            LibraryMenuDivider()
            SortMenuItem("Most Played", SmallIcons.MostPlayed, sortField == SortField.MOST_PLAYED) { viewModel.selectSortField(SortField.MOST_PLAYED); close() }
            LibraryMenuDivider()
            SortMenuItem("Recently Played", SmallIcons.History, sortField == SortField.RECENTLY_PLAYED) { viewModel.selectSortField(SortField.RECENTLY_PLAYED); close() }
            LibraryMenuDivider()
            SortMenuItem("Duration", SmallIcons.Duration, sortField == SortField.DURATION) { viewModel.selectSortField(SortField.DURATION); close() }
            CustomSortMenuItem(close)
            LibraryMenuGroupGap()
            SortMenuItem("Ascending", SmallIcons.Up, ascending) { viewModel.setAscending(true); close() }
            LibraryMenuDivider()
            SortMenuItem("Descending", SmallIcons.Down, !ascending) { viewModel.setAscending(false); close() }
            LibraryMenuGroupGap()
            AlphabetIndexMenuItem(showIndex, usable = sortField.byName && !custom, unusableText = "Name sorts only") {
                viewModel.setShowAlphabetIndex(!showIndex); close()
            }
        }
    )
}

@Composable
private fun SortMenuItem(label: String, icon: ImageVector, selected: Boolean, onClick: () -> Unit) {
    val editing = LocalLibraryEditing.current
    LibraryMenuItem(label = label, icon = icon, checked = selected && editing?.isCustom != true) { editing?.resetOrder(); onClick() }
}

@Composable
fun LibraryAlbumsScreen(viewModel: LibraryViewModel, onBack: () -> Unit, onOpenAlbum: (String) -> Unit) {
    val albums by viewModel.albums.collectAsState()
    val search = rememberTitleSearch()
    val query = debounced(search.text)
    val shown = remember(albums, query) {
        if (query.isBlank()) albums else albums.filter { it.album.contains(query, true) || it.artist.contains(query, true) }
    }
    LargeTitleGrid(
        title = "Albums",
        onBack = { if (search.open) search.close() else onBack() },
        barActions = { TitleSearchButton(search, "Albums") },
        barSearch = search.bar("Albums")
    ) {
        if (shown.isEmpty()) item("empty", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(2) }) {
            if (query.isBlank()) EmptyMessage("No albums yet", EmptyIcons.Album) else EmptyMessage("No results", EmptyIcons.Search)
        }
        items(shown, key = { it.album }) { album -> AlbumGridItem(album) { onOpenAlbum(album.album) } }
    }
}

@Composable
internal fun AlbumGridItem(album: AlbumSummary, onClick: () -> Unit) {
    val press = remember { MutableInteractionSource() }
    Column(
        Modifier
            .fillMaxWidth()
            .pressIn(press)
            .clickable(interactionSource = press, indication = null, onClick = onClick)
    ) {
        CoverTile(album.albumArtUrl, Modifier.fillMaxWidth().aspectRatio(1f), corner = 12)
        Spacer(Modifier.height(8.dp))
        Text(album.album, color = ink.copy(alpha = 0.9f), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        // The artist, as under every other cover (Home, Recently added).
        Text(
            album.artist,
            color = ink.copy(alpha = 0.55f),
            fontSize = 13.sp,
            lineHeight = 17.sp,
            maxLines = 1
        )
    }
}

/** Square artwork with a soft grey music-note placeholder behind it. */
@Composable
internal fun CoverTile(url: String?, modifier: Modifier, corner: Int, placeholder: ImageVector = TileIcons.Note) =
    CoverTile(listOfNotNull(url?.takeIf { it.isNotEmpty() }), modifier, corner, placeholder)

/** [CoverTile] for a playlist's [urls]: four make a 2x2 cover. */
@Composable
internal fun CoverTile(urls: List<String>, modifier: Modifier, corner: Int, placeholder: ImageVector = TileIcons.Note) {
    // While the picture loads, a shimmering tile in the page's own colour; the icon only when
    // there's no picture at all.
    var shown by remember(urls) { mutableStateOf(false) }
    var failed by remember(urls) { mutableStateOf(false) }
    Box(modifier.coverEdge(RoundedCornerShape(corner.dp)).clip(RoundedCornerShape(corner.dp)).background(LocalPalette.current.raised), contentAlignment = Alignment.Center) {
        if (urls.isEmpty() || failed) Icon(placeholder, null, tint = ink.copy(alpha = 0.25f), modifier = Modifier.fillMaxSize(0.42f))
        else if (!shown) SkeletonBlock(Modifier.fillMaxSize(), androidx.compose.ui.graphics.RectangleShape)
        CoverImages(urls, Modifier.fillMaxSize(), onShown = { shown = true }, onFailed = { failed = true })
    }
}

/** Four images as a 2x2 grid, otherwise the first one filling [modifier]'s space. */
@Composable
internal fun CoverImages(urls: List<String>, modifier: Modifier, onShown: () -> Unit = {}, onFailed: () -> Unit = {}, fade: Boolean = false) {
    if (fade && !LocalPictureReady.current) return
    if (urls.size >= 4) {
        Column(modifier) {
            for (row in 0..1) Row(Modifier.weight(1f).fillMaxWidth()) {
                for (column in 0..1) AsyncImage(
                    model = if (fade) fadingPicture(urls[row * 2 + column]) else urls[row * 2 + column], contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.weight(1f).fillMaxHeight(), onSuccess = { onShown() }
                )
            }
        }
    } else if (urls.isNotEmpty()) {
        AsyncImage(model = if (fade) fadingPicture(urls[0]) else urls[0], contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier,
            onSuccess = { onShown() }, onError = { onFailed() })
    }
}

/** A page's picture that fades in when it first arrives; one already in memory shows at once. */
@Composable
internal fun fadingPicture(url: Any, standIn: String? = null): coil.request.ImageRequest {
    val context = LocalContext.current
    return remember(url, standIn) {
        coil.request.ImageRequest.Builder(context).data(url).crossfade(320)
            // The tile it was opened from, already in memory: shown at once while the big one loads.
            // Only a smaller copy of this same picture: another one flashed, then faded into this.
            .apply { if (standIn != null && standIn != url && samePicture(standIn, url.toString())) placeholderMemoryCacheKey(standIn) }
            .build()
    }
}

/**
 * A page's big picture: while only the small tile picture stands in, it shows softly blurred,
 * and comes into focus as the big one arrives. One already in memory shows sharp at once.
 */
@Composable
internal fun BlurUpPicture(model: coil.request.ImageRequest, modifier: Modifier, onError: () -> Unit = {}) {
    var blurred by remember(model) { mutableStateOf(false) }
    val radius = androidx.compose.animation.core.animateDpAsState(if (blurred) 20.dp else 0.dp,
        androidx.compose.animation.core.tween(if (blurred) 0 else 500), label = "blurUp")
    AsyncImage(model = model, contentDescription = null, contentScale = ContentScale.Crop,
        // The radius is read while drawing, so the focus animation only redraws the picture.
        modifier = modifier.graphicsLayer {
            val r = radius.value.toPx()
            renderEffect = if (r > 0f) androidx.compose.ui.graphics.BlurEffect(r, r, androidx.compose.ui.graphics.TileMode.Clamp) else null
            clip = r > 0f
        },
        onState = { state ->
            when (state) {
                is coil.compose.AsyncImagePainter.State.Loading -> if (state.painter != null) blurred = true
                is coil.compose.AsyncImagePainter.State.Success -> blurred = false
                is coil.compose.AsyncImagePainter.State.Error -> { blurred = false; onError() }
                else -> {}
            }
        })
}

/** Whether two links are one picture at different sizes. */
private fun samePicture(a: String, b: String): Boolean = pictureId(a) == pictureId(b)

/** The automatic playlist cover from [songs], newest-added first: four different artworks make
 * the 2x2 grid, fewer show just the newest. The rule PlaylistSummary.covers follows for rows. */
internal fun autoPlaylistCovers(songs: List<SongEntity>): List<String> {
    val distinct = songs.asSequence().mapNotNull { it.displayArtwork }.distinct().take(4).toList()
    return if (distinct.size == 4) distinct else distinct.take(1)
}

@Composable
fun LibraryArtistsScreen(viewModel: LibraryViewModel, onBack: () -> Unit, onOpenArtist: (String) -> Unit) {
    val artists by viewModel.artists.collectAsState()
    val search = rememberTitleSearch()
    val query = debounced(search.text)
    val shown = remember(artists, query) {
        if (query.isBlank()) artists else artists.filter { it.artist.contains(query, true) }
    }
    LargeTitleList(
        title = "Artists",
        onBack = { if (search.open) search.close() else onBack() },
        titleInBar = true,
        barActions = { TitleSearchButton(search, "Artists") },
        barSearch = search.bar("Artists")
    ) {
        if (shown.isEmpty()) item("empty") {
            if (query.isBlank()) EmptyMessage("No artists yet", EmptyIcons.Artist) else EmptyMessage("No results", EmptyIcons.Search)
        }
        itemsIndexed(shown, key = { _, artist -> artist.artist }) { _, artist ->
            ArtistRow(artist) { onOpenArtist(artist.artist) }
        }
    }
}

@Composable
private fun ArtistRow(artist: ArtistSummary, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtistAvatar(artist.albumArtUrl, 56)
        RowLines(artist.artist, songCount(artist.songCount), Modifier.weight(1f))
    }
}

/** A row's name and the line under it, set as in the Library. */
@Composable
private fun RowLines(title: String, detail: String?, modifier: Modifier) {
    Column(modifier.padding(start = 12.dp)) {
        Text(title, color = ink, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (detail != null) {
            Spacer(Modifier.height(2.dp))
            Text(detail, color = ink.copy(alpha = 0.55f), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
internal fun ArtistAvatar(url: String?, sizeDp: Int, modifier: Modifier = Modifier) {
    Box(modifier.size(sizeDp.dp).coverEdge(CircleShape).clip(CircleShape).background(Color(0xFF8E8E93)), contentAlignment = Alignment.BottomCenter) {
        Icon(Icons.Rounded.Person, null, tint = Color(0xFFE5E5EA), modifier = Modifier.fillMaxSize(0.8f))
        if (!url.isNullOrEmpty()) {
            AsyncImage(model = url, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        }
    }
}

@Composable
fun LibraryPlaylistsScreen(
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onOpenPlaylist: (Long, String) -> Unit,
    onOpenSmartPlaylist: (SmartPlaylistKind) -> Unit,
    onOpenYouTubePlaylist: (String, String, String?) -> Unit
) {
    val playlists by viewModel.playlistSummaries.collectAsState()
    val app = LocalContext.current.applicationContext as TgMusicApp
    val account by app.youtubeAccount.state.collectAsState()
    val playlistsChanged by app.discoveryRepository.accountPlaylistsChanged.collectAsState()
    val sync by app.settingsStore.sync.collectAsState()
    val showYouTube = account.signedIn && sync.showPlaylists
    // Already read for Library's YouTube shelf, so this is answered from memory.
    val youtubePlaylists by produceState(if (showYouTube) app.discoveryRepository.accountPlaylistsIfLoaded().orEmpty() else emptyList(), account.sessionId, playlistsChanged, showYouTube) {
        if (!showYouTube) { value = emptyList(); return@produceState }
        val session = account.sessionId
        (app.discoveryRepository.accountPlaylistsIfLoaded() ?: app.discoveryRepository.savedAccountPlaylists(session))
            ?.let { value = it }
        app.discoveryRepository.accountPlaylists(session)?.let { value = it }
    }
    val search = rememberTitleSearch()
    val query = debounced(search.text)
    var showCreate by remember { mutableStateOf(false) }
    // Liked and Downloaded have their own buttons on the Library page.
    val telegram = SmartPlaylistKind.TELEGRAM
    val telegramCovers by viewModel.telegramCovers.collectAsState()
    val showTelegram = query.isBlank() || telegram.label.contains(query, true)
    val shown = remember(playlists, query) {
        if (query.isBlank()) playlists else playlists.filter { it.name.contains(query, true) }
    }

    val shownYouTube = remember(youtubePlaylists, query) {
        youtubePlaylists.filter { it.browseId != "VLLM" && (query.isBlank() || it.title.contains(query, true)) }
    }

    LargeTitleList(
        title = "Playlists",
        onBack = { if (search.open) search.close() else onBack() },
        titleInBar = true,
        barActions = {
            TitleSearchButton(search, "Playlists")
            Spacer(Modifier.width(12.dp))
            LibraryHeaderButton(MenuIcons.Add, "Create Playlist") { showCreate = true }
        },
        barSearch = search.bar("Playlists")
    ) {
        if (query.isNotBlank() && shown.isEmpty() && shownYouTube.isEmpty() && !showTelegram)
            item("empty") { EmptyMessage("No results", EmptyIcons.Search) }
        itemsIndexed(shownYouTube, key = { _, p -> p.browseId }) { _, playlist ->
            PlaylistRow(
                label = playlist.title,
                detail = "YouTube",
                tile = { CoverTile(playlist.thumbnailUrl, Modifier.size(56.dp), corner = 6, placeholder = TileIcons.Queue) }
            ) {
                ArtworkTints.hint(false, playlist.title, listOfNotNull(playlist.thumbnailUrl))
                onOpenYouTubePlaylist(playlist.browseId, playlist.title, playlist.params)
            }
        }
        if (showTelegram) item("telegram") {
            PlaylistRow(
                label = telegram.label,
                detail = if (showYouTube) "On this phone" else null,
                tile = {
                    if (telegramCovers.isEmpty()) IconTile(telegram.icon(), 56)
                    else CoverTile(telegramCovers, Modifier.size(56.dp), corner = 6, placeholder = telegram.icon())
                }
            ) { onOpenSmartPlaylist(telegram) }
        }
        itemsIndexed(shown, key = { _, p -> p.id }) { _, playlist ->
            PlaylistRow(
                label = playlist.name,
                detail = if (showYouTube) "On this phone" else null,
                tile = { CoverTile(playlist.covers, Modifier.size(56.dp), corner = 6, placeholder = TileIcons.Queue) }
            ) { onOpenPlaylist(playlist.id, playlist.name) }
        }
    }

    if (showCreate) {
        NewPlaylistDialog(
            onCreate = { name -> viewModel.createPlaylist(name); showCreate = false },
            onDismiss = { showCreate = false }
        )
    }
}

internal fun SmartPlaylistKind.icon(): ImageVector = when (this) {
    SmartPlaylistKind.LIKED -> TileIcons.StarFilled
    SmartPlaylistKind.DOWNLOADED -> TileIcons.Download
    SmartPlaylistKind.TELEGRAM -> TileIcons.Telegram
}

@Composable
private fun PlaylistRow(label: String, tile: @Composable () -> Unit, detail: String? = null, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        tile()
        RowLines(label, detail, Modifier.weight(1f))
    }
}

@Composable
internal fun IconTile(icon: ImageVector, sizeDp: Int = 60) {
    Box(
        Modifier.size(sizeDp.dp).clip(RoundedCornerShape(8.dp))
            .background(if (com.abn3li.telemusic.ui.theme.LocalPalette.current.isLight) LibraryTileColor else Color(0xFF1C1C1E)),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = AppAccent, modifier = Modifier.size((sizeDp * 0.5f).dp))
    }
}

@Composable
internal fun NewPlaylistDialog(onCreate: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf("") }
    val app = LocalContext.current.applicationContext as TgMusicApp
    val account by app.youtubeAccount.state.collectAsState()
    val sync by app.settingsStore.sync.collectAsState()
    val offerYouTube = account.signedIn && sync.playlistsEditable
    var chosenYouTube by remember { mutableStateOf(true) }
    val toYouTube = offerYouTube && sync.newPlaylists.youtube(chosenYouTube)
    AppAlert(
        title = "New Playlist",
        message = "Enter a name for this playlist.",
        onDismiss = onDismiss,
        actions = listOf(
            AlertAction("Cancel", onClick = onDismiss),
            AlertAction("Create", bold = true, enabled = name.isNotBlank()) {
                if (toYouTube) { app.youtubeLibrary.create(name.trim()); onDismiss() }
                else onCreate(name.trim())
            }
        )
    ) {
        AlertTextField(name, { name = it }, "Playlist name")
        if (offerYouTube) {
            if (sync.newPlaylists == com.abn3li.telemusic.data.settings.NewPlaylistPlace.ASK)
                PlaylistPlaceChoice(chosenYouTube, { chosenYouTube = it }, Modifier.padding(top = 12.dp))
            AlertNote(if (toYouTube) sync.privacy.note else "On this phone, for YouTube and Telegram songs")
        }
    }
}
