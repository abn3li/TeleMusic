package com.abn3li.telemusic.playback

import kotlinx.coroutines.Job
import android.app.PendingIntent
import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import kotlinx.coroutines.flow.collectLatest
import androidx.core.content.ContextCompat
import com.abn3li.telemusic.widget.MusicWidgets
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.mp4.Mp4Extractor
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaLibraryService.MediaLibrarySession
import androidx.media3.session.MediaSession
import com.abn3li.telemusic.AppActivity
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.download.DownloadQuality
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtworkUri
import com.abn3li.telemusic.data.local.isTelegramSong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.abn3li.telemusic.ui.message.AppMessages

// A song whose fresh YouTube link also fails isn't refetched again within this window.
private const val LINK_REFRESH_COOLDOWN_MS = 60_000L

// Unplayable songs passed over in a row when a song ends, before playback just stops.
private const val MAX_UNPLAYABLE_SKIPS = 5

// How often the widget progress bar moves while music plays (see widgetProgressTick).
private const val WIDGET_TICK_MS = 1_000L

class MusicService : MediaLibraryService() {
    companion object {
        // The running service, for the widget's next/previous (same process, main thread).
        @Volatile var running: MusicService? = null
            private set
    }

    // MediaLibrarySession (not a plain MediaSession) is what makes this service browsable by
    // Android Auto/Automotive - see AutoLibraryCallback for the actual browse tree/car playback
    // resolution wired in below via .setCallback().
    private var mediaSession: MediaLibrarySession? = null
    // The player heard now. A crossfade replaces it with the one that loaded the next song.
    private lateinit var player: ExoPlayer
    private var crossfade: Crossfade? = null
    private lateinit var mediaSources: androidx.media3.exoplayer.source.MediaSource.Factory
    private val musicAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var flacUpgrade: FlacUpgradeController? = null
    private var youtubeHistory: YouTubeHistoryReporter? = null

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        running = this
        val app = application as TgMusicApp
        val normalDataSourceFactory = DefaultDataSource.Factory(this, ResolvingDataSource.Factory(app.tdlibManager, app.youtubeAudioCache))
        val dataSourceFactory = androidx.media3.datasource.DataSource.Factory {
            FlacRoutingDataSource(normalDataSourceFactory.createDataSource())
        }

        val extractorsFactory = DefaultExtractorsFactory()
            .setConstantBitrateSeekingEnabled(true)
            .setMp4ExtractorFlags(Mp4Extractor.FLAG_READ_SEF_DATA)

        val defaultSources = DefaultMediaSourceFactory(dataSourceFactory,
            FlacStreamingExtractorsFactory(extractorsFactory))
        // An addon's HLS or DASH link may not end in .m3u8 or .mpd, so the player is told what it is.
        mediaSources = object : androidx.media3.exoplayer.source.MediaSource.Factory by defaultSources {
            override fun createMediaSource(mediaItem: MediaItem): androidx.media3.exoplayer.source.MediaSource {
                val config = mediaItem.localConfiguration
                val type = when {
                    config == null || config.mimeType != null -> null
                    AddonStreams.isHls(config.uri) -> androidx.media3.common.MimeTypes.APPLICATION_M3U8
                    AddonStreams.isDash(config.uri) -> androidx.media3.common.MimeTypes.APPLICATION_MPD
                    else -> null
                }
                val item = if (type != null) mediaItem.buildUpon().setMimeType(type).build() else mediaItem
                return defaultSources.createMediaSource(item)
            }
        }

        // Dynamic Audio Engine: Prioritize software extension decoders (FFmpeg ALAC/FLAC/Opus) over system MediaCodec
        val isFfmpegAvailable = FfmpegLibrary.isAvailable()
        val supportsAlac = FfmpegLibrary.supportsFormat("audio/alac")
        val supportsFlac = FfmpegLibrary.supportsFormat("audio/flac")
        Log.d("MusicService", "FFmpeg Native Engine Loaded: $isFfmpegAvailable, ALAC: $supportsAlac, FLAC: $supportsFlac")

        player = createPlayer(standby = false).player
        serviceScope.launch {
            app.settingsStore.volumeNormalization.collect { on -> if (on) withContext(Dispatchers.IO) { app.loudness.warm() } }
        }
        // The app drives that DAC itself, so Android won't announce it leaving: pause like an unplug.
        app.audioOutput.onDacLost = { android.os.Handler(android.os.Looper.getMainLooper()).post { if (::player.isInitialized) player.pause() } }
        // A song's names or cover changed by hand while it plays: the notification and lock
        // screen take them at once. Wakes only when something is edited.
        serviceScope.launch {
            app.musicRepository.songInfoChanged.collect { id ->
                crossfade?.onSongChanged(id)
                val item = player.currentMediaItem ?: return@collect
                if (item.mediaId != id.toString()) return@collect
                val song = withContext(Dispatchers.IO) { app.musicRepository.getSongById(id) } ?: return@collect
                val meta = item.mediaMetadata.buildUpon()
                    .setTitle(song.title).setArtist(song.artist).setArtworkUri(song.displayArtworkUri).build()
                if (meta == item.mediaMetadata) return@collect
                // Same file: the player only swaps the info, the music keeps going.
                player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(meta).build())
            }
        }
        // A song removed from the library leaves the queue as well, so the mini player doesn't keep
        // showing it. Wakes only when something is removed.
        serviceScope.launch {
            app.musicRepository.songRemoved.collect { id ->
                crossfade?.onSongChanged(id)
                val mediaId = id.toString()
                for (index in player.mediaItemCount - 1 downTo 0) {
                    if (player.getMediaItemAt(index).mediaId == mediaId) player.removeMediaItem(index)
                }
                // It was the song playing: nothing is left to play, so Next doesn't bring the old queue back.
                if (player.mediaItemCount == 0) app.playbackQueue.clear()
            }
        }
        // The sleep timer: one wake-up when it's due, then the music fades out and pauses.
        serviceScope.launch {
            app.sleepTimer.state.collectLatest { state ->
                if (state !is SleepTimer.State.At) return@collectLatest
                kotlinx.coroutines.delay((state.endsAt - SleepTimer.FADE_MS - SystemClock.elapsedRealtime()).coerceAtLeast(0))
                try {
                    val steps = 40
                    for (step in 1..steps) {
                        crossfade?.setSleepLevel(1f - step / steps.toFloat())
                        kotlinx.coroutines.delay(SleepTimer.FADE_MS / steps)
                    }
                    player.pause()
                } finally {
                    crossfade?.setSleepLevel(1f)
                }
                app.sleepTimer.cancel()
            }
        }
        player.addListener(playerListener)
        flacUpgrade = FlacUpgradeController(app, player, serviceScope)
        youtubeHistory = YouTubeHistoryReporter(app, player, serviceScope)
        crossfade = Crossfade(app, serviceScope, crossfadeHost)
        ContextCompat.registerReceiver(
            this, screenReceiver,
            IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            },
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        val sessionActivity = PendingIntent.getActivity(
            this,
            0,
            Intent(this, AppActivity::class.java).setFlags(
                Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            ),
            PendingIntent.FLAG_IMMUTABLE
        )

        mediaSession = MediaLibrarySession.Builder(
            this, sessionPlayer(player), AutoLibraryCallback(app.musicRepository, app.playbackQueue, serviceScope) { app.discoveryRepository }
        )
            .setSessionActivity(sessionActivity)
            .build()
    }

    @OptIn(UnstableApi::class)
    private val playerListener = object : Player.Listener {
        override fun onPlayerError(error: PlaybackException) {
            if (player.currentMediaItem?.localConfiguration?.uri?.scheme == "quality") {
                android.util.Log.i("FlacTransfer", "FLAC playback error: ${error.errorCodeName}")
            }
            if (flacUpgrade?.fallback() != true) {
                if (skipCutOffSong()) return
                refreshExpiredStreamLink(error)
                playYouTubeTwin(error)
            }
        }

        // The end-of-song advance lives here, in the service, so the queue keeps playing
        // with the app closed (it used to live only in Now Playing's listener, which goes
        // away with the app's screen). The app follows along via its transition listener.
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_READY) onSongReady()
            if (playbackState == Player.STATE_ENDED) {
                SabrSessions.release(player.currentMediaItem?.localConfiguration?.uri)
                advanceAfterSongEnded()
            }
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            if (reason == Player.DISCONTINUITY_REASON_SEEK) crossfade?.onSeek()
        }

        override fun onEvents(player: Player, events: Player.Events) {
            // A SABR song fetches as playback goes: tell it where playback is, and stop it
            // fetching while paused (see SabrSessions). Only on events - nothing polls.
            val uri = player.currentMediaItem?.localConfiguration?.uri
            // The link played before stops fetching, and is kept in the cache if it came whole
            // (see SabrSessions.leave). An upgrade to FLAC changes the link, not always the song.
            if (lastSabrUri != uri) {
                SabrSessions.leave(lastSabrUri)
                if (player.playWhenReady) SabrSessions.enter(uri, player.currentPosition)
            }
            lastSabrUri = uri?.takeIf { SabrSessions.handles(it) }
            if (SabrSessions.handles(uri)) {
                if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY,
                        Player.EVENT_IS_PLAYING_CHANGED, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED)) {
                    SabrSessions.onPosition(uri, player.currentPosition, player.isPlaying, player.playbackParameters.speed)
                }
                if (events.contains(Player.EVENT_PLAY_WHEN_READY_CHANGED)) {
                    if (player.playWhenReady) SabrSessions.onResume(uri, player.currentPosition)
                    else SabrSessions.onPause(uri)
                }
            }
            if (events.containsAny(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_TIMELINE_CHANGED)) {
                flacUpgrade?.onPlayerEvent()
            }
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY
                )
            ) onPlayerChangedForWidgets()
            if (events.containsAny(
                    Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_TIMELINE_CHANGED, Player.EVENT_POSITION_DISCONTINUITY,
                    Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED,
                    Player.EVENT_IS_LOADING_CHANGED, Player.EVENT_PLAYBACK_PARAMETERS_CHANGED
                )
            ) crossfade?.update()
        }
    }

    /** A player with the app's decoders and output. A [standby] one gets ready without being the one
     * heard (see Crossfade). */
    @OptIn(UnstableApi::class)
    private fun createPlayer(standby: Boolean): PlayerVoice {
        // Float is built in but only offered for an external output that asks for it (see
        // AudioOutputRouter); the phone speaker keeps 16-bit.
        val audioOutput = (application as TgMusicApp).audioOutput
        val output = PlayerOutput(audioOutput, standby)
        val renderersFactory = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean,
                                        enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink =
                RoutedAudioSink(
                    androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                        .setEnableFloatOutput(true)
                        .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                        .build(),
                    audioOutput, output
                )

            // The FFmpeg decoder, with the app deciding per source whether it decodes to float.
            override fun buildAudioRenderers(
                context: android.content.Context, extensionRendererMode: Int,
                mediaCodecSelector: androidx.media3.exoplayer.mediacodec.MediaCodecSelector, enableDecoderFallback: Boolean,
                audioSink: androidx.media3.exoplayer.audio.AudioSink, eventHandler: android.os.Handler,
                eventListener: androidx.media3.exoplayer.audio.AudioRendererEventListener,
                out: java.util.ArrayList<androidx.media3.exoplayer.Renderer>
            ) {
                super.buildAudioRenderers(context, extensionRendererMode, mediaCodecSelector, enableDecoderFallback,
                    audioSink, eventHandler, eventListener, out)
                val index = out.indexOfFirst { it is androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer }
                if (index >= 0) out[index] = androidx.media3.decoder.ffmpeg.SourceAwareFfmpegAudioRenderer(
                    eventHandler, eventListener, audioSink, output)
            }
        }
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableAudioTrackPlaybackParams(true)

        val player = ExoPlayer.Builder(this, renderersFactory)
            .setMediaSourceFactory(mediaSources)
            .setAudioAttributes(musicAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
        // Audio only: a YouTube stream can be a video file (YouTube now often answers with one),
        // and its picture was decoded in the background for nothing - CPU, battery and heat.
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(androidx.media3.common.C.TRACK_TYPE_VIDEO, true)
            .build()
        // Volume Normalization goes by song. Told here at once: the player has yet to open the song.
        player.addListener(object : Player.Listener {
            override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) { output.song = playingSong(player) }
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { output.song = playingSong(player) }
        })
        return PlayerVoice(player, output)
    }

    /** What's in [player], when that's one song. */
    private fun playingSong(player: Player): PlayingSong? {
        val item = player.currentMediaItem?.takeIf { player.mediaItemCount == 1 } ?: return null
        val uri = item.localConfiguration?.uri ?: return null
        val file = uri.takeIf { it.scheme == "file" }?.path?.let { java.io.File(it) }
        val folder = file?.parentFile?.name
        // A song can be streamed as its music video or as the song itself, and its better copy can
        // come from different places: they're told apart by the video, and by the copy's exact size
        // (the same while it arrives and once it's saved).
        val copy = when {
            uri.scheme == "quality" -> LoudnessStore.copy(LoudnessStore.UPGRADE, FlacStreamRegistry.streams[uri.lastPathSegment]?.totalSize)
            file != null && (folder == "flac_cache" || folder == "addon_copies") -> LoudnessStore.copy(LoudnessStore.UPGRADE, file.length())
            uri.scheme == "http" || uri.scheme == "https" || uri.scheme == YouTubeAudioCache.CACHED_SCHEME || uri.scheme == SabrSessions.SCHEME ->
                LoudnessStore.copy(LoudnessStore.STREAM, (application as TgMusicApp).youtubeAudioCache.videoOf(uri))
            else -> LoudnessStore.FILE
        }
        return PlayingSong(item.mediaId, copy, item.mediaMetadata.extras?.getString(EXTRA_PLAYBACK_INSTANCE) ?: item.mediaId,
            player.duration.coerceAtLeast(0L))
    }

    @OptIn(UnstableApi::class)
    private fun sessionPlayer(player: Player): Player {
        val app = application as TgMusicApp
        return QueueAwareForwardingPlayer(
            player = player,
            queueHasNext = { app.playbackQueue.hasNext() },
            queueHasPrevious = { app.playbackQueue.hasPrevious() },
            onSeekToNext = { skipTo(app.musicRepository.nextToPlay(app.playbackQueue)) },
            onSeekToPrevious = { skipTo(app.musicRepository.previousToPlay(app.playbackQueue)) }
        )
    }

    @OptIn(UnstableApi::class)
    private val crossfadeHost = object : Crossfade.Host {
        override val player: ExoPlayer get() = this@MusicService.player
        override val changingSong: Boolean get() = this@MusicService.changingSong
        override fun newStandbyPlayer() = createPlayer(standby = true)
        override fun mediaItem(song: SongEntity, uri: Uri) = mediaItemOf(song, uri)
        override fun takeOver(next: PlayerVoice, song: SongEntity) = switchPlayer(next, song)
    }

    /** Crossfade: [next], which already holds [song], becomes the service's player and starts. The
     * old one is left playing, without anything listening to it. */
    @OptIn(UnstableApi::class)
    private fun switchPlayer(next: PlayerVoice, song: SongEntity) {
        val old = player
        val outgoingId = old.currentMediaItem?.mediaId?.toLongOrNull()
        old.removeListener(playerListener)
        // It lets go of the audio focus first: the new player asking for it would pause it.
        old.setAudioAttributes(musicAttributes, false)
        cacheJob?.cancel()
        next.output.goLive()
        player = next.player
        player.addListener(playerListener)
        youtubeHistory?.follow(player)
        flacUpgrade?.follow(player)
        // Playing before the session sees it, so the service stays in the foreground throughout.
        player.play()
        mediaSession?.player = sessionPlayer(player)
        // It was ready before anyone listened.
        if (player.playbackState == Player.STATE_READY) onSongReady()
        serviceScope.launch { afterSongStarted(song, outgoingId) }
    }

    private fun onSongReady() {
        flacUpgrade?.onReady()
        // The client that gave this link works here (see NativeStreamResolver).
        player.currentMediaItem?.localConfiguration?.uri?.let {
            com.abn3li.telemusic.data.youtube.stream.NativeStreamResolver.reportPlaybackSuccess(it.toString())
        }
    }

    // Notification / headset / lock screen / Android Auto skips. One at a time: a newer skip
    // cancels the previous one's resolve, so two quick taps can't finish out of order and leave
    // the player on a different song than the queue.
    private var skipJob: Job? = null

    // True while a song change started here is getting the next song ready (see
    // onUpdateNotification). The player sits paused or ended meanwhile, which would otherwise
    // drop the service out of the foreground - and from the background (screen off) Android
    // doesn't let it back in, so the next song played with no notification, or didn't start.
    @Volatile
    private var changingSong = false

    /** Runs a song change as the one current [skipJob], keeping the service in the foreground
     * until it's done. */
    private fun startSongChange(block: suspend () -> Unit) {
        skipJob?.cancel()
        changingSong = true
        val job = serviceScope.launch { block() }
        skipJob = job
        job.invokeOnCompletion {
            if (skipJob !== job) return@invokeOnCompletion
            changingSong = false
            // The crossfade waited for this change; the new song's end is worked out from here.
            widgetHandler.post { crossfade?.update() }
        }
    }

    @OptIn(UnstableApi::class)
    override fun onUpdateNotification(session: MediaSession, startInForegroundRequired: Boolean) {
        super.onUpdateNotification(session, startInForegroundRequired || changingSong)
    }

    // Background "did this stream finish?" poll for the song a skip started - same auto-cache
    // bookkeeping NowPlayingViewModel does for in-app plays, replaced on every skip.
    private var cacheJob: Job? = null

    /** Widget next/previous: the same skip the notification buttons do. Main thread only. */
    fun skipToNextFromWidget() = (application as TgMusicApp).let { skipTo(it.musicRepository.nextToPlay(it.playbackQueue)) }
    fun skipToPreviousFromWidget() = (application as TgMusicApp).let { skipTo(it.musicRepository.previousToPlay(it.playbackQueue)) }

    /** The app is changing songs: this one fades out and pauses. False when it should just pause. */
    @OptIn(UnstableApi::class)
    fun fadeOutToChange(): Boolean = crossfade?.fadeOutToChange() == true

    /** Returns once that fade is over. */
    @OptIn(UnstableApi::class)
    suspend fun awaitFadeOut() { crossfade?.awaitFadeOut() }

    private fun skipTo(songId: Long?) {
        if (songId == null) return
        startSongChange { playAdjacentSong(songId) }
    }

    /** A song finished on its own: play the queue's next one (Repeat One replays it; Repeat off
     * stops at the end). A song that can't be played is passed over, a few at most, the way the
     * in-app player skips an unplayable song. */
    private fun advanceAfterSongEnded() {
        // The sleep timer was set to this song's end: the music stops here.
        val timer = (application as TgMusicApp).sleepTimer
        if (timer.state.value == SleepTimer.State.EndOfSong) {
            timer.cancel()
            return
        }
        val queue = (application as TgMusicApp).playbackQueue
        // Only the queue's own current song ending moves the queue on - not a one-off stream
        // played from search (the queue is empty then) or an item already replaced.
        val endedId = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return
        if (endedId != queue.currentSongId()) return
        // The next song was already loading for a crossfade: it carries on right here.
        if (crossfade?.continueAfterEnd() == true) return
        startSongChange {
            val before = queue.snapshot()
            var lastTried: Long? = null
            for (attempt in 0 until MAX_UNPLAYABLE_SKIPS) {
                val nextId = (application as TgMusicApp).musicRepository.nextToPlay(queue, auto = true) ?: break
                lastTried = nextId
                if (playAdjacentSong(nextId)) return@startSongChange
                // Not played because the user moved on meanwhile: leave the queue where they put it.
                if (queue.currentSongId() != nextId) return@startSongChange
            }
            // Nothing could be played: put the queue back on the song that ended, so the app
            // (still showing that song) and the queue agree, and say why the music stopped.
            if (lastTried != null && queue.currentSongId() == lastTried) {
                queue.restore(before)
                AppMessages.show(this@MusicService, "Couldn't play the next songs", long = true)
            }
        }
    }

    /** Plays [songId]; false when it couldn't be played (or the queue moved on meanwhile). */
    private suspend fun playAdjacentSong(songId: Long): Boolean {
        val app = application as TgMusicApp
        val repository = app.musicRepository

        // Pause, not stop: a stopped (idle) player makes Media3 take the notification down until
        // the next song starts, which flickered it on every change - and with the screen off it
        // never came back (see changingSong). The old song stays loaded until the new one
        // replaces it below.
        val outgoingId = player.currentMediaItem?.mediaId?.toLongOrNull()
        if (crossfade?.fadeOutToChange() != true) player.pause()
        cacheJob?.cancel()

        val song = withContext(Dispatchers.IO) { repository.getSongById(songId) } ?: return false
        val uri = withContext(Dispatchers.IO) { repository.resolvePlaybackUri(song) } ?: return false
        if (app.playbackQueue.currentSongId() != songId) return false

        crossfade?.awaitFadeOut()
        if (app.playbackQueue.currentSongId() != songId) return false
        player.setMediaItem(mediaItemOf(song, uri), true)
        player.prepare()
        player.play()
        afterSongStarted(song, outgoingId)
        return true
    }

    private fun mediaItemOf(song: SongEntity, uri: Uri): MediaItem =
        MediaItem.Builder()
            .setUri(uri)
            .setMediaId(song.telegramMessageId.toString())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artist)
                    .setArtworkUri(song.displayArtworkUri)
                    .setExtras(android.os.Bundle().apply {
                        putString(EXTRA_PLAYBACK_INSTANCE, java.util.UUID.randomUUID().toString())
                    })
                    .build()
            )
            .build()

    /** What follows once [song] is in the player in place of [outgoingId]. */
    private suspend fun afterSongStarted(song: SongEntity, outgoingId: Long?) {
        val repository = (application as TgMusicApp).musicRepository
        // The old song's background download stops only now that it's out of the player:
        // cancelling it while still loaded could fail its source and stop the player anyway.
        // (Otherwise every skipped-past stream kept downloading to completion, untracked.)
        if (outgoingId != null && outgoingId != song.telegramMessageId) {
            val outgoing = withContext(Dispatchers.IO) { repository.getSongById(outgoingId) }
            if (outgoing != null && !outgoing.isLocalImport && outgoing.youtubeVideoId == null &&
                !outgoing.isExplicitDownload && outgoing.localFilePath == null && outgoing.telegramFileId != 0
            ) {
                serviceScope.launch(Dispatchers.IO) { repository.cancelStreamingDownload(outgoing.telegramFileId) }
            }
        }

        withContext(Dispatchers.IO) { repository.stampLastPlayed(song) }
        // Skipped past meanwhile: the poll below belongs to the song playing now.
        if (player.currentMediaItem?.mediaId != song.telegramMessageId.toString()) return
        if (song.isTelegramSong && song.localFilePath == null) {
            cacheJob = serviceScope.launch(Dispatchers.IO) { repository.markStreamedFileCached(song) }
        }
    }

    // ---- Home-screen widgets ----
    // The widgets are redrawn on player events only. The one repeating job is the progress
    // bar's once-a-second step, and it runs only while ALL of these hold: music is playing, a
    // widget is placed, the screen is on and unlocked. Pause, screen off or lock stops it.
    private val widgetHandler = Handler(Looper.getMainLooper())
    private val widgetProgressTick = object : Runnable {
        override fun run() {
            if (!shouldTickWidgets()) return
            MusicWidgets.updateProgress(this@MusicService)
            widgetHandler.postDelayed(this, WIDGET_TICK_MS)
        }
    }
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = updateWidgetTicking()
    }

    private fun onPlayerChangedForWidgets() {
        val duration = player.duration.takeIf { it != androidx.media3.common.C.TIME_UNSET && it > 0 } ?: 0L
        MusicWidgets.onPlayerChanged(
            this,
            MusicWidgets.PlayerState(
                songId = player.currentMediaItem?.mediaId?.toLongOrNull(),
                isPlaying = player.isPlaying,
                positionMs = player.currentPosition,
                durationMs = duration
            )
        )
        updateWidgetTicking()
    }

    private fun shouldTickWidgets(): Boolean {
        if (!player.isPlaying || !MusicWidgets.hasWidgets(this)) return false
        val interactive = getSystemService(PowerManager::class.java)?.isInteractive ?: true
        val locked = getSystemService(KeyguardManager::class.java)?.isKeyguardLocked ?: false
        return interactive && !locked
    }

    private fun updateWidgetTicking() {
        widgetHandler.removeCallbacks(widgetProgressTick)
        if (shouldTickWidgets()) widgetHandler.postDelayed(widgetProgressTick, WIDGET_TICK_MS)
    }

    // The SABR song last playing, to keep it in the cache once playback leaves it.
    private var lastSabrUri: Uri? = null

    // The last expired-link recovery (see refreshExpiredStreamLink): its job, song and time.
    private var linkRefreshJob: Job? = null
    private var lastLinkRefreshSongId: Long? = null
    private var lastLinkRefreshAtMs = 0L

    /**
     * A YouTube stream link only works for a few hours, so resuming a song paused for longer
     * fails with an HTTP error that retrying the same link can never fix. This drops the cached
     * link, fetches a fresh one and continues from the same position, keeping play/pause as it
     * was. Runs only after an error, at most once per song per minute - a song that fails even
     * with a fresh link stays a normal playback error instead of retrying forever.
     */
    private fun refreshExpiredStreamLink(error: PlaybackException) {
        if (error.errorCode != PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) return
        val item = player.currentMediaItem ?: return
        val songId = item.mediaId.toLongOrNull() ?: return
        if (linkRefreshJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (songId == lastLinkRefreshSongId && now - lastLinkRefreshAtMs < LINK_REFRESH_COOLDOWN_MS) return
        lastLinkRefreshSongId = songId
        lastLinkRefreshAtMs = now
        val positionMs = player.currentPosition
        val repository = (application as TgMusicApp).musicRepository
        val failedLink = item.localConfiguration?.uri?.toString()
        val responseCode = (error.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode
        linkRefreshJob = serviceScope.launch {
            // The next lookup skips the client whose link was refused, and refreshes what may have caused it.
            failedLink?.let { com.abn3li.telemusic.data.youtube.stream.NativeStreamResolver.reportPlaybackFailure(it, responseCode) }
            val song = withContext(Dispatchers.IO) { repository.getSongById(songId) }
            val uri = if (song?.addonId != null) {
                repository.invalidateAddonStream(song)
                withContext(Dispatchers.IO) { repository.resolvePlaybackUri(song) } ?: return@launch
            } else if (song != null) {
                // A Telegram song on its Data Saver copy has a link that runs out as well.
                val videoId = song.youtubeVideoId ?: repository.dataSaverCopy(song) ?: return@launch
                repository.invalidateStreamCache(videoId)
                // A music video plays as its song version: that's the link that ran out.
                repository.invalidateStreamCache(com.abn3li.telemusic.data.youtube.SongVersions.playbackId(this@MusicService, videoId))
                withContext(Dispatchers.IO) { repository.resolvePlaybackUri(song) } ?: return@launch
            } else {
                // A stream played from search or Discovery: no library row, so its video id
                // travels on the media item (see PlaybackController.playUri).
                val videoId = item.mediaMetadata.extras?.getString(EXTRA_YOUTUBE_VIDEO_ID) ?: return@launch
                val app = application as TgMusicApp
                app.ytDlpRepository.invalidateStreamCache(videoId)
                val stream = app.ytDlpRepository.resolveStreamUrl(videoId, DownloadQuality.BEST.formatSelector)
                    .getOrNull()?.streamUrl?.takeIf { it.isNotBlank() } ?: return@launch
                Uri.parse(stream)
            }
            // The user may have moved on to another song while the link was being fetched.
            if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
            player.setMediaItem(item.buildUpon().setUri(uri).build(), positionMs)
            player.prepare()
        }
    }

    private var lastCutOffAtMs = 0L

    /** Offline Mode turned on while a song streamed: when what was loaded of it runs out, the
     * queue's next song on the phone plays. At most every few seconds, so songs that can't be read
     * don't chase each other. True when Offline Mode is on: there's no link to look up again. */
    private fun skipCutOffSong(): Boolean {
        if (!com.abn3li.telemusic.data.settings.OfflineMode.on) return false
        val now = SystemClock.elapsedRealtime()
        val app = application as TgMusicApp
        val failed = player.currentMediaItem?.mediaId?.toLongOrNull()
        if (now - lastCutOffAtMs < 5_000L || failed != app.playbackQueue.currentSongId()) return true
        lastCutOffAtMs = now
        app.musicRepository.nextToPlay(app.playbackQueue, auto = true)?.takeIf { it != failed }?.let(::skipTo)
        return true
    }

    private var twinJob: Job? = null
    private var lastTwinSongId: Long? = null
    private var lastTwinAtMs = 0L

    /**
     * A Telegram song that fails to play (not downloadable, Telegram signed out) carries on from
     * the same place as its YouTube copy, when one is known (see SongTwins). Once per song a
     * minute, so a copy that fails too stays a normal playback error. The queue still holds the
     * Telegram song: nothing about it changes.
     */
    private fun playYouTubeTwin(error: PlaybackException) {
        // An HTTP error is a YouTube stream already (see refreshExpiredStreamLink).
        if (error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS) return
        val item = player.currentMediaItem ?: return
        val songId = item.mediaId.toLongOrNull() ?: return
        // Already on its YouTube copy.
        if (item.localConfiguration?.uri?.scheme.let { it == "http" || it == "https" || it == YouTubeAudioCache.CACHED_SCHEME || it == SabrSessions.SCHEME }) return
        if (twinJob?.isActive == true) return
        val now = SystemClock.elapsedRealtime()
        if (songId == lastTwinSongId && now - lastTwinAtMs < LINK_REFRESH_COOLDOWN_MS) return
        val positionMs = player.currentPosition
        val repository = (application as TgMusicApp).musicRepository
        twinJob = serviceScope.launch {
            val song = withContext(Dispatchers.IO) { repository.getSongById(songId) } ?: return@launch
            if (song.telegramFileId == 0 || song.youtubeVideoId != null) return@launch
            val uri = withContext(Dispatchers.IO) { repository.resolveYouTubeTwin(song) } ?: return@launch
            // The user may have moved on to another song meanwhile.
            if (player.currentMediaItem?.mediaId != item.mediaId) return@launch
            lastTwinSongId = songId
            lastTwinAtMs = SystemClock.elapsedRealtime()
            android.util.Log.i("MusicService", "Telegram copy failed (${error.errorCodeName}); playing its YouTube copy")
            player.setMediaItem(item.buildUpon().setUri(uri).build(), positionMs)
            player.prepare()
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player ?: return
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        if (running === this) running = null
        widgetHandler.removeCallbacks(widgetProgressTick)
        runCatching { unregisterReceiver(screenReceiver) }
        // The player goes away with the service: widgets show the song as paused.
        val last = MusicWidgets.player
        MusicWidgets.onPlayerChanged(
            this, last.copy(isPlaying = false, positionMs = last.positionNow(), atElapsedMs = SystemClock.elapsedRealtime())
        )
        crossfade?.close()
        crossfade = null
        flacUpgrade?.close()
        youtubeHistory?.close()
        serviceScope.cancel()
        mediaSession?.run { player.release(); release(); mediaSession = null }
        (application as TgMusicApp).audioOutput.onDacLost = null
        (application as TgMusicApp).audioOutput.onPlayerReleased()
        super.onDestroy()
    }
}
