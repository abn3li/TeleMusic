package com.abn3li.telemusic.ui.library

import android.content.Context
import androidx.core.content.edit
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.BrowseTrack
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The signed-in YouTube account's liked songs, kept on the phone so Liked Songs shows them at once
 * and the Library can count them. Refreshed from YouTube when the Library or Liked Songs opens,
 * at most once a minute; nothing runs in the background.
 */
object YouTubeLikes {
    private const val PREFS = "youtube_likes"
    private const val FIELD = '\u001F'
    private const val LINE = '\u001E'
    private const val REFRESH_GAP_MS = 60_000L

    private var loaded = false
    private var lastRefresh = 0L
    private val refreshing = Mutex()
    private val _tracks = MutableStateFlow<List<BrowseTrack>>(emptyList())

    fun tracks(context: Context): StateFlow<List<BrowseTrack>> { load(context); return _tracks }

    /** Reads the account's likes again (signed in only); quietly keeps the saved list on failure. */
    suspend fun refresh(app: TgMusicApp) {
        load(app)
        if (!app.youtubeAccount.state.value.signedIn) { set(app, emptyList()); return }
        if (System.currentTimeMillis() - lastRefresh < REFRESH_GAP_MS) return
        refreshing.withLock {
            if (System.currentTimeMillis() - lastRefresh < REFRESH_GAP_MS) return
            val page = runCatching { app.discoveryRepository.browse("VLLM", null) }.getOrNull() ?: return
            // A page that couldn't be read comes back with nothing at all, not even its header.
            if (page.tracks.isEmpty() && page.header == null) return
            val fresh = page.tracks
            lastRefresh = System.currentTimeMillis()
            if (fresh != _tracks.value) set(app, fresh)
        }
    }

    private fun set(context: Context, tracks: List<BrowseTrack>) {
        _tracks.value = tracks
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("tracks", tracks.joinToString(LINE.toString()) {
                listOf(it.videoId, it.title, it.artist, it.thumbnailUrl.orEmpty(), it.durationSeconds.toString()).joinToString(FIELD.toString())
            })
        }
    }

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("tracks", "").orEmpty()
            _tracks.value = raw.split(LINE).filter { it.isNotBlank() }.mapNotNull { line ->
                val f = line.split(FIELD)
                if (f.size < 3) null else BrowseTrack(f[0], f[1], f[2], f.getOrNull(3)?.ifBlank { null }, f.getOrNull(4)?.toIntOrNull() ?: 0)
            }
            loaded = true
        }
    }
}
