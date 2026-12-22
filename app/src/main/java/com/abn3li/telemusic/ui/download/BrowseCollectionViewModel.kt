package com.abn3li.telemusic.ui.download

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.abn3li.telemusic.data.browse.BrowseCollection
import com.abn3li.telemusic.data.browse.BrowseKind
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.data.browse.ArtistPage
import com.abn3li.telemusic.data.browse.CollectionHeader
import com.abn3li.telemusic.data.download.DownloadQuality
import com.abn3li.telemusic.data.download.YtDlpRepository
import com.abn3li.telemusic.data.download.ytDlpStableSongId
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.settings.AppSettingsStore
import com.abn3li.telemusic.repository.DiscoveryRepository
import com.abn3li.telemusic.repository.MusicRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.launch
import java.io.File

data class BrowseCollectionUiState(
    val title: String,
    val isLoading: Boolean = true,
    val tracks: List<BrowseTrack> = emptyList(),
    val collections: List<BrowseCollection> = emptyList(),
    // An album's or playlist's own title block, and an artist's whole page - see BrowseContent.
    val header: CollectionHeader? = null,
    val artist: ArtistPage? = null,
    // A playlist's place in the signed-in account (its own, or saved) - see PlaylistAccount.
    val account: com.abn3li.telemusic.data.browse.PlaylistAccount? = null,
    val albumPlaylistId: String? = null,
    // An album's: the artist's other albums and singles, from their page.
    val moreBy: List<BrowseCollection> = emptyList(),
    // How the songs are listed here; YouTube keeps its own order.
    val sort: PlaylistSort = PlaylistSort.PLAYLIST,
    val errorMessage: String? = null,
    val downloadingIds: Set<String> = emptySet(),
    val downloadedIds: Set<String> = emptySet(),
    // Songs here you already have (video id -> true when it's on the phone, false from Telegram):
    // marked, and played from your copy.
    val ownCopies: Map<String, Boolean> = emptyMap(),
    // Same folder-prompt flow YouTubeDownloadViewModel uses - kept here too since a user could
    // reach a downloadable track from Discovery without ever visiting the search screen first.
    // Non-null while "Import to Library" is running - (done, total) so the button can show real
    // progress instead of just a spinner, since downloading a whole playlist track-by-track can
    // take a while. Set back to null when it finishes (success or failure alike).
    val importProgress: Pair<Int, Int>? = null,
    // The real library playlist this collection became, once imported - lets the button switch
    // to "Open in Library" instead of staying an inert "Imported" label forever.
    val importedPlaylistId: Long? = null,
    // True once the page was saved as an album instead (Library > Albums, no playlist).
    val importedAsAlbum: Boolean = false,
    // A tapped download waiting for a yes: the song is already in the library in better quality.
    val downloadConflict: DownloadConflict? = null
)

/** How a YouTube playlist's songs are listed here. */
enum class PlaylistSort(val label: String) { PLAYLIST("Playlist order"), TITLE("Title"), ARTIST("Artist"), LENGTH("Length") }

/** Backs a single browse destination - a playlist's, chart's, or artist's own page reached by
 * tapping a Discovery card. Shares the exact same folder-prompt flow the search screen uses (see
 * YouTubeDownloadViewModel) rather than a separate copy - that's cheap, local-state-only UI, so
 * reusing it costs nothing extra over what a Browse download already does. */
class BrowseCollectionViewModel(
    private val context: Context,
    title: String,
    private val browseId: String,
    private val params: String?,
    private val discoveryRepository: DiscoveryRepository,
    private val ytDlpRepository: YtDlpRepository,
    private val musicRepository: MusicRepository,
    private val settingsStore: AppSettingsStore,
    // Downloads and Import to Library run here, not in viewModelScope: they must finish even
    // when the screen closes and this ViewModel is cleared - never a half-imported playlist.
    private val workScope: CoroutineScope
) : ViewModel() {
    // The last sort picked on any YouTube playlist, kept on the phone.
    private val sortPrefs = context.getSharedPreferences("library_sort", Context.MODE_PRIVATE)
    private val _uiState = MutableStateFlow(BrowseCollectionUiState(title = title,
        sort = runCatching { PlaylistSort.valueOf(sortPrefs.getString("youtube:playlist", null)!!) }.getOrDefault(PlaylistSort.PLAYLIST)))
    val uiState: StateFlow<BrowseCollectionUiState> = _uiState

    init {
        // A reset library has none of these any more.
        viewModelScope.launch {
            musicRepository.libraryResets.drop(1).collect {
                _uiState.update { it.copy(importedPlaylistId = null, importedAsAlbum = false) }
            }
        }
        viewModelScope.launch {
            val content = discoveryRepository.browse(browseId, params)
            _uiState.update {
                it.copy(
                    isLoading = false,
                    tracks = content.tracks,
                    collections = content.collections,
                    header = content.header,
                    artist = content.artist,
                    account = content.account,
                    albumPlaylistId = content.albumPlaylistId,
                    // Not "check your connection" - the request almost always succeeds fine
                    // (see DiscoveryRepository.browse's own diagnostic logging); an empty result
                    // here is far more often the page genuinely having nothing playable, or a
                    // page shape this app doesn't parse, than a network failure.
                    errorMessage = if (content.tracks.isEmpty() && content.collections.isEmpty() && content.artist == null) {
                        if (content.header != null && browseId.startsWith("VL")) "This playlist is empty"
                        else "This playlist couldn't be loaded - it may be unavailable"
                    } else null
                )
            }
            val copies = runCatching {
                musicRepository.findTelegramCopies((content.tracks + content.artist?.topSongs.orEmpty()).distinctBy { it.videoId })
            }.getOrDefault(emptyMap())
            if (copies.isNotEmpty()) _uiState.update { it.copy(ownCopies = it.ownCopies + copies.mapValues { (_, s) -> s.isLocalImport }) }
        }
    }

    private var moreByAsked = false

    /** An album's More by: the artist's albums and singles from their page, asked for once, when
     * the album's footer first comes on screen. */
    fun loadMoreBy() {
        if (moreByAsked || !browseId.startsWith("MPRE")) return
        val header = _uiState.value.header ?: return
        val artistId = header.artistBrowseId ?: return
        moreByAsked = true
        viewModelScope.launch {
            val more = runCatching { discoveryRepository.browse(artistId, null).artist?.shelves.orEmpty() }.getOrDefault(emptyList())
                .filter { shelf -> shelf.items.isNotEmpty() && shelf.items.all { it.kind == BrowseKind.ALBUM } }
                .flatMap { it.items }
                .filter { it.browseId != browseId && !it.title.equals(header.title, true) }
                .distinctBy { it.browseId }
                .take(12)
            if (more.isNotEmpty()) _uiState.update { it.copy(moreBy = more) }
        }
    }

    /** [songs] of this album or artist that you have (Telegram or phone), matched to its tracks by title. */
    fun markTelegramCopies(songs: List<com.abn3li.telemusic.data.local.SongEntity>) {
        val state = _uiState.value
        val tracks = (state.tracks + state.artist?.topSongs.orEmpty()).distinctBy { it.videoId }
        if (tracks.isEmpty() || songs.isEmpty()) return
        viewModelScope.launch {
            val found = musicRepository.telegramCopiesByTitle(tracks, songs)
            if (found.isNotEmpty()) _uiState.update { it.copy(ownCopies = it.ownCopies + found.mapValues { (_, s) -> s.isLocalImport }) }
        }
    }

    /** Entry point from a row's Download tap (after the app-wide download-location prompt, see
     * DownloadLocationGate) - always grabs the best real audio available (see DownloadQuality's
     * own doc). */
    fun onDownloadClick(track: BrowseTrack) {
        if (track.videoId in _uiState.value.downloadingIds || track.videoId in _uiState.value.downloadedIds) return
        viewModelScope.launch {
            val existing = musicRepository.betterCopyInLibrary(track.videoId, track.title, track.artist, track.durationSeconds)
            if (existing != null) {
                _uiState.update {
                    it.copy(downloadConflict = DownloadConflict(track.title, existing.higherQuality) {
                        musicRepository.keepBothCopies(track.videoId)
                        startDownload(track)
                    })
                }
            } else {
                startDownload(track)
            }
        }
    }

    /** Takes [track] out of this playlist on YouTube: gone from the page at once, back if it fails. */
    fun removeFromPlaylist(track: BrowseTrack, library: com.abn3li.telemusic.data.youtube.YouTubeLibrary) {
        val setVideoId = track.setVideoId ?: return
        val index = _uiState.value.tracks.indexOfFirst { it.setVideoId == setVideoId }
        if (index < 0) return
        _uiState.update { state -> state.copy(tracks = state.tracks.filterNot { it.setVideoId == setVideoId }) }
        workScope.launch {
            if (!library.remove(browseId, track.videoId, setVideoId)) _uiState.update { state ->
                state.copy(tracks = state.tracks.toMutableList().apply { add(index.coerceAtMost(size), track) })
            }
        }
    }

    fun setSort(sort: PlaylistSort) {
        _uiState.update { it.copy(sort = sort) }
        sortPrefs.edit().putString("youtube:playlist", sort.name).apply()
    }

    /** Someone else's playlist saved in the account's library, or taken out: shown at once, back if it fails. */
    fun setSaved(saved: Boolean, library: com.abn3li.telemusic.data.youtube.YouTubeLibrary) {
        val state = _uiState.value
        val account = state.account ?: return
        val playlist = BrowseCollection(browseId, params, state.header?.title ?: state.title, state.header?.subtitle,
            state.header?.thumbnailUrl ?: state.tracks.firstOrNull()?.thumbnailUrl, com.abn3li.telemusic.data.browse.BrowseKind.PLAYLIST)
        _uiState.update { it.copy(account = account.copy(saved = saved)) }
        workScope.launch {
            if (!library.setSaved(playlist, saved)) _uiState.update { it.copy(account = it.account?.copy(saved = !saved)) }
        }
    }

    fun rename(title: String, library: com.abn3li.telemusic.data.youtube.YouTubeLibrary) {
        val old = _uiState.value.header ?: return
        _uiState.update { it.copy(header = old.copy(title = title)) }
        workScope.launch {
            if (!library.rename(browseId, title)) _uiState.update { it.copy(header = it.header?.copy(title = old.title)) }
        }
    }

    fun setPrivacy(privacy: com.abn3li.telemusic.data.settings.PlaylistPrivacy, library: com.abn3li.telemusic.data.youtube.YouTubeLibrary) {
        val account = _uiState.value.account ?: return
        _uiState.update { it.copy(account = account.copy(privacy = privacy)) }
        workScope.launch {
            if (!library.setPrivacy(browseId, privacy)) _uiState.update { it.copy(account = it.account?.copy(privacy = account.privacy)) }
        }
    }

    /** Finishes even if the page is left meanwhile; [onDeleted] (on the main thread) only while
     * it's still open. */
    fun delete(library: com.abn3li.telemusic.data.youtube.YouTubeLibrary, onDeleted: () -> Unit) {
        val deleting = workScope.async { library.delete(browseId) }
        viewModelScope.launch { if (deleting.await()) onDeleted() }
    }

    fun dismissDownloadConflict() {
        _uiState.update { it.copy(downloadConflict = null) }
    }


    /** "Import to Library" - turns this whole browse collection into a real, permanent library
     * playlist: creates the playlist, then adds every track as a real, lightweight library row
     * (see MusicRepository.importPlaylistTrackAsStreamable's own doc) - NOT a forced download.
     * Each song plays by streaming on demand, exactly like the search screen's own Play button,
     * and can still be downloaded for real later, one at a time, via the ordinary Download
     * action - importing a whole playlist should be near-instant, not a bulk download the user
     * never asked for. Sequential, not parallel, purely to keep [BrowseCollectionUiState.importProgress]
     * a steadily-advancing count rather than a burst of out-of-order DB writes. Already-imported
     * tracks (re-importing the same playlist, or a track shared with another one) are added to
     * the new playlist as-is, untouched. */
    fun importToLibrary(asAlbum: Boolean = false) {
        val current = _uiState.value
        if (current.importProgress != null || current.importedPlaylistId != null || current.importedAsAlbum) return
        val tracks = current.tracks
        if (tracks.isEmpty()) return
        val name = current.header?.title ?: current.title
        _uiState.update { it.copy(importProgress = 0 to tracks.size, errorMessage = null) }
        workScope.launch {
            try {
                com.abn3li.telemusic.repository.LibraryWork.enter()
                if (asAlbum) {
                    // Each song gets this album's name, so they group under Library > Albums.
                    tracks.forEachIndexed { index, track ->
                        musicRepository.importPlaylistTrackAsStreamable(track, name)
                        _uiState.update { it.copy(importProgress = (index + 1) to tracks.size) }
                    }
                    musicRepository.backfillThumbnails()
                    musicRepository.mergeCrossSourceDuplicates()
                    _uiState.update { it.copy(importedAsAlbum = true) }
                    return@launch
                }
                val playlistId = unfinishedPlaylistId?.takeIf { musicRepository.playlistExists(it) }
                    ?: musicRepository.createPlaylist(name).also {
                        unfinishedPlaylistId = it
                        unfinishedPlaylistStartedAt = System.currentTimeMillis()
                    }
                tracks.forEachIndexed { index, track ->
                    val song = musicRepository.importPlaylistTrackAsStreamable(track)
                    musicRepository.addSongToPlaylistAt(playlistId, song.telegramMessageId, unfinishedPlaylistStartedAt - index)
                    _uiState.update { it.copy(importProgress = (index + 1) to tracks.size) }
                }
                musicRepository.backfillThumbnails()
                musicRepository.mergeCrossSourceDuplicates()
                _uiState.update { it.copy(importedPlaylistId = playlistId) }
                unfinishedPlaylistId = null
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Couldn't finish importing: ${e.message}") }
            } finally {
                _uiState.update { it.copy(importProgress = null) }
            }
        }
    }

    // Retry a partly imported playlist rather than creating another copy in the same screen.
    private var unfinishedPlaylistId: Long? = null
    private var unfinishedPlaylistStartedAt = 0L

    private fun startDownload(track: BrowseTrack) {
        workScope.launch {
            if (track.videoId in _uiState.value.downloadingIds || track.videoId in _uiState.value.downloadedIds) return@launch
            _uiState.update { it.copy(downloadingIds = it.downloadingIds + track.videoId) }
            try {
                com.abn3li.telemusic.repository.LibraryWork.enter()
                val destDir = File(context.filesDir, "youtube_downloads")
                val songId = ytDlpStableSongId(track.videoId)
                val downloaded = ytDlpRepository.download(track.videoId, destDir, songId.toString(), DownloadQuality.BEST.formatSelector).getOrThrow()
                musicRepository.importDownloadedSong(downloaded, songId, track.videoId, track)
                _uiState.update { it.copy(downloadedIds = it.downloadedIds + track.videoId) }
                musicRepository.backfillThumbnails()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                _uiState.update { it.copy(errorMessage = "Couldn't save \"${track.title}\": ${e.message}") }
            } finally {
                _uiState.update { it.copy(downloadingIds = it.downloadingIds - track.videoId) }
            }
        }
    }
}
