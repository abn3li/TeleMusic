package com.abn3li.telemusic.playback

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.isTelegramSong
import com.abn3li.telemusic.repository.LibraryAlbumMatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** A player together with its own way to the output. */
@UnstableApi
internal class PlayerVoice(val player: ExoPlayer, val output: PlayerOutput)

/**
 * Lets the end of a song and the start of the next one overlap, and softens a skip.
 *
 * Shortly before the end the next song is loaded into a second player. When the time comes that
 * player takes over as the service's own, and the old one plays out what it already holds while it
 * fades. Whatever is missing for that (the next song isn't loaded, the end of this one isn't, the
 * output plays bit-perfect...) leaves the change to the usual end-of-song path in MusicService.
 *
 * Nothing is polled: one wake-up is set from the player's own events, and there's a second player
 * only for the last seconds of a song. Main thread only.
 */
@UnstableApi
internal class Crossfade(
    private val app: TgMusicApp,
    private val scope: CoroutineScope,
    private val host: Host
) {
    interface Host {
        val player: ExoPlayer
        /** A song change is already under way. */
        val changingSong: Boolean
        fun newStandbyPlayer(): PlayerVoice
        fun mediaItem(song: SongEntity, uri: Uri): MediaItem
        /** Makes [next] the service's player, playing [song]. The one before keeps going, on its own. */
        fun takeOver(next: PlayerVoice, song: SongEntity)
    }

    private class Incoming(val voice: PlayerVoice, val song: SongEntity, val uri: Uri) {
        var failed = false
    }

    private class Tail(val player: ExoPlayer, val nextPlay: String?)

    private val queue get() = app.playbackQueue
    private val settings get() = app.settingsStore.crossfade.value

    private var wake: Job? = null
    private var loading: Job? = null
    private var loadingId: Long? = null
    private var incoming: Incoming? = null
    // A change that stays as it is (same album, or the next song wouldn't load): not tried twice.
    private var settled: Pair<String?, Long>? = null

    private var tail: Tail? = null
    private var tailFade: Job? = null

    // The volume is these multiplied together.
    private var sleepLevel = 1f
    private var skipLevel = 1f
    private var inLevel = 1f
    private var outLevel = 0f
    private var skipOut: Job? = null
    private var skipIn: Job? = null

    init {
        scope.launch { app.settingsStore.crossfade.collect { update() } }
    }

    /** Something about the playback changed. */
    fun update() {
        val player = host.player
        tail?.let {
            // Taken by a call or an assistant, the player still wants to play: the old song must stop too.
            if (!player.playWhenReady || player.playbackSuppressionReason != Player.PLAYBACK_SUPPRESSION_REASON_NONE ||
                player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED ||
                player.currentMediaItem.playId() != it.nextPlay) endTail()
        }
        // A song starting after a skip comes in softly; so does anything else played from there.
        if (player.isPlaying && skipLevel < 1f && skipOut == null && skipIn == null) {
            skipIn = scope.launch { ramp(1f) }.also { job -> job.invokeOnCompletion { if (skipIn === job) skipIn = null } }
        }
        plan()
    }

    // ---------- the end of a song ----------

    /** Works out what the end of this song needs now, and when to look again. */
    private fun plan() {
        wake?.cancel()
        wake = null
        val player = host.player
        if (!possible(player)) { dropIncoming(); return }
        if (!player.isPlaying) return  // a stall: playing on brings an event
        val left = timeLeft(player)
        val length = settings.seconds * 1000L
        val untilLoad = left - length - LOAD_AHEAD_MS
        if (untilLoad > 0) {
            if (untilLoad > SEEK_BACK_MS) dropIncoming()
            wakeIn(untilLoad)
            return
        }
        if (!overlaps()) { dropIncoming(); return }
        load(player)
        val untilStart = left - length
        if (untilStart > 0) { wakeIn(untilStart); return }
        // Late (a seek, or the next song took its time to load): a shorter overlap still does.
        val next = incoming ?: return
        if (left < SHORTEST_MS || next.failed || next.voice.player.playbackState != Player.STATE_READY || !loadedToEnd(player)) return
        change(next, left.coerceAtMost(length))
    }

    private fun wakeIn(ms: Long) {
        wake = scope.launch {
            delay(ms)
            wake = null
            plan()
        }
    }

    private fun possible(player: ExoPlayer): Boolean {
        if (!settings.enabled || !player.playWhenReady || host.changingSong || skipOut != null) return false
        if (player.playbackState != Player.STATE_READY && player.playbackState != Player.STATE_BUFFERING) return false
        val id = player.currentMediaItem?.mediaId?.toLongOrNull() ?: return false
        return id == queue.currentSongId() && player.duration != C.TIME_UNSET && player.duration >= SHORTEST_SONG_MS
    }

    /** What can be changed while a song plays, so it's asked only once its end is near. */
    private fun overlaps() = queue.repeatMode != RepeatMode.ONE && !app.audioOutput.bitPerfectInUse() &&
        app.sleepTimer.state.value != SleepTimer.State.EndOfSong

    private fun timeLeft(player: ExoPlayer): Long =
        ((player.duration - player.currentPosition).coerceAtLeast(0) / player.playbackParameters.speed).toLong()

    /** From here on the song plays from memory: its source can close or be reused. */
    private fun loadedToEnd(player: ExoPlayer) = player.bufferedPosition >= player.duration - LOADED_SLACK_MS

    /** An MP3 without a length of its own gets one estimated from its first moments, which can fall well
     * short of its real end. Overlapping there would cut the song off, so it plays out instead. */
    private fun endsLater(player: ExoPlayer, song: SongEntity?) = song != null &&
        player.audioFormat?.sampleMimeType == MimeTypes.AUDIO_MPEG &&
        song.durationSeconds * 1000L > player.duration + ESTIMATE_SLACK_MS

    /** The song that would follow on its own, without moving the queue. */
    private fun nextId(): Long? {
        val before = queue.snapshot()
        val id = app.musicRepository.nextToPlay(queue, auto = true)
        queue.restore(before)
        return id?.takeIf { it != queue.currentSongId() }
    }

    /** Gets the next song ready in a second player, once this one no longer needs its source. */
    private fun load(player: ExoPlayer) {
        val id = nextId()
        if (id == null) { dropIncoming(); return }
        if (incoming?.song?.telegramMessageId == id || loadingId == id) return
        dropIncoming()
        val play = player.currentMediaItem.playId()
        if (settled == play to id || !loadedToEnd(player)) return
        val currentId = queue.currentSongId() ?: return
        loadingId = id
        val job = scope.launch {
            val song = withContext(Dispatchers.IO) { app.musicRepository.getSongById(id) }
            val current = withContext(Dispatchers.IO) { app.musicRepository.getSongById(currentId) }
            val stays = song == null || settings.keepAlbums && sameAlbum(current, song) || endsLater(player, current)
            val uri = if (stays) null else withContext(Dispatchers.IO) { runCatching { app.musicRepository.resolvePlaybackUri(song!!) }.getOrNull() }
            if (song == null || uri == null) { settled = play to id; return@launch }
            // Playback moved on, or the queue did, while the link was looked up.
            if (host.player.currentMediaItem.playId() != play || nextId() != id || !possible(host.player) || !overlaps()) return@launch
            val voice = host.newStandbyPlayer()
            val next = Incoming(voice, song, uri)
            incoming = next
            voice.player.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(playbackState: Int) {
                    if (incoming === next && playbackState == Player.STATE_READY) plan()
                }
                override fun onPlayerError(error: PlaybackException) {
                    if (incoming !== next) return
                    Log.i(TAG, "The next song didn't load ahead: ${error.errorCodeName}")
                    next.failed = true
                    settled = play to id
                }
            })
            voice.player.playbackParameters = host.player.playbackParameters
            voice.player.volume = 0f
            voice.player.setMediaItem(host.mediaItem(song, uri))
            voice.player.prepare()
        }
        loading = job
        job.invokeOnCompletion { if (loading === job) { loading = null; loadingId = null } }
    }

    /** The song ended before an overlap could start; true when the next one, loaded or loading, carries on from here. */
    fun continueAfterEnd(): Boolean {
        val next = incoming ?: return false
        if (next.failed || !settings.enabled || !overlaps()) return false
        return change(next, 0L)
    }

    private fun change(next: Incoming, length: Long): Boolean {
        val before = queue.snapshot()
        if (app.musicRepository.nextToPlay(queue, auto = true) != next.song.telegramMessageId) {
            // The queue was changed meanwhile: the song now next is loaded instead, time allowing.
            queue.restore(before)
            dropIncoming()
            if (length > 0) wakeIn(0)
            return false
        }
        wake?.cancel()
        wake = null
        incoming = null
        endTail()
        val old = host.player
        val player = next.voice.player
        // Never longer than half of the song coming in.
        val overlap = player.duration.let { if (it == C.TIME_UNSET || it <= 0) length else length.coerceAtMost(it / 2) }
        if (overlap >= SHORTEST_MS) {
            tail = Tail(old, player.currentMediaItem.playId())
            inLevel = 0f
            outLevel = 1f
        }
        val leaving = tail
        host.takeOver(next.voice, next.song)
        applyVolume()
        if (leaving == null) retire(old)
        else if (tail === leaving) tailFade = scope.launch { overlap(leaving, overlap) }
        update()
        return true
    }

    private suspend fun overlap(leaving: Tail, length: Long) {
        val start = SystemClock.elapsedRealtime()
        while (true) {
            val part = (SystemClock.elapsedRealtime() - start).toFloat() / length
            if (part >= 1f) break
            // Equal power: the two together stay as loud as one.
            inLevel = sin(part * PI / 2).toFloat()
            outLevel = cos(part * PI / 2).toFloat()
            applyVolume()
            delay(FADE_STEP_MS)
        }
        if (tail === leaving) endTail()
    }

    private fun endTail() {
        val leaving = tail ?: return
        tail = null
        tailFade?.cancel()
        tailFade = null
        inLevel = 1f
        outLevel = 0f
        applyVolume()
        retire(leaving.player)
    }

    /** A song was removed, or its names or cover changed: if it was loaded to come next, it's looked up again. */
    fun onSongChanged(id: Long) {
        if (incoming?.song?.telegramMessageId != id && loadingId != id) return
        dropIncoming()
        update()
    }

    private fun dropIncoming() {
        loading?.cancel()
        loading = null
        loadingId = null
        val dropped = incoming ?: return
        incoming = null
        retire(dropped.voice.player)
        // Already playing by the same link: it still has to fetch.
        if (host.player.currentMediaItem?.localConfiguration?.uri != dropped.uri) SabrSessions.leave(dropped.uri)
        // A Telegram file it began to fetch isn't wanted any more, unless it's the song now chosen.
        val song = dropped.song
        if (song.isTelegramSong && !song.isExplicitDownload && song.localFilePath == null && song.telegramFileId != 0) scope.launch {
            delay(DROP_SETTLE_MS)
            val id = song.telegramMessageId
            if (queue.currentSongId() == id || host.player.currentMediaItem?.mediaId == id.toString() || incoming?.song?.telegramMessageId == id || loadingId == id) return@launch
            withContext(Dispatchers.IO) {
                // It may have come whole already: then it's noted as cached, so the cache limit counts it.
                withTimeoutOrNull(NOTE_CACHED_MS) { app.musicRepository.markStreamedFileCached(song) }
                app.musicRepository.cancelStreamingDownload(song.telegramFileId)
            }
        }
    }

    // Players on their way out.
    private val retired = mutableListOf<ExoPlayer>()

    /** Silences [old] now and frees it a moment later: freeing a player that hasn't stopped yet holds up the screen. */
    private fun retire(old: ExoPlayer) {
        old.volume = 0f
        old.stop()
        retired += old
        scope.launch {
            delay(RETIRE_MS)
            if (retired.remove(old)) old.release()
        }
    }

    // ---------- skipping ----------

    /** Moved within the song by hand: the old song isn't heard past that. */
    fun onSeek() = endTail()

    /**
     * Fades the song out, then pauses it, for a change to another one; false when that's to be done
     * at once instead. The next song waits for it with [awaitFadeOut] and comes in the same way.
     */
    fun fadeOutToChange(): Boolean {
        if (skipOut != null) return true
        val player = host.player
        if (!settings.enabled || !settings.onSkip || !player.isPlaying || app.audioOutput.bitPerfectInUse()) return false
        skipIn?.cancel()
        skipIn = null
        val play = player.currentMediaItem.playId()
        val job = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            ramp(0f)
            // Something else began to play meanwhile: that isn't the song to stop.
            if (host.player.currentMediaItem.playId() == play) host.player.pause()
        }
        skipOut = job
        job.invokeOnCompletion {
            if (skipOut === job) skipOut = null
            // A song that began before the fade was over still comes in.
            scope.launch { update() }
        }
        dropIncoming()
        wake?.cancel()
        wake = null
        job.start()
        return true
    }

    suspend fun awaitFadeOut() { skipOut?.join() }

    private suspend fun ramp(to: Float) {
        val from = skipLevel
        val steps = (SKIP_FADE_MS / SKIP_STEP_MS).toInt()
        for (step in 1..steps) {
            skipLevel = from + (to - from) * step / steps
            applyVolume()
            delay(SKIP_STEP_MS)
        }
    }

    // ---------- volume ----------

    /** The sleep timer's own fade, on top of whatever else is fading. */
    fun setSleepLevel(level: Float) {
        sleepLevel = level
        applyVolume()
    }

    private fun applyVolume() {
        val shared = sleepLevel * skipLevel
        host.player.volume = shared * inLevel
        tail?.player?.volume = shared * outLevel
    }

    fun close() {
        wake?.cancel()
        dropIncoming()
        tailFade?.cancel()
        endTail()
        retired.forEach { it.release() }
        retired.clear()
    }

    private companion object {
        const val TAG = "Crossfade"
        /** The next song starts loading this long before it's needed. */
        const val LOAD_AHEAD_MS = 12_000L
        const val SEEK_BACK_MS = 2_000L
        /** Anything shorter isn't worth an overlap. */
        const val SHORTEST_MS = 800L
        const val SHORTEST_SONG_MS = 30_000L
        const val LOADED_SLACK_MS = 300L
        const val ESTIMATE_SLACK_MS = 3_000L
        const val FADE_STEP_MS = 50L
        const val SKIP_FADE_MS = 240L
        const val SKIP_STEP_MS = 20L
        const val DROP_SETTLE_MS = 3_000L
        const val NOTE_CACHED_MS = 1_000L
        const val RETIRE_MS = 1_000L

        /** One play of one song; a better copy switching in keeps it. */
        fun MediaItem?.playId(): String? = this?.mediaMetadata?.extras?.getString(EXTRA_PLAYBACK_INSTANCE) ?: this?.mediaId

        /** Songs of one album. Files often carry a channel or a site as their album, and many artists have
         * a "Greatest Hits": neither makes two songs belong together. */
        fun sameAlbum(a: SongEntity?, b: SongEntity?): Boolean {
            val album = a?.album?.trim()?.takeIf { it.isNotEmpty() && !it.equals("Unknown Album", ignoreCase = true) } ?: return false
            if (b == null || !album.equals(b.album?.trim(), ignoreCase = true)) return false
            if (LINK_TAGS.any { album.contains(it, ignoreCase = true) }) return false
            return LibraryAlbumMatcher.sameArtist(a.artist, b.artist) || a.albumArtUrl != null && a.albumArtUrl == b.albumArtUrl
        }

        val LINK_TAGS = listOf("@", "t.me/", "http", "www.", ".com")
    }
}
