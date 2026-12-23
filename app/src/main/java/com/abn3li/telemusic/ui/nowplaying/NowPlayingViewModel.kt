package com.abn3li.telemusic.ui.nowplaying

import com.abn3li.telemusic.data.youtube.SongVersions
import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import com.abn3li.telemusic.data.download.DownloadQuality
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.data.download.YtDlpRepository
import com.abn3li.telemusic.data.download.ytDlpStableSongId
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.data.local.isTelegramSong
import com.abn3li.telemusic.playback.PlaybackController
import com.abn3li.telemusic.playback.PlaybackQueue
import com.abn3li.telemusic.playback.RepeatMode
import com.abn3li.telemusic.repository.LyricsProvider
import com.abn3li.telemusic.repository.LyricsResult
import com.abn3li.telemusic.repository.MusicRepository
import com.abn3li.telemusic.repository.PlaybackResolution
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import com.abn3li.telemusic.ui.message.AppMessages

/**
 * The fields the position ticker updates every tick. Split out of [NowPlayingUiState] into its
 * own flow (see [NowPlayingViewModel.playbackProgress]) so only the scrubber and the lyrics'
 * active line react that often, instead of the whole Now Playing screen.
 */
data class PlaybackProgress(
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    // When the position was read from the player (System.nanoTime), and a count that goes up
    // whenever the position jumps on purpose (a seek, a new song, a repeat).
    val sampledAtNanos: Long = 0L,
    val jumps: Int = 0
)

data class QueueUiState(
    val nextInQueue: List<SongEntity> = emptyList(),
    val upNext: List<SongEntity> = emptyList()
)

data class RelatedUiState(
    val videoId: String? = null,
    val tracks: List<BrowseTrack> = emptyList(),
    val loading: Boolean = false,
    val error: String? = null
)

data class NowPlayingUiState(
    val song: SongEntity? = null,
    val lyricLines: List<LyricLine> = emptyList(),
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val positionSampledAtNanos: Long = 0L,
    val positionJumps: Int = 0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    // The song ID currently being fetched/prepared, if any - distinct from `song` (which still
    // points at the PREVIOUS song until loading finishes), so UI can show buffering feedback
    // on the card the user actually swiped to, not the one they swiped away from.
    val loadingSongId: Long? = null,
    val isDownloading: Boolean = false,
    val isFetchingLyrics: Boolean = false,
    val hasNext: Boolean = false,
    val hasPrevious: Boolean = false,
    val isShuffleEnabled: Boolean = false,
    val repeatMode: RepeatMode = RepeatMode.OFF,
    val errorMessage: String? = null
)

/** The lyrics' translation: [lines] maps each lyric line to its translation while [on]. */
data class LyricsTranslationState(
    val on: Boolean = false,
    val lines: Map<String, String> = emptyMap(),
    val loading: Boolean = false,
    val failed: Boolean = false
)

/** The Lyrics source picker: where the lyrics on screen came from, which source is being asked
 * right now, and the outcome of the last ask. */
data class LyricsSourceState(
    val current: LyricsProvider? = null,
    val loading: LyricsProvider? = null,
    val message: String? = null
)

// How long buffering must last before the player shows its spinner (see onPlaybackStateChanged).
private const val BUFFERING_SHOWN_AFTER_MS = 400L
private const val MAX_OFFLINE_SKIPS = 5

class NowPlayingViewModel(
    private val repository: MusicRepository,
    private val playbackController: PlaybackController,
    private val queue: PlaybackQueue,
    private val ytDlpRepository: YtDlpRepository,
    private val context: Context
) : ViewModel() {

    private val _uiState = MutableStateFlow(NowPlayingUiState())
    val uiState: StateFlow<NowPlayingUiState> = _uiState
    private var tickerJob: Job? = null
    private var bufferingJob: Job? = null
    private var latestPlaybackState = Player.STATE_IDLE
    private var loadJob: Job? = null
    private var prefetchJob: Job? = null
    private var lyricsJob: Job? = null
    private var lyricsSourceJob: Job? = null

    private val _relatedState = MutableStateFlow(RelatedUiState())
    val relatedState: StateFlow<RelatedUiState> = _relatedState
    private var relatedJob: Job? = null

    fun fetchRelated(force: Boolean = false) {
        val id = _uiState.value.song?.youtubeVideoId?.takeIf { it.isNotBlank() } ?: return
        if (!force && _relatedState.value.videoId == id && relatedJob?.isActive == true) return
        relatedJob?.cancel()
        _relatedState.value = RelatedUiState(videoId = id, loading = true)
        relatedJob = viewModelScope.launch {
            try {
                val tracks = (context.applicationContext as com.abn3li.telemusic.TgMusicApp)
                    .discoveryRepository.relatedSongs(id, force)
                if (_uiState.value.song?.youtubeVideoId == id) {
                    _relatedState.value = RelatedUiState(videoId = id, tracks = tracks)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (_uiState.value.song?.youtubeVideoId == id) {
                    _relatedState.value = RelatedUiState(videoId = id, error = "Couldn't load recommendations. Check your connection and try again.")
                }
            }
        }
    }

    fun closeRelated() {
        relatedJob?.cancel()
        _relatedState.value = RelatedUiState()
    }

    fun playRelated(tracks: List<BrowseTrack>, index: Int) {
        viewModelScope.launch {
            val ids = withContext(Dispatchers.Default) { repository.queueIdsForStreams(tracks) }
            playFromQueue(ids, index)
        }
    }

    fun queueRelated(track: BrowseTrack) {
        viewModelScope.launch {
            val id = withContext(Dispatchers.Default) { repository.queueIdsForStreams(listOf(track)).first() }
            playNext(id)
        }
    }

    fun downloadRelated(track: BrowseTrack) {
        if (!relatedDownloads.add(track.videoId)) return
        AppMessages.show(context, "Downloading ${track.title}")
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val id = repository.queueIdsForStreams(listOf(track)).first()
                    val song = repository.getSongById(id) ?: error("Song not found")
                    if (!song.isExplicitDownload) repository.downloadExplicitly(song)
                }
                AppMessages.show(context, "Downloaded ${track.title}")
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                AppMessages.show(context, "Couldn't download this song")
            } finally {
                relatedDownloads.remove(track.videoId)
            }
        }
    }

    private val relatedDownloads = mutableSetOf<String>()

    // The Queue page's two sections. Kept out of NowPlayingUiState so the queue list only
    // recomposes on a real queue change, never on the 300ms position tick.
    private val _queueState = MutableStateFlow(QueueUiState())
    val queueState: StateFlow<QueueUiState> = _queueState

    // Declared above init{}: init can already reach it (a song still playing when this is
    // created runs resyncToExternallyChangedSong -> cancelLyricsFetch), and properties below
    // init aren't set yet at that point - it crashed reopening the app while music played.
    private val _lyricsSource = MutableStateFlow(LyricsSourceState())
    val lyricsSource: StateFlow<LyricsSourceState> = _lyricsSource

    // The list the queue was started from (see PlaybackQueue.sourceIds): a playlist or album
    // page lights up its Shuffle and Play buttons only when it's the one playing.
    private val _playingFrom = MutableStateFlow<List<Long>>(emptyList())
    val playingFrom: StateFlow<List<Long>> = _playingFrom
    private var queueRefreshJob: Job? = null

    private fun refreshQueue() {
        // The large widget lists the next songs and shows shuffle (a no-op with no widget).
        com.abn3li.telemusic.widget.MusicWidgets.refresh(context)
        val nextIds = queue.nextInQueueIds()
        val upNextIds = queue.upNextIds()
        _playingFrom.value = queue.sourceIds
        _uiState.value = _uiState.value.copy(hasNext = queue.hasNext(), hasPrevious = queue.hasPrevious())
        queueRefreshJob?.cancel()
        queueRefreshJob = viewModelScope.launch {
            val known = allSongsMap.value
            val resolve: suspend (List<Long>) -> List<SongEntity> = { ids ->
                withContext(Dispatchers.IO) { ids.mapNotNull { known[it] ?: repository.getSongById(it) } }
            }
            _queueState.value = QueueUiState(nextInQueue = resolve(nextIds), upNext = resolve(upNextIds))
        }
    }

    fun playNext(songId: Long) {
        playNext(listOf(songId))
    }

    fun playNext(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        if (queue.playNext(songIds)) {
            loadCurrentQueuePosition(songIdOverride = songIds.first())
        }
        // Album/playlist menus should refresh the widget and resolve the queue only once.
        refreshQueue()
    }

    fun jumpToNextInQueue(offset: Int) {
        val id = queue.jumpToNextInQueue(offset) ?: return
        loadCurrentQueuePosition(songIdOverride = id)
        refreshQueue()
    }

    fun jumpToUpNext(offset: Int) {
        val id = queue.jumpToUpNext(offset) ?: return
        loadCurrentQueuePosition(songIdOverride = id)
        refreshQueue()
    }

    fun clearNextInQueue() {
        queue.clearNextInQueue()
        refreshQueue()
    }

    fun removeNextInQueue(offset: Int) {
        queue.removeNextInQueue(offset)
        refreshQueue()
    }

    fun removeUpNext(offset: Int) {
        queue.removeUpNext(offset)
        refreshQueue()
    }

    fun moveNextInQueue(fromOffset: Int, toOffset: Int) {
        queue.moveNextInQueue(fromOffset, toOffset)
        refreshQueue()
    }

    fun moveUpNext(fromOffset: Int, toOffset: Int) {
        queue.moveUpNext(fromOffset, toOffset)
        refreshQueue()
    }

    fun moveUpNextToNextInQueue(offset: Int): Boolean {
        val moved = queue.moveUpNextToNextInQueue(offset)
        refreshQueue()
        return moved
    }

    /**
     * The fast-ticking slice of [uiState], for the two composables that actually need to
     * redraw every 300ms (the seekbar, the lyrics view's active-line highlight) to collect
     * on their own - see [PlaybackProgress].
     */
    val playbackProgress: StateFlow<PlaybackProgress> = uiState
        .map { PlaybackProgress(it.currentPositionMs, it.durationMs, it.positionSampledAtNanos, it.positionJumps) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlaybackProgress())

    /**
     * [uiState] with the position ticker's own churn filtered out, for everything in the Now
     * Playing screen that does NOT need to redraw every 300ms - which, before this existed, was
     * the entire screen: the mesh backdrop, every button, the artwork card, all of it recomposed
     * in lockstep with the ticker because they all read the one `uiState` object the ticker's
     * own `.copy()` touches every tick. Compares only the fields that describe something other
     * than "how far into the track we are right now" - those three live in [playbackProgress]
     * instead - so this only re-emits on a change something on screen actually needs to react to
     * (a song swap, play/pause, a button toggling), not on every tick of a song that's already
     * playing.
     */
    val stableUiState: StateFlow<NowPlayingUiState> = uiState
        .distinctUntilChanged { old, new ->
            old.song == new.song &&
                old.lyricLines == new.lyricLines &&
                old.isPlaying == new.isPlaying &&
                old.isBuffering == new.isBuffering &&
                old.loadingSongId == new.loadingSongId &&
                old.isDownloading == new.isDownloading &&
                old.isFetchingLyrics == new.isFetchingLyrics &&
                old.hasNext == new.hasNext &&
                old.hasPrevious == new.hasPrevious &&
                old.isShuffleEnabled == new.isShuffleEnabled &&
                old.repeatMode == new.repeatMode &&
                old.errorMessage == new.errorMessage
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), NowPlayingUiState())

    // In-memory index of the library by id, so a song change and every queue refresh resolve
    // songs without a database query each. Eagerly, not WhileSubscribed: nothing collects this
    // flow (callers only read .value), so WhileSubscribed never started it and it stayed empty -
    // every lookup silently fell through to one getSongById() per song.
    val allSongsMap: StateFlow<Map<Long, SongEntity>> = repository.observeLibraryIndex()
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyMap())

    // A property (not an anonymous object in init) so onCleared() can unregister it:
    // PlaybackController outlives this ViewModel, and a leftover listener from a cleared instance
    // still reacted to a song ending - advancing the shared queue and stopping playback from a
    // scope that could no longer start the next song.
    private val playerListener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = startPositionTicker()

            override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
                _uiState.value = _uiState.value.copy(positionJumps = _uiState.value.positionJumps + 1)
                startPositionTicker()
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                // The player has nothing left (the song playing was removed): the mini player goes.
                if (mediaItem == null) {
                    if (_uiState.value.song != null) {
                        _uiState.value = _uiState.value.copy(song = null, isPlaying = false)
                        refreshQueue()
                    }
                    return
                }
                val songId = mediaItem.mediaId.toLongOrNull() ?: return
                // Already showing this song - either nothing changed, or this transition is the
                // one loadCurrentQueuePosition() itself just caused (that function sets `song`
                // in state BEFORE calling startPlayback(), so by the time the real transition
                // callback fires here the state already matches and there's nothing to redo).
                if (songId == _uiState.value.song?.telegramMessageId) return
                resyncToExternallyChangedSong(songId)
            }

            // isBuffering existed in NowPlayingUiState and the screen already had a spinner
            // wired to it (over the artwork, and swapped in for the play/pause icon) - nothing
            // ever actually set it, so streaming stalls (TDlibDataSource waiting on more bytes
            // from Telegram) played dead silence with no way to tell that apart from the app
            // being broken. Player.STATE_BUFFERING is exactly ExoPlayer's own signal for this.
            // A song ending moves the queue on in MusicService (so it works with the app closed);
            // this screen follows the new song through onMediaItemTransition above.
            override fun onPlaybackStateChanged(playbackState: Int) {
                latestPlaybackState = playbackState
                bufferingJob?.cancel()
                if (playbackState != Player.STATE_BUFFERING) {
                    if (_uiState.value.isBuffering) _uiState.value = _uiState.value.copy(isBuffering = false)
                    return
                }
                // Shown only once buffering lasts: a quality upgrade's switch to FLAC (and any
                // short stall) buffers for a moment, and swapping the play button for a spinner
                // and back mid-scroll redrew the dock and hitched the page behind it.
                bufferingJob = viewModelScope.launch {
                    delay(BUFFERING_SHOWN_AFTER_MS)
                    if (latestPlaybackState == Player.STATE_BUFFERING) {
                        _uiState.value = _uiState.value.copy(isBuffering = true)
                    }
                }
            }
    }

    private val app = context.applicationContext as com.abn3li.telemusic.TgMusicApp

    // Translation is fetched only while the lyrics page is on screen: songs passing by in the
    // background cost no requests.
    private val lyricsVisible = MutableStateFlow(false)
    private val _translation = MutableStateFlow(LyricsTranslationState())
    val translation: StateFlow<LyricsTranslationState> = _translation

    /** Lyrics translation switched on in Settings: without it there's no Translate button. */
    val translationEnabled: StateFlow<Boolean> = app.settingsStore.lyricsTranslationEnabled

    fun setLyricsVisible(visible: Boolean) { lyricsVisible.value = visible }

    // The song the Translate button was pressed on: only that one is translated - the next song
    // starts untranslated.
    private val translatedSong = MutableStateFlow<Long?>(null)

    fun toggleTranslation() {
        val current = _uiState.value.song?.telegramMessageId ?: return
        translatedSong.value = if (translatedSong.value == current) null else current
    }

    /** The lines to translate for what's on screen: the song and its lyrics, synced or plain. */
    private fun lyricsToTranslate(state: NowPlayingUiState): Pair<Long, List<String>>? {
        val song = state.song ?: return null
        val lines = state.lyricLines.map { it.text }.ifEmpty { song.lyricsPlain?.lines().orEmpty() }
        return if (lines.any { it.isNotBlank() }) song.telegramMessageId to lines else null
    }

    /** Follows Settings, the Translate button, the language, and - only while a song is being
     * translated with its lyrics on screen - the lyrics shown. Off or out of sight, nothing here
     * runs as songs play. */
    private fun followLyricsTranslation() {
        viewModelScope.launch {
            combine(
                app.settingsStore.lyricsTranslationEnabled,
                translatedSong,
                app.settingsStore.lyricsTranslationLanguage,
                lyricsVisible
            ) { enabled, song, language, visible -> Triple(song.takeIf { enabled }, language, visible) }
                .collectLatest { (song, language, visible) ->
                    if (song == null) {
                        _translation.value = LyricsTranslationState()
                        return@collectLatest
                    }
                    // Out of sight: keep what's shown, fetch nothing.
                    if (!visible) return@collectLatest
                    _uiState
                        // The position ticks several times a second; only new lyrics matter.
                        .distinctUntilChanged { old, new ->
                            old.song?.telegramMessageId == new.song?.telegramMessageId &&
                                old.lyricLines === new.lyricLines && old.song?.lyricsPlain == new.song?.lyricsPlain
                        }
                        .map(::lyricsToTranslate)
                        .distinctUntilChanged()
                        .collectLatest { lyrics ->
                            when {
                                lyrics == null -> Unit
                                lyrics.first != song -> _translation.value = LyricsTranslationState()
                                else -> translate(lyrics.first, lyrics.second, language)
                            }
                        }
                }
        }
    }

    private suspend fun translate(songId: Long, lines: List<String>, language: String) {
        _translation.value = LyricsTranslationState(on = true, loading = true)
        _translation.value = try {
            LyricsTranslationState(on = true, lines = app.lyricsTranslator.translate(songId.toString(), lines, language))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.w("NowPlayingVM", "Lyrics translation failed: ${e.message}")
            LyricsTranslationState(on = true, failed = true)
        }
    }

    init {
        // Keeps position/duration/isPlaying in sync while playing (it stops when paused - see
        // startPositionTicker); song changes are always driven explicitly below.
        startPositionTicker()
        followLyricsTranslation()

        // Shuffle, repeat and Like can also change from the home-screen widget. Both are
        // followed as events - a queue mode change, or the library table changing - never polled.
        viewModelScope.launch {
            queue.modeChanges.collect {
                _uiState.value = _uiState.value.copy(
                    isShuffleEnabled = queue.isShuffleEnabled,
                    repeatMode = queue.repeatMode,
                    hasNext = queue.hasNext(),
                    hasPrevious = queue.hasPrevious()
                )
            }
        }
        viewModelScope.launch { allSongsMap.collect { syncLikeFromLibrary(it) } }
        // The library is being reset: a song still loading must not start, and nothing shows as playing.
        viewModelScope.launch { app.libraryResetting.collect { if (it) forgetSong() } }

        // The system media notification's own next/previous buttons are handled entirely
        // inside MusicService (via QueueAwareForwardingPlayer), independent of whether this
        // ViewModel/the app's UI even exists - it advances the shared PlaybackQueue singleton
        // and swaps the player's media item directly. Without this, using those buttons left
        // this ViewModel's own displayed song/lyrics silently stale, still showing whatever was
        // on screen before the notification was used.
        playbackController.addListener(playerListener)

        // This ViewModel instance may be brand new while a song is already playing on the
        // shared MediaSession - e.g. the process was killed after being cleared from recents
        // and the app just relaunched (MusicService's own foreground service survives that
        // independently - see MusicService's own doc), or (before the NavGraph fix pairing
        // this) an Activity recreation. Either way, _uiState still starts at song=null and the
        // transition listener above won't help - it only fires on the NEXT change, and this
        // song already started before this instance existed. Recover it directly instead of
        // showing an empty MiniPlayer/Now Playing screen for audio that's audibly still going.
        playbackController.currentSongId()?.let { songId ->
            if (songId != _uiState.value.song?.telegramMessageId) {
                resyncToExternallyChangedSong(songId, resetPosition = false)
            }
        }
    }

    /**
     * Catches this ViewModel's own displayed state up to a song change it didn't initiate - see
     * the transition listener registered in the init block above. The queue's position is
     * already correct (the service advanced the same shared [PlaybackQueue] instance) and
     * playback is already under way, so unlike [loadCurrentQueuePosition] this must never call
     * [startPlayback] or otherwise touch the transport - it only re-reads what's now playing.
     */
    private fun resyncToExternallyChangedSong(songId: Long, resetPosition: Boolean = true) {
        cancelLyricsFetch()
        viewModelScope.launch {
            val song = (allSongsMap.value[songId]
                ?: withContext(Dispatchers.IO) { repository.getSongById(songId) }
                ?: return@launch).let { repository.withLyrics(it) }
            val rawLrc = song.lyricsSynced.takeIf { !it.isNullOrBlank() }
                ?: song.lyricsPlain.takeIf { !it.isNullOrBlank() && it.contains("[00:") }
            val lines = withContext(Dispatchers.Default) { rawLrc?.let { timedLines(song, it) }.orEmpty() }
            // resetPosition=false is the reconnect-to-an-already-playing-song path (see init{}'s
            // own doc) - that song is somewhere in the middle of playing, not starting over, so
            // pull its REAL current position/playing state from the controller instead of
            // snapping the seekbar back to 0 the way an actual new-song transition should.
            val positionMs = if (resetPosition) 0L else playbackController.currentPositionMs()
            _uiState.value = _uiState.value.copy(
                song = song,
                lyricLines = lines,
                currentPositionMs = positionMs,
                positionSampledAtNanos = System.nanoTime(),
                positionJumps = _uiState.value.positionJumps + 1,
                durationMs = (song.durationSeconds * 1000L).coerceAtLeast(1L),
                hasNext = queue.hasNext(),
                hasPrevious = queue.hasPrevious(),
                errorMessage = null,
                isDownloading = false,
                isPlaying = if (resetPosition) _uiState.value.isPlaying else playbackController.isPlaying()
            )
            refreshQueue()
            // Songs now move on in MusicService, so this is the usual path to the next song:
            // get the one after it ready too (a YouTube link resolved ahead), as an in-app
            // play does, or every change after the first would start with a gap.
            prefetchNextTrack()
            withContext(Dispatchers.IO) { repository.stampLastPlayed(song) }
        }
    }

    /** A collection's Play / Shuffle button: Play goes in order from the top with shuffle off;
     * Shuffle turns shuffle on and starts at a random song. */
    fun playCollection(ids: List<Long>, shuffle: Boolean) {
        if (ids.isEmpty()) return
        if (queue.isShuffleEnabled != shuffle) queue.toggleShuffle()
        playFromQueue(ids, if (shuffle) ids.indices.random() else 0)
    }

    /** Sets a new queue and immediately starts playing the chosen song. */
    fun playFromQueue(ids: List<Long>, startIndex: Int) {
        queue.setQueue(ids, startIndex)
        loadCurrentQueuePosition(songIdOverride = queue.currentSongId())
        refreshQueue()
    }

    /** Opening Lyrics: saved lyrics (or a recent "none found") answer without searching. */
    /**
     * Lyrics as they play: on a kept music video, moved from the song version's times onto the
     * video's (YouTube's own map between the two); then the song's own nudge, set by hand.
     */
    private fun timedLines(song: SongEntity, raw: String): List<LyricLine> {
        val parsed = parseLrc(raw)
        // Lyrics with every line at the same moment aren't timed at all: shown as plain text.
        if (parsed.size > 2 && parsed.all { it.timeMs == parsed[0].timeMs }) return emptyList()
        val video = song.youtubeVideoId
        val segments = if (video != null && SongVersions.keepsVideo(context, video)) SongVersions.pairOf(context, video)?.segments.orEmpty() else emptyList()
        val offset = SongVersions.lyricsOffset(context, song.telegramMessageId)
        if (segments.isEmpty() && offset == 0L) return parsed
        fun at(ms: Long) = (if (segments.isEmpty()) ms else SongVersions.songToVideo(segments, ms)) + offset
        return parsed.map { line -> line.copy(timeMs = at(line.timeMs), words = line.words.map { it.copy(timeMs = at(it.timeMs)) }) }
    }

    /** Re-times the lyrics on screen (after a nudge, or a switch between song and video). */
    private fun retimeLyrics() {
        val song = _uiState.value.song ?: return
        val raw = song.lyricsSynced.takeIf { !it.isNullOrBlank() }
            ?: song.lyricsPlain.takeIf { !it.isNullOrBlank() && it.contains("[00:") } ?: return
        viewModelScope.launch {
            val lines = withContext(Dispatchers.Default) { timedLines(song, raw) }
            if (_uiState.value.song?.telegramMessageId == song.telegramMessageId) _uiState.value = _uiState.value.copy(lyricLines = lines)
        }
    }

    /** The current song's lyrics nudge, in ms (positive: later). */
    fun lyricsOffsetMs(): Long = _uiState.value.song?.let { SongVersions.lyricsOffset(context, it.telegramMessageId) } ?: 0L

    fun nudgeLyrics(deltaMs: Long): Long {
        val song = _uiState.value.song ?: return 0L
        val next = (SongVersions.lyricsOffset(context, song.telegramMessageId) + deltaMs).coerceIn(-10_000L, 10_000L)
        SongVersions.setLyricsOffset(context, song.telegramMessageId, next)
        retimeLyrics()
        return next
    }

    /** For a YouTube music video that has a song version: whether the video itself is kept.
     * Null when there's no choice to make. */
    fun keepsVideo(): Boolean? {
        val video = _uiState.value.song?.youtubeVideoId ?: return null
        SongVersions.pairOf(context, video) ?: return null
        return SongVersions.keepsVideo(context, video)
    }

    /** Plays the music video itself ([keep]) or its song version, from the same moment. */
    fun keepVideo(keep: Boolean) {
        val song = _uiState.value.song ?: return
        val video = song.youtubeVideoId ?: return
        val segments = SongVersions.pairOf(context, video)?.segments ?: return
        if (SongVersions.keepsVideo(context, video) == keep) return
        // Held while the other version loads, so the moment it starts from is where this one stopped.
        playbackController.pause()
        val position = playbackController.currentPositionMs()
        val target = when {
            segments.isEmpty() -> position
            keep -> SongVersions.songToVideo(segments, position)
            else -> SongVersions.videoToSong(segments, position)
        }
        SongVersions.keepVideo(context, video, keep)
        viewModelScope.launch {
            startPlayback(song)
            playbackController.seekTo(target.coerceAtLeast(0L))
            retimeLyrics()
        }
    }

    fun fetchLyricsOnDemand() {
        val song = _uiState.value.song ?: return
        fetchLyrics(song) { repository.fetchLyricsForSong(song) }
    }

    /** The Retry button: searches again even if the last search found nothing. */
    fun retryLyrics() {
        val song = _uiState.value.song ?: return
        fetchLyrics(song) { repository.fetchLyricsForSong(song, force = true) }
    }

    fun fetchLyricsCustom(customTitle: String, customArtist: String) {
        val song = _uiState.value.song ?: return
        val query = song.copy(title = customTitle.trim(), artist = customArtist.trim())
        fetchLyrics(song) { repository.fetchLyricsForSong(song, query = query, force = true) }
    }

    /** Opening the Lyrics source picker: shows which source the current lyrics came from. */
    fun loadLyricsSource() {
        val song = _uiState.value.song ?: return
        // A source still being asked stays marked (its spinner, rows locked): reopening the
        // picker mustn't let a second tap cancel it. A song change clears it (cancelLyricsFetch).
        _lyricsSource.value = LyricsSourceState(loading = _lyricsSource.value.loading)
        // Only the latest lookup counts, and only while its song is still the one playing.
        lyricsSourceJob?.cancel()
        lyricsSourceJob = viewModelScope.launch {
            val current = withContext(Dispatchers.IO) { repository.lyricsProviderFor(song) }
            if (_uiState.value.song?.telegramMessageId == song.telegramMessageId) {
                _lyricsSource.value = _lyricsSource.value.copy(current = current)
            }
        }
    }

    /** Picking a source: asks only it. Found lyrics replace the ones on screen; nothing found
     * keeps them and says so. */
    fun changeLyricsSource(provider: LyricsProvider) {
        val song = _uiState.value.song ?: return
        fetchLyrics(song, showSpinner = false, askingSource = provider) {
            val search = try {
                repository.fetchLyricsFrom(song, provider)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // Never leave the picker stuck on a spinner.
                _lyricsSource.value = _lyricsSource.value.copy(loading = null, message = "Couldn't get lyrics from ${provider.label}.")
                throw e
            }
            // The song may have changed while this source was asked; its picker is then showing
            // the new song, which this answer isn't about.
            val found = search.result
            if (_uiState.value.song?.telegramMessageId == song.telegramMessageId) {
                _lyricsSource.value = _lyricsSource.value.copy(
                    loading = null,
                    current = if (found != null) provider else _lyricsSource.value.current,
                    message = when {
                        found != null -> null
                        search.allAnswered -> "${provider.label} has no lyrics for this song."
                        else -> "Couldn't reach ${provider.label}. Check your connection and try again."
                    }
                )
            }
            found
        }
    }

    /**
     * Runs one lyrics [search] for [song] and shows what it found. One search at a time: a new search
     * or a song change (see cancelLyricsFetch) cancels the previous one, and a finished search only
     * applies if [song] is still the one playing - otherwise a slow search for the previous song
     * wrote that song (and its lyrics) back into state after a skip, briefly showing the wrong
     * lyrics until the player resynced.
     */
    private fun fetchLyrics(
        song: SongEntity,
        showSpinner: Boolean = true,
        askingSource: LyricsProvider? = null,
        search: suspend () -> LyricsResult?
    ) {
        lyricsJob?.cancel()
        // The picker's "asking this source" mark belongs to exactly one search: this one when
        // it's a source pick, else none - a Retry or custom search cancelling a source pick
        // must not leave the picker stuck on its spinner.
        _lyricsSource.value = _lyricsSource.value.copy(
            loading = askingSource,
            message = if (askingSource != null) null else _lyricsSource.value.message
        )
        lyricsJob = viewModelScope.launch {
            if (showSpinner) _uiState.value = _uiState.value.copy(isFetchingLyrics = true)
            val result = try {
                withContext(Dispatchers.IO) { search() }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }

            val freshDbSong = withContext(Dispatchers.IO) { repository.getSongById(song.telegramMessageId)?.let { repository.withLyrics(it) } }
            // A find replaces both (a plain-only source must not leave the old synced lyrics on screen).
            val plain = if (result != null) result.plain else freshDbSong?.lyricsPlain ?: song.lyricsPlain
            val synced = if (result != null) result.synced else freshDbSong?.lyricsSynced ?: song.lyricsSynced
            val rawLrc = synced.takeIf { !it.isNullOrBlank() }
                ?: plain.takeIf { !it.isNullOrBlank() && it.contains("[00:") }
            val lines = withContext(Dispatchers.Default) { rawLrc?.let { timedLines(song, it) }.orEmpty() }

            if (_uiState.value.song?.telegramMessageId != song.telegramMessageId) return@launch
            // state.song carries the lyrics too: the plain-lyrics view reads song.lyricsPlain,
            // and lyricLines stays empty for any result that isn't LRC-synced.
            _uiState.value = _uiState.value.copy(
                song = (freshDbSong ?: song).copy(lyricsPlain = plain, lyricsSynced = synced),
                lyricLines = lines,
                isFetchingLyrics = false
            )
        }
    }

    private fun cancelLyricsFetch() {
        lyricsJob?.cancel()
        lyricsJob = null
        if (_uiState.value.isFetchingLyrics) _uiState.value = _uiState.value.copy(isFetchingLyrics = false)
        if (_lyricsSource.value.loading != null) _lyricsSource.value = _lyricsSource.value.copy(loading = null)
    }

    fun nextSong() {
        val id = repository.nextToPlay(queue) ?: return nothingKept()
        loadCurrentQueuePosition(songIdOverride = id, skipping = true)
        refreshQueue()
    }

    fun previousSong() {
        val id = repository.previousToPlay(queue) ?: return nothingKept()
        loadCurrentQueuePosition(songIdOverride = id, skipping = true)
        refreshQueue()
    }

    /** Offline Mode with no other song of the queue on the phone. */
    private fun nothingKept() {
        if (com.abn3li.telemusic.data.settings.OfflineMode.on && queue.currentSongId() != null)
            _uiState.value = _uiState.value.copy(errorMessage = "Offline Mode is on. No other song here is on this phone")
    }

    fun toggleShuffle() {
        val enabled = queue.toggleShuffle()
        _uiState.value = _uiState.value.copy(
            isShuffleEnabled = enabled,
            hasNext = queue.hasNext(),
            hasPrevious = queue.hasPrevious()
        )
        refreshQueue()
    }

    fun toggleRepeat() {
        val mode = queue.toggleRepeat()
        com.abn3li.telemusic.widget.MusicWidgets.refresh(context)
        _uiState.value = _uiState.value.copy(
            repeatMode = mode,
            hasNext = queue.hasNext(),
            hasPrevious = queue.hasPrevious()
        )
    }

    fun downloadCurrentSong() {
        val song = _uiState.value.song ?: return
        val app = context.applicationContext as com.abn3li.telemusic.TgMusicApp
        val activeFlac = app.flacUpgradeStore.activeFlac.value?.songId == song.telegramMessageId.toString()
        if (_uiState.value.isDownloading || song.isExplicitDownload && (!activeFlac || song.sourceMime == "audio/flac")) return
        viewModelScope.launch {
            _uiState.value = _uiState.value.copy(isDownloading = true)
            val failure = runCatching { repository.downloadExplicitly(song) }.exceptionOrNull()
            if (failure is com.abn3li.telemusic.repository.LibraryResetException) return@launch
            if (failure != null) {
                // Say so - a failed download used to just stop its spinner, with no message.
                if (_uiState.value.song?.telegramMessageId == song.telegramMessageId) {
                    _uiState.value = _uiState.value.copy(
                        isDownloading = false,
                        errorMessage = "Couldn't download \"${song.title}\": ${failure.message ?: "unknown error"}"
                    )
                }
                return@launch
            }
            val updated = repository.getSongById(song.telegramMessageId)
            // Only reflect the finished download in UI state if the user is still looking at
            // THIS song - a download can easily outlast a skip to the next/previous track, and
            // unconditionally writing `song` back here undid that navigation, snapping the
            // screen back to whatever song had just finished downloading regardless of what the
            // user had moved on to. The download itself already landed in the database via
            // downloadExplicitly() above either way, so skipping the UI write here loses
            // nothing - opening this song again later shows it as downloaded correctly.
            if (_uiState.value.song?.telegramMessageId == song.telegramMessageId) {
                _uiState.value = _uiState.value.copy(
                    song = updated ?: song.copy(isExplicitDownload = true),
                    isDownloading = false
                )
            }
        }
    }

    private fun loadCurrentQueuePosition(songIdOverride: Long? = null, skipping: Boolean = false) {
        loadJob?.cancel()
        cancelLyricsFetch()
        // Silence whatever was playing right away, before any slow work (YouTube stream
        // resolution, Telegram prebuffer wait). Pause, not stop: a stopped (idle) player makes
        // Media3 take the system notification down until the next song starts. With Crossfade on, Next
        // and Previous fade it out first, while the next song is looked up.
        if (!skipping || com.abn3li.telemusic.playback.MusicService.running?.fadeOutToChange() != true) playbackController.pause()

        // The song being navigated AWAY from - if it was still mid-stream (no localFilePath yet,
        // so markStreamedFileCached's poll never caught it finishing), tell TDLib to actually
        // stop downloading it. Our own poll coroutine dying (it's a child of the loadJob just
        // cancelled above) doesn't do this on its own - see MusicRepository
        // .cancelStreamingDownload's own doc for why that mattered for storage. Done when this
        // load ends (the new song is in the player by then): cancelling while the old song is
        // still loaded, only paused, could fail its source and stop the player.
        val outgoingSong = _uiState.value.song?.takeIf {
            it.isTelegramSong && !it.isExplicitDownload && it.localFilePath == null
        }
        fun cancelOutgoingDownload() {
            if (outgoingSong != null) {
                viewModelScope.launch(Dispatchers.IO) { repository.cancelStreamingDownload(outgoingSong.telegramFileId) }
            }
        }

        loadJob = viewModelScope.launch {
            val songId = songIdOverride ?: queue.currentSongId() ?: return@launch

            _uiState.value = _uiState.value.copy(loadingSongId = songId)

            // Fast path: the song is almost always already in memory via allSongsMap (it's
            // kept in sync with the library for the pager cards), so this skips a DB
            // round-trip on the common case instead of always awaiting getSongById() - a real
            // chunk of the latency between a swipe settling and the next song loading.
            var song = allSongsMap.value[songId] ?: withContext(Dispatchers.IO) { repository.getSongById(songId) }
            if (song == null) {
                _uiState.value = _uiState.value.copy(errorMessage = "Song not found in library", loadingSongId = null)
                return@launch
            }

            val freshFileId = withContext(Dispatchers.IO) { repository.getFreshFileIdForSong(song) }
            if (freshFileId != song.telegramFileId) {
                song = song.copy(telegramFileId = freshFileId)
            }
            song = repository.withLyrics(song)

            val rawLrc = song.lyricsSynced.takeIf { !it.isNullOrBlank() }
                ?: song.lyricsPlain.takeIf { !it.isNullOrBlank() && it.contains("[00:") }
            val lines = withContext(Dispatchers.Default) { rawLrc?.let { timedLines(song, it) }.orEmpty() }

            val initialPos = if (songIdOverride != null) 0L else playbackController.currentPositionMs()

            _uiState.value = _uiState.value.copy(
                song = song,
                lyricLines = lines,
                currentPositionMs = initialPos,
                positionSampledAtNanos = System.nanoTime(),
                positionJumps = _uiState.value.positionJumps + 1,
                durationMs = (song.durationSeconds * 1000L).coerceAtLeast(1L),
                hasNext = queue.hasNext(),
                hasPrevious = queue.hasPrevious(),
                isShuffleEnabled = queue.isShuffleEnabled,
                repeatMode = queue.repeatMode,
                errorMessage = null,
                isDownloading = false
            )

            withContext(Dispatchers.IO) { repository.stampLastPlayed(song) }

            // Zero automatic lyrics fetch on song change! Only manual when user taps button.

            startPlayback(song)

            // Background pre-fetch the next track in queue so YouTube stream resolution
            // happens ahead of time for instant (0ms) playback startup when auto-advancing.
            prefetchNextTrack()

            // Only clears loadingSongId if this is still the song actually on screen - a fast
            // skip to the next/previous song while a slow YouTube resolve was still in flight
            // would otherwise clear the NEW song's own loading state out from under it once the
            // old resolve finally finished.
            if (_uiState.value.song?.telegramMessageId == song.telegramMessageId) {
                _uiState.value = _uiState.value.copy(loadingSongId = null)
            }

            // Streamed-only auto-cache bookkeeping (does NOT set isExplicitDownload). A local
            // import or a YouTube-streamable row (youtubeVideoId set) is already fully on-device
            // or plays via yt-dlp, either way with no real TDLib file behind it to poll for.
            // This launch is a structured child of loadJob (the coroutine this whole block runs
            // in), so it's automatically cancelled the next time loadCurrentQueuePosition() runs
            // for a different song - see that function's own doc for the other half of this: our
            // poll coroutine dying doesn't stop TDLib's own independent download, which needs an
            // explicit cancel.
            if (song.isTelegramSong && song.localFilePath == null) {
                launch(Dispatchers.IO) { repository.markStreamedFileCached(song) }
            }
        }
        // Finished or cut short by the next skip: either way the old song is done with - unless
        // it's the very song now showing (a replay), whose download must keep going.
        loadJob?.invokeOnCompletion {
            if (outgoingSong?.telegramMessageId != _uiState.value.song?.telegramMessageId) cancelOutgoingDownload()
        }
    }

    // Songs passed over in a row in Offline Mode.
    private var offlineSkips = 0

    private suspend fun startPlayback(song: SongEntity) {
        // repository.resolvePlaybackUri() is the one shared "how do I actually play this song"
        // resolution (local file/referenced content:// URI first, then YouTube stream, then a
        // fresh TDLib file id) - MusicService's next/previous handling and the Android Auto
        // browse tree already go through it, so this no longer duplicates that chain (and no
        // longer risks going stale from it the way a separate copy already has once - see
        // SongEntity.isLocalImport's own doc for why a plain File(path) check specifically would
        // silently break a referenced, not copied, local import).
        val resolution = withContext(Dispatchers.IO) { repository.resolvePlayback(song) }
        val uri = (resolution as? PlaybackResolution.Playable)?.uri
        if (uri != null) {
            offlineSkips = 0
            // A real library row backed by a YouTube video that had no local/cached copy - this
            // is the one case where a fresh resolve can also learn a corrected duration, so pull
            // the just-updated row (see MusicRepository.resolveDirectPlaybackUri's own doc).
            if (song.youtubeVideoId != null && song.localFilePath == null) {
                val freshSong = repository.getSongById(song.telegramMessageId)
                _uiState.value = _uiState.value.copy(
                    song = freshSong ?: song,
                    durationMs = ((freshSong?.durationSeconds ?: song.durationSeconds) * 1000L).takeIf { it > 0 } ?: _uiState.value.durationMs
                )
            }
            com.abn3li.telemusic.playback.MusicService.running?.awaitFadeOut()
            playbackController.playUri(uri, song.telegramMessageId, song.title, song.artist, song.displayArtwork)
        } else {
            val reason = (resolution as? PlaybackResolution.Unplayable)?.reason ?: "it isn't available"
            _uiState.value = _uiState.value.copy(
                errorMessage = "Couldn't play \"${song.title}\" - $reason",
                loadingSongId = null
            )
            // Auto-skip unplayable track after brief pause so playlist playback continues - not
            // while offline, where every next song fails the same way.
            // In Offline Mode the queue's songs that are on the phone do play.
            val offlineMode = com.abn3li.telemusic.data.settings.OfflineMode.on
            // A few at most: a queue of songs that can't be read must not go round forever.
            if (offlineMode && ++offlineSkips > MAX_OFFLINE_SKIPS) { offlineSkips = 0; return }
            if (queue.hasNext() && (offlineMode || (resolution as? PlaybackResolution.Unplayable)?.offline != true)) {
                delay(if (offlineMode) 300 else 1500)
                if (_uiState.value.song?.telegramMessageId == song.telegramMessageId && _uiState.value.loadingSongId == null) {
                    nextSong()
                }
            }
        }
    }

    /** Applies a Like changed outside Now Playing (the widget, a song row). Runs only when the
     * library changes; the database is always written before the in-app star, so the stored
     * value here is never older than what's shown. */
    private fun syncLikeFromLibrary(library: Map<Long, SongEntity>) {
        val shown = _uiState.value.song ?: return
        val stored = library[shown.telegramMessageId] ?: return
        // A Like, or names and cover changed in Edit Info while the song plays.
        if (stored.isFavorite != shown.isFavorite || stored.title != shown.title || stored.artist != shown.artist ||
            stored.album != shown.album || stored.albumArtUrl != shown.albumArtUrl
        ) {
            _uiState.value = _uiState.value.copy(song = shown.copy(isFavorite = stored.isFavorite, title = stored.title,
                artist = stored.artist, album = stored.album, albumArtUrl = stored.albumArtUrl, thumbnailPath = stored.thumbnailPath))
        }
    }

    private fun startPositionTicker() {
        tickerJob?.cancel()
        tickerJob = viewModelScope.launch {
            while (true) {
                // While the next song loads, the player may still be on the one before (fading out).
                val loading = _uiState.value.loadingSongId != null && playbackController.currentSongId() != _uiState.value.song?.telegramMessageId
                val pos = if (loading) _uiState.value.currentPositionMs else playbackController.currentPositionMs()
                val sampledAt = System.nanoTime()
                val playing = playbackController.isPlaying()
                val knownDurationMs = _uiState.value.song?.durationSeconds?.takeIf { it > 0 }?.times(1000L)
                val effectiveDurationMs = knownDurationMs ?: playbackController.durationMs().coerceAtLeast(_uiState.value.durationMs)
                _uiState.value = _uiState.value.copy(
                    currentPositionMs = pos,
                    positionSampledAtNanos = sampledAt,
                    durationMs = effectiveDurationMs,
                    isPlaying = playing
                )
                // Paused: nothing moves, so stop - no polling while idle. The player listener
                // (onIsPlayingChanged / onPositionDiscontinuity) starts it again on a resume or a
                // seek from anywhere: the app, the notification, headphones or the widget.
                if (!playing) break
                delay(300)
            }
        }
    }

    private fun forgetSong() {
        loadJob?.cancel()
        prefetchJob?.cancel()
        cancelLyricsFetch()
        closeRelated()
        queue.clear()
        _uiState.value = _uiState.value.copy(song = null, lyricLines = emptyList(), isPlaying = false, isBuffering = false,
            loadingSongId = null, isDownloading = false, errorMessage = null)
        refreshQueue()
    }

    private fun prefetchNextTrack() {
        prefetchJob?.cancel()
        // The next song, then the one Previous goes to (usually played already, so nothing to do).
        val ids = listOfNotNull(queue.peekNextId(), queue.peekPreviousId().takeIf { queue.hasPrevious() })
            .distinct().filter { it != queue.currentSongId() }
        if (ids.isEmpty()) return
        prefetchJob = viewModelScope.launch(Dispatchers.IO) {
            for (id in ids) {
                val song = allSongsMap.value[id] ?: repository.getSongById(id) ?: continue
                // A Telegram song too while Data Saver plays it from YouTube.
                val streamed = song.youtubeVideoId != null || song.isTelegramSong && com.abn3li.telemusic.data.settings.DataSaver.active()
                if (streamed && song.localFilePath == null) {
                    repository.prefetchYouTubeOpening(song)
                }
            }
        }
    }

    // Shows the new state right away (optimistic), as the state the tap goes TO - not a flip of
    // what's on screen: pause() reports "not playing" to the player listener synchronously,
    // which already updates the state, and flipping after that put the Pause icon back on a
    // paused song. The listener then keeps it right (onIsPlayingChanged).
    fun togglePlayPause() {
        val willPlay = !playbackController.isPlaying()
        playbackController.togglePlayPause()
        _uiState.value = _uiState.value.copy(isPlaying = willPlay)
    }

    fun seekTo(positionMs: Long) {
        // Write the target position into state BEFORE telling the player to seek, not after.
        // The seekbar drops out of its own dragging state the instant this returns, at which
        // point it displays currentPositionMs straight from here - if that still held the
        // stale pre-seek value (only refreshed by the 300ms position ticker), the thumb would
        // visibly snap back to the old spot for up to 300ms before jumping to the real one.
        _uiState.value = _uiState.value.copy(
            currentPositionMs = positionMs,
            positionSampledAtNanos = System.nanoTime(),
            positionJumps = _uiState.value.positionJumps + 1
        )
        playbackController.seekTo(positionMs)
    }

    fun toggleFavorite() {
        val song = _uiState.value.song ?: return
        viewModelScope.launch {
            val newFav = !song.isFavorite
            // A YouTube song played from search isn't in the library yet - setFavorite saves it
            // first (see MusicRepository.saveIfStreamOnly), so the Like lands on a real row.
            repository.setFavorite(song, newFav)
            _uiState.value = _uiState.value.copy(song = song.copy(isFavorite = newFav))
        }
    }

    override fun onCleared() {
        playbackController.removeListener(playerListener)
        tickerJob?.cancel()
        loadJob?.cancel()
        super.onCleared()
    }
}
