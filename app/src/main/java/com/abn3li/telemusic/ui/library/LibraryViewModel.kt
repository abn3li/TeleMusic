package com.abn3li.telemusic.ui.library

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abn3li.telemusic.data.local.AlbumSummary
import com.abn3li.telemusic.data.local.ArtistSummary
import com.abn3li.telemusic.data.local.PlaylistEntity
import com.abn3li.telemusic.data.local.PlaylistSummary
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.SmartPlaylistCounts
import com.abn3li.telemusic.repository.MusicRepository
import com.abn3li.telemusic.repository.SortField
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

// The three built-in playlists shown above the user's own ones on the Playlists (home) tab -
// each is just a different filter over the same songs table, not a real row in the playlists
// table, so opening one goes through Routes.SMART_PLAYLIST rather than Routes.PLAYLIST.
enum class SmartPlaylistKind(val label: String) {
    LIKED("Liked Songs"), TELEGRAM("Telegram Songs"), DOWNLOADED("Downloaded Songs")
}

// The Songs page's exclusion filter, gathered from every "Hide from tracks" toggle across the
// app (each real playlist's own, plus the three smart playlists' - see MusicRepository's own
// doc) into one bundle so the LazyColumn only recomputes once per actual change, not once per
// underlying flow.
private data class TrackVisibilityFilter(
    val hiddenPlaylistSongIds: Set<Long>,
    val hideLiked: Boolean,
    val hideTelegram: Boolean,
    val hideDownloaded: Boolean
)

/** Everything the Home tab shows from the library, worked out in one pass whenever the library
 * changes (see [LibraryViewModel.home]). */
data class HomeData(
    val recentlyPlayed: List<SongEntity> = emptyList(),
    val recentlyAdded: List<SongEntity> = emptyList(),
    val dailyMix: List<SongEntity> = emptyList(),
    val rediscover: List<SongEntity> = emptyList(),
    val allIds: List<Long> = emptyList(),
    // False only for the placeholder before the library's first read - an empty library is
    // loaded too. The loading screen waits for this (see TgMusicNavGraph).
    val loaded: Boolean = false
)

/** One tile in the Library page's Pinned shelf - a real playlist or a smart one. */
data class PinnedPlaylist(
    val key: String,
    val title: String,
    val covers: List<String>,
    val playlistId: Long?,
    val smartKind: SmartPlaylistKind?
)

fun playlistPinKey(id: Long) = "p:$id"

/** What the Library pins on top at first: Songs, Liked, Telegram, Downloads. */
private val DEFAULT_PINS = listOf("page:songs", "s:LIKED", "s:TELEGRAM", "s:DOWNLOADED")
fun smartPinKey(kind: SmartPlaylistKind) = "s:${kind.name}"

private const val DAY_MS = 24L * 60 * 60 * 1000

class LibraryViewModel(
    private val repository: MusicRepository,
    // Where the Songs page's sort is kept, so it's the same after the app restarts.
    private val sortPrefs: android.content.SharedPreferences? = null
) : ViewModel() {
    private val _sortField = MutableStateFlow(
        runCatching { SortField.valueOf(sortPrefs?.getString("songs:field", null)!!) }.getOrDefault(SortField.TITLE))
    val sortField: StateFlow<SortField> = _sortField
    private val _ascending = MutableStateFlow(sortPrefs?.getBoolean("songs:ascending", true) ?: true)
    val ascending: StateFlow<Boolean> = _ascending

    // Tracks which song IDs currently have an explicit download in progress, for the
    // download-button's own progress spinner.
    private val _downloadingIds = MutableStateFlow<Set<Long>>(emptySet())
    val downloadingIds: StateFlow<Set<Long>> = _downloadingIds

    private val sortParams = combine(_sortField, _ascending) { f, a -> f to a }

    private val visibilityFilter = combine(
        repository.observeHiddenPlaylistSongIds(),
        repository.observeHideLikedFromTracks(),
        repository.observeHideTelegramFromTracks(),
        repository.observeHideDownloadedFromTracks()
    ) { hiddenIds, hideLiked, hideTelegram, hideDownloaded ->
        TrackVisibilityFilter(hiddenIds.toSet(), hideLiked, hideTelegram, hideDownloaded)
    }

    val tracks: StateFlow<List<SongEntity>> = combine(sortParams, visibilityFilter) { params, filter -> params to filter }
        .flatMapLatest { (params, filter) ->
            val (f, a) = params
            repository.observeLibrary(f, a).map { songs ->
                songs.filterNot { song ->
                    song.telegramMessageId in filter.hiddenPlaylistSongIds ||
                        (filter.hideLiked && song.isFavorite) ||
                        (filter.hideTelegram && song.telegramFileId != 0) ||
                        (filter.hideDownloaded && song.isExplicitDownload)
                }
            }
        }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * The Home tab's library sections. Recomputed only when the library itself changes (a song
     * added, played, liked...), off the main thread; nothing polls. The two mixes are shuffled with
     * a per-day seed, so they stay the same all day and change the next.
     */
    val home: StateFlow<HomeData> = combine(repository.observeLibrary(SortField.TITLE, true), repository.observeRecentStreams()) { songs, streams -> songs to streams }
        .map { (songs, streams) ->
            val day = System.currentTimeMillis() / DAY_MS
            val played = songs.filter { it.lastPlayedAtMillis > 0 }.sortedByDescending { it.lastPlayedAtMillis }
            val monthAgo = System.currentTimeMillis() - 30 * DAY_MS
            val daily = (played.take(40) + songs.filter { it.isFavorite }).distinctBy { it.telegramMessageId }
                .shuffled(java.util.Random(day)).take(50)
            val rediscover = songs.filter { it.lastPlayedAtMillis in 1 until monthAgo || (it.lastPlayedAtMillis == 0L && it.isFavorite) }
                .shuffled(java.util.Random(day + 1)).take(50)
            HomeData(
                // YouTube songs played from search or an album page sit alongside library ones.
                recentlyPlayed = (played.take(15) + streams).sortedByDescending { it.lastPlayedAtMillis }
                    .distinctBy { it.telegramMessageId }.take(15),
                recentlyAdded = songs.sortedByDescending { it.addedAtMillis }.take(15),
                dailyMix = daily,
                rediscover = rediscover,
                allIds = songs.map { it.telegramMessageId },
                loaded = true
            )
        }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), HomeData())

    /** Every library song, with nothing hidden - what the search page looks through. */
    val allSongs: StateFlow<List<SongEntity>> = repository.observeLibrary(SortField.TITLE, true)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // These pages read only while open. Sorting and filtering happen on library changes,
    // off the UI thread, so scrolling and an idle page do no extra work.
    val recentlyAddedSongs: StateFlow<List<SongEntity>> = repository.observeLibrary(SortField.DATE_ADDED, false)
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val localSongs: StateFlow<List<SongEntity>> = repository.observeLibrary(SortField.TITLE, true)
        .map { songs -> songs.filter { it.isLocalImport && it.localFilePath != null } }
        .flowOn(kotlinx.coroutines.Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<AlbumSummary>> = repository.observeAlbums().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val artists: StateFlow<List<ArtistSummary>> = repository.observeArtists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playlists: StateFlow<List<PlaylistEntity>> = repository.observePlaylists().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val smartCounts: StateFlow<SmartPlaylistCounts> = repository.observeSmartPlaylistCounts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SmartPlaylistCounts())
    val telegramCovers: StateFlow<List<String>> = repository.observeTelegramCovers().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())
    val playlistSummaries: StateFlow<List<PlaylistSummary>> = repository.observePlaylistSummaries().stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _showAlphabetIndex = MutableStateFlow(repository.showSongIndex)
    val showAlphabetIndex: StateFlow<Boolean> = _showAlphabetIndex
    fun setShowAlphabetIndex(show: Boolean) {
        repository.showSongIndex = show
        _showAlphabetIndex.value = show
    }

    private val _songsFilter = MutableStateFlow(SongsFilter.entries.firstOrNull { it.name == repository.songsFilter } ?: SongsFilter.ALL)
    val songsFilter: StateFlow<SongsFilter> = _songsFilter
    fun setSongsFilter(filter: SongsFilter) {
        repository.songsFilter = filter.name
        _songsFilter.value = filter
    }

    private val _pinnedKeys = MutableStateFlow(repository.pinnedPlaylists.let { pins ->
        // Once: Songs, Liked, Telegram and Downloads start pinned on top (each can be unpinned).
        if (repository.defaultPinsAdded) pins
        else (DEFAULT_PINS + pins.filterNot { it in DEFAULT_PINS || it == "page:recent" }).also {
            repository.pinnedPlaylists = it
            repository.defaultPinsAdded = true
        }
    })
    val pinnedKeys: StateFlow<List<String>> = _pinnedKeys

    /** Pins resolved against the current playlists: pin order kept, pins of deleted playlists dropped. */
    val pinnedPlaylists: StateFlow<List<PinnedPlaylist>> = combine(_pinnedKeys, repository.observePlaylistSummaries()) { keys, summaries ->
        val byId = summaries.associateBy { it.id }
        keys.mapNotNull { key ->
            when {
                key.startsWith("p:") -> key.removePrefix("p:").toLongOrNull()?.let(byId::get)
                    ?.let { PinnedPlaylist(key, it.name, it.covers, it.id, null) }
                key.startsWith("s:") -> SmartPlaylistKind.entries.firstOrNull { it.name == key.removePrefix("s:") }
                    ?.let { PinnedPlaylist(key, it.label, emptyList(), null, it) }
                else -> null
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun togglePin(key: String) {
        val current = _pinnedKeys.value
        val updated = if (key in current) current - key else current + key
        repository.pinnedPlaylists = updated
        _pinnedKeys.value = updated
    }

    // A new field starts in its natural direction (A to Z, newest or most played first).
    fun selectSortField(f: SortField) {
        if (f != _sortField.value) _ascending.value = f.startsAscending
        _sortField.value = f
        saveSort()
    }
    fun setAscending(ascending: Boolean) { _ascending.value = ascending; saveSort() }
    private fun saveSort() {
        sortPrefs?.edit()?.putString("songs:field", _sortField.value.name)?.putBoolean("songs:ascending", _ascending.value)?.apply()
    }
    fun toggleFavorite(song: SongEntity) = viewModelScope.launch { repository.setFavorite(song, !song.isFavorite) }
    fun addSongToPlaylist(playlistId: Long, song: SongEntity) = viewModelScope.launch { repository.addSongToPlaylist(playlistId, song) }
    fun createPlaylistAndAddSong(name: String, song: SongEntity) = viewModelScope.launch {
        val id = repository.createPlaylist(name); repository.addSongToPlaylist(id, song)
    }
    fun createPlaylist(name: String) = viewModelScope.launch { repository.createPlaylist(name) }
    /** In the view model's scope, so leaving the playlist doesn't stop the save halfway. */
    fun setPlaylistCoverPhoto(playlistId: Long, photo: android.net.Uri, onFailed: () -> Unit) = viewModelScope.launch {
        if (!repository.setPlaylistCoverPhoto(playlistId, photo)) onFailed()
    }
    fun createPlaylistAndAddSongs(name: String, songs: List<SongEntity>) = viewModelScope.launch {
        val id = repository.createPlaylist(name)
        songs.forEach { repository.addSongToPlaylist(id, it) }
    }
    fun renamePlaylist(playlistId: Long, name: String) = viewModelScope.launch { repository.renamePlaylist(playlistId, name) }

    fun deletePlaylist(playlistId: Long, removeSongs: Boolean) = viewModelScope.launch {
        if (playlistPinKey(playlistId) in _pinnedKeys.value) togglePin(playlistPinKey(playlistId))
        repository.deletePlaylist(playlistId, removeSongs)
    }

    /** The real, explicit download button - only this sets isExplicitDownload = true. */
    fun downloadSong(song: SongEntity) = viewModelScope.launch {
        _downloadingIds.value = _downloadingIds.value + song.telegramMessageId
        runCatching { repository.downloadExplicitly(song) }
        _downloadingIds.value = _downloadingIds.value - song.telegramMessageId
    }

    fun downloadSongs(songs: List<SongEntity>) = viewModelScope.launch {
        val pending = songs.filter { !it.isExplicitDownload && !it.isLocalImport && it.telegramMessageId !in _downloadingIds.value }
        val ids = pending.map { it.telegramMessageId }.toSet()
        _downloadingIds.value = _downloadingIds.value + ids
        try {
            pending.forEach { song ->
                runCatching { repository.downloadExplicitly(song) }
                _downloadingIds.value = _downloadingIds.value - song.telegramMessageId
            }
        } finally {
            _downloadingIds.value = _downloadingIds.value - ids
        }
    }

    // "Download All" for a YouTube-imported playlist: playlistId -> (done, total), and the job
    // behind it so it can be stopped. Runs in this app-lifetime scope, so it keeps going when the
    // user leaves the playlist page.
    private val _playlistDownloads = MutableStateFlow<Map<Long, Pair<Int, Int>>>(emptyMap())
    val playlistDownloads: StateFlow<Map<Long, Pair<Int, Int>>> = _playlistDownloads
    private val playlistDownloadJobs = mutableMapOf<Long, Job>()

    /** Downloads every YouTube song in [songs] that isn't on the device yet, one at a time. */
    fun downloadAllInPlaylist(playlistId: Long, songs: List<SongEntity>) {
        if (playlistId in playlistDownloadJobs) return
        val pending = songs.filter { it.youtubeVideoId != null && it.localFilePath == null && !it.isExplicitDownload }
        if (pending.isEmpty()) return
        playlistDownloadJobs[playlistId] = viewModelScope.launch {
            try {
                pending.forEachIndexed { index, song ->
                    _playlistDownloads.update { it + (playlistId to (index to pending.size)) }
                    _downloadingIds.update { it + song.telegramMessageId }
                    try {
                        repository.downloadExplicitly(song)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // One failed song (unavailable video, network blip) doesn't stop the rest.
                    } finally {
                        _downloadingIds.update { it - song.telegramMessageId }
                    }
                }
            } finally {
                _playlistDownloads.update { it - playlistId }
                playlistDownloadJobs.remove(playlistId)
            }
        }
    }

    fun stopPlaylistDownload(playlistId: Long) {
        playlistDownloadJobs[playlistId]?.cancel()
    }

    /** The row menu's "Delete song" item - only ever shown for a song that's actually downloaded. */
    fun removeDownload(song: SongEntity) = viewModelScope.launch { repository.removeDownload(song) }

    fun deleteAlbum(album: String) = viewModelScope.launch { repository.deleteAlbum(album) }

    /** The row menu's "Clear song" item - removes the song from the library entirely. */
    fun clearSong(song: SongEntity) = viewModelScope.launch { repository.clearSong(song) }

    /** Find Artwork: the covers to choose from, then saving the one picked. Suspend, since the
     * dialog waits for both. */
    suspend fun artworkChoices(title: String, artist: String, album: String) = repository.artworkChoices(title, artist, album)

    suspend fun setSongArtwork(song: SongEntity, title: String, artist: String, choice: com.abn3li.telemusic.repository.ArtworkChoice, wholeAlbum: Boolean) =
        repository.setSongArtwork(song, title, artist, choice, wholeAlbum)

    suspend fun setSongArtworkPhoto(song: SongEntity, photo: android.net.Uri, wholeAlbum: Boolean) =
        repository.setSongArtworkPhoto(song, photo, wholeAlbum)

    fun hasOriginalArtwork(song: SongEntity) = repository.hasOriginalArtwork(song)

    suspend fun restoreOriginalArtwork(song: SongEntity, wholeAlbum: Boolean) = repository.restoreOriginalArtwork(song, wholeAlbum)

    suspend fun albumSongCount(song: SongEntity) = repository.albumSongs(song).size
}

/** Which songs the Songs page lists. */
enum class SongsFilter(val label: String) {
    ALL("All"),
    DOWNLOADED("Downloaded"),
    TELEGRAM("Telegram"),
    YOUTUBE("YouTube"),
    DEVICE("Device");

    fun matches(song: SongEntity): Boolean = when (this) {
        ALL -> true
        DOWNLOADED -> song.isExplicitDownload || song.isLocalImport
        TELEGRAM -> !song.isLocalImport && song.youtubeVideoId == null
        YOUTUBE -> song.youtubeVideoId != null
        DEVICE -> song.isLocalImport
    }
}
