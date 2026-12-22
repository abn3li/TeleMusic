package com.abn3li.telemusic.ui.library

import android.content.Context
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** An artist the user follows: from the Library's own artist page ([youtubeId] null) or a
 * YouTube Music artist page (its channel id and photo, for artists with no songs kept). */
data class FollowedArtist(val name: String, val youtubeId: String?, val photoUrl: String?)

/** An album the user added: from the Library's own album page ([youtubeId] null until found) or
 * a YouTube Music album page. */
data class SavedAlbum(val title: String, val artist: String?, val youtubeId: String?, val coverUrl: String?)

/**
 * The artists followed and albums saved, kept on the phone (not on any account), so Telegram,
 * YouTube and imported songs' artists all work the same way. Only these show in the Library;
 * every song's artist and album stay reachable from the Songs list.
 */
object LibraryFollows {
    private const val PREFS = "library_follows"
    private const val KEY_ARTISTS = "artists"
    private const val KEY_ALBUMS = "albums"
    private const val KEY_SAVED_ALBUMS = "saved_albums"
    private const val FIELD = '\u001F'
    private const val LINE = '\u001E'

    private var loaded = false
    private val _artists = MutableStateFlow<List<FollowedArtist>>(emptyList())
    private val _albums = MutableStateFlow<List<SavedAlbum>>(emptyList())

    fun artists(context: Context): StateFlow<List<FollowedArtist>> { load(context); return _artists }
    fun albums(context: Context): StateFlow<List<SavedAlbum>> { load(context); return _albums }

    fun isFollowed(context: Context, name: String): Boolean = artists(context).value.any { it.name.equals(name, true) }

    /** Whether the phone has a working internet connection right now. */
    fun isOnline(context: Context): Boolean {
        if (com.abn3li.telemusic.data.settings.OfflineMode.on) return false
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /** Follows [name], or stops following it. A YouTube id and photo fill in when known. */
    fun toggleFollow(context: Context, name: String, youtubeId: String? = null, photoUrl: String? = null) {
        load(context)
        val current = _artists.value
        _artists.value = if (current.any { it.name.equals(name, true) }) current.filterNot { it.name.equals(name, true) }
        else listOf(FollowedArtist(name, youtubeId, photoUrl)) + current
        save(context)
    }

    /** Follows [name] or stops, whatever it was before. */
    fun setFollowed(context: Context, name: String, follow: Boolean, youtubeId: String? = null, photoUrl: String? = null) {
        if (isFollowed(context, name) != follow) toggleFollow(context, name, youtubeId, photoUrl)
    }

    /** Remembers the YouTube Music page found for a followed artist, so it opens directly next time,
     * and the profile photo, in place of any picture kept until now. */
    fun setYouTubeId(context: Context, name: String, youtubeId: String, photoUrl: String?) {
        load(context)
        _artists.value = _artists.value.map {
            if (it.name.equals(name, true)) it.copy(youtubeId = youtubeId, photoUrl = photoUrl ?: it.photoUrl) else it
        }
        save(context)
    }

    /** Adds [album] to the Library or takes it off. Its artist, YouTube page and cover fill in when known. */
    fun setSaved(context: Context, album: String, saved: Boolean, artist: String? = null, youtubeId: String? = null, coverUrl: String? = null) {
        load(context)
        val old = _albums.value.firstOrNull { it.title.equals(album, true) }
        val current = _albums.value.filterNot { it.title.equals(album, true) }
        _albums.value = if (saved) listOf(SavedAlbum(album, artist ?: old?.artist, youtubeId ?: old?.youtubeId, coverUrl ?: old?.coverUrl)) + current else current
        save(context)
    }

    /** Remembers the YouTube Music page found for a saved album. */
    fun setAlbumYouTubeId(context: Context, album: String, youtubeId: String, coverUrl: String?) {
        load(context)
        _albums.value = _albums.value.map {
            if (it.title.equals(album, true)) it.copy(youtubeId = youtubeId, coverUrl = it.coverUrl ?: coverUrl) else it
        }
        save(context)
    }

    /** When each song was liked (song id to time), so Liked Songs lists the newest like first.
     * Likes from before this was kept have no time. */
    fun likeTime(context: Context, songId: Long): Long? =
        context.applicationContext.getSharedPreferences(LIKES_PREFS, Context.MODE_PRIVATE).getLong(songId.toString(), -1L).takeIf { it > 0 }

    fun setLiked(context: Context, songId: Long, liked: Boolean) {
        context.applicationContext.getSharedPreferences(LIKES_PREFS, Context.MODE_PRIVATE).edit {
            if (liked) putLong(songId.toString(), System.currentTimeMillis()) else remove(songId.toString())
        }
    }

    /** Forgets everyone followed, every saved album and the times of likes, on this phone only. */
    fun clear(context: Context) {
        load(context)
        _artists.value = emptyList()
        _albums.value = emptyList()
        save(context)
        context.applicationContext.getSharedPreferences(LIKES_PREFS, Context.MODE_PRIVATE).edit { clear() }
    }

    private const val LIKES_PREFS = "like_times"

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _artists.value = prefs.getString(KEY_ARTISTS, "").orEmpty().split(LINE).filter { it.isNotBlank() }.map { line ->
                val f = line.split(FIELD)
                FollowedArtist(f[0], f.getOrNull(1)?.ifBlank { null }, f.getOrNull(2)?.ifBlank { null })
            }
            _albums.value = prefs.getString(KEY_SAVED_ALBUMS, null)?.split(LINE)?.filter { it.isNotBlank() }?.map { line ->
                val f = line.split(FIELD)
                SavedAlbum(f[0], f.getOrNull(1)?.ifBlank { null }, f.getOrNull(2)?.ifBlank { null }, f.getOrNull(3)?.ifBlank { null })
            } ?: prefs.getString(KEY_ALBUMS, "").orEmpty().split(LINE).filter { it.isNotBlank() }.map { SavedAlbum(it, null, null, null) }
            loaded = true
        }
    }

    private fun save(context: Context) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString(KEY_ARTISTS, _artists.value.joinToString(LINE.toString()) { "${it.name}$FIELD${it.youtubeId.orEmpty()}$FIELD${it.photoUrl.orEmpty()}" })
            putString(KEY_SAVED_ALBUMS, _albums.value.joinToString(LINE.toString()) {
                "${it.title}$FIELD${it.artist.orEmpty()}$FIELD${it.youtubeId.orEmpty()}$FIELD${it.coverUrl.orEmpty()}"
            })
        }
    }
}
