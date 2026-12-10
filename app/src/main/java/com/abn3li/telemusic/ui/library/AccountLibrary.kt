package com.abn3li.telemusic.ui.library

import android.content.Context
import androidx.core.content.edit
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.BrowseCollection
import com.abn3li.telemusic.data.browse.BrowseKind
import com.abn3li.telemusic.data.browse.FULL_ARTWORK_SIZE
import com.abn3li.telemusic.data.browse.SearchFilter
import com.abn3li.telemusic.data.browse.googleArtworkAtSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The albums saved and artists subscribed in the signed-in YouTube Music account, kept on the
 * phone so the Library shows them at once (and without internet). Refreshed when the Library opens,
 * at most once a minute. Adding or following in the app sends the same change to the account.
 */
object AccountLibrary {
    private const val PREFS = "account_library"
    private const val FIELD = '\u001F'
    private const val LINE = '\u001E'
    private const val REFRESH_GAP_MS = 60_000L
    private const val ALBUMS_BROWSE_ID = "FEmusic_liked_albums"
    private const val ARTISTS_BROWSE_ID = "FEmusic_library_corpus_artists"
    private const val SEND_GAP_MS = 400L
    private const val PHOTOS = "artist_photos"
    private const val PHOTO_WAIT_MS = 2_500L

    private var loaded = false
    private var lastRefresh = 0L
    private val refreshing = Mutex()
    private val _albums = MutableStateFlow<List<BrowseCollection>>(emptyList())
    private val _artists = MutableStateFlow<List<BrowseCollection>>(emptyList())

    fun albums(context: Context): StateFlow<List<BrowseCollection>> { load(context); return _albums }
    fun artists(context: Context): StateFlow<List<BrowseCollection>> { load(context); return _artists }

    fun hasArtist(context: Context, name: String, channelId: String?): Boolean =
        artists(context).value.any { it.title.equals(name, true) || (channelId != null && it.browseId == channelId) }

    fun hasAlbum(context: Context, title: String, browseId: String?): Boolean =
        albums(context).value.any { it.title.equals(title, true) || (browseId != null && it.browseId == browseId) }

    suspend fun refresh(app: TgMusicApp, force: Boolean = false) {
        load(app)
        if (!app.youtubeAccount.state.value.signedIn) { set(app, emptyList(), emptyList()); return }
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (!force && System.currentTimeMillis() - lastRefresh < REFRESH_GAP_MS) return
        refreshing.withLock {
            if (!force && System.currentTimeMillis() - lastRefresh < REFRESH_GAP_MS) return
            val albums = app.discoveryRepository.accountLibrary(ALBUMS_BROWSE_ID, BrowseKind.ALBUM)
            val artists = app.discoveryRepository.accountLibrary(ARTISTS_BROWSE_ID, BrowseKind.ARTIST)
            lastRefresh = System.currentTimeMillis()
            set(app, albums ?: _albums.value, artists ?: _artists.value)
        }
        // Once, after the account has been read: albums and artists added in the app before it
        // was linked to YouTube are sent to the account too.
        if (!prefs.getBoolean("sent_earlier", false)) {
            prefs.edit { putBoolean("sent_earlier", true) }
            sendEarlier(app)
        }
        // Whatever waited for internet goes now.
        drain(app)
    }

    /** One change waiting to reach the account: an artist (follow on or off) or an album (saved
     * or not), with what's known of its YouTube page. Kept on the phone until it's done. */
    private data class Change(val artist: Boolean, val name: String, val other: String?, val pageId: String?,
        val playlistId: String?, val on: Boolean, val tries: Int = 0)

    private val pending = ArrayList<Change>()
    private val draining = Mutex()

    /** Sends a Follow or Unfollow to the account (signed in only). Without internet it waits and
     * goes the next time the Library opens. */
    fun sendArtist(app: TgMusicApp, name: String, channelId: String?, follow: Boolean) =
        enqueue(app, Change(true, name, null, channelId?.takeIf { it.startsWith("UC") }, null, follow))

    /** An artist's one picture everywhere in the app: the profile photo, from the account or as
     * looked up when followed. */
    fun photoOf(artist: FollowedArtist, accountArtists: List<BrowseCollection>): String? =
        (accountArtists.firstOrNull { it.browseId == artist.youtubeId } ?: accountArtists.firstOrNull { it.title.equals(artist.name, true) })
            ?.thumbnailUrl ?: artist.photoUrl

    /** The profile photo of [name] if it's known already; empty when YouTube has no such artist, null
     * when it was never looked up. */
    fun knownPhoto(context: Context, name: String): String? {
        val account = artists(context).value.firstOrNull { it.title.equals(name, true) }?.thumbnailUrl
        val photo = account ?: context.applicationContext.getSharedPreferences(PHOTOS, Context.MODE_PRIVATE).getString(name.lowercase(), null)
        return googleArtworkAtSize(photo, FULL_ARTWORK_SIZE) ?: photo
    }

    /** Looks [name]'s profile photo up and keeps it. Empty when there's none, without internet, or
     * when the answer takes too long (it's kept for the next time). */
    suspend fun lookUpPhoto(app: TgMusicApp, name: String): String {
        if (!LibraryFollows.isOnline(app)) return ""
        val looking = app.workScope.async(Dispatchers.IO) {
            val found = app.discoveryRepository.searchCollections(name, SearchFilter.ARTISTS)
            // Nothing at all can be a failed search: asked again next time.
            if (found.isNotEmpty()) app.getSharedPreferences(PHOTOS, Context.MODE_PRIVATE).edit {
                putString(name.lowercase(), found.firstOrNull { it.title.equals(name, true) }?.thumbnailUrl.orEmpty())
            }
        }
        withTimeoutOrNull(PHOTO_WAIT_MS) { looking.await() } ?: return ""
        return knownPhoto(app, name).orEmpty()
    }

    /** Looks up the profile photo of an artist just followed, signed in or not. */
    fun findPhoto(app: TgMusicApp, name: String, channelId: String?) {
        if (!LibraryFollows.isOnline(app)) return
        app.workScope.launch(Dispatchers.IO) {
            val found = findArtist(app, name, channelId) ?: return@launch
            LibraryFollows.setYouTubeId(app, name, found.browseId, found.thumbnailUrl)
        }
    }

    /** Sends an Add to Library or Remove to the account (signed in only), by the album's own playlist. */
    fun sendAlbum(app: TgMusicApp, title: String, artist: String?, browseId: String?, playlistId: String?, saved: Boolean) =
        enqueue(app, Change(false, title, artist, browseId?.takeIf { it.startsWith("MPRE") }, playlistId, saved))

    /** Several at once: queued in order, sent one at a time. */
    private fun sendMany(app: TgMusicApp, artists: List<Pair<String, String?>>, albums: List<Pair<String, String?>>) {
        if (!app.youtubeAccount.state.value.signedIn || !app.settingsStore.sync.value.albumsArtists) return
        load(app)
        synchronized(pending) {
            artists.forEach { (name, id) -> pending += Change(true, name, null, id?.takeIf { it.startsWith("UC") }, null, true) }
            albums.forEach { (title, artist) -> pending += Change(false, title, artist, null, null, true) }
        }
        savePending(app)
        app.workScope.launch(Dispatchers.IO) { drain(app) }
    }

    private fun enqueue(app: TgMusicApp, change: Change) {
        if (!app.youtubeAccount.state.value.signedIn || !app.settingsStore.sync.value.albumsArtists) return
        load(app)
        // Taken off the Library at once; a refresh brings it back only if the change never lands.
        if (!change.on) {
            if (change.artist) _artists.value = _artists.value.filterNot { it.title.equals(change.name, true) || it.browseId == change.pageId }
            else _albums.value = _albums.value.filterNot { it.title.equals(change.name, true) || it.browseId == change.pageId }
            save(app)
        }
        synchronized(pending) {
            // A newer change for the same artist or album replaces one still waiting.
            pending.removeAll { it.artist == change.artist && it.name.equals(change.name, true) }
            pending += change
        }
        savePending(app)
        app.workScope.launch(Dispatchers.IO) { drain(app) }
    }

    /** Sends what's waiting, one at a time with a short gap, while there's internet. A change
     * that fails three times, or whose artist or album isn't on YouTube, is let go. */
    private suspend fun drain(app: TgMusicApp) {
        if (!draining.tryLock()) return
        try {
            while (true) {
                if (!app.youtubeAccount.state.value.signedIn || !LibraryFollows.isOnline(app)) return
                val next = synchronized(pending) { pending.firstOrNull() } ?: return
                val done = runCatching { if (next.artist) sendArtistNow(app, next) else sendAlbumNow(app, next) }.getOrDefault(false)
                synchronized(pending) {
                    val at = pending.indexOf(next)
                    if (at >= 0) {
                        if (done || next.tries >= 2) pending.removeAt(at) else pending[at] = next.copy(tries = next.tries + 1)
                    }
                }
                savePending(app)
                if (!done) return
                kotlinx.coroutines.delay(SEND_GAP_MS)
            }
        } finally {
            draining.unlock()
        }
    }

    /** [list] without the page [id]; by name only when that page isn't in it, so another with the same name stays. */
    private fun without(list: List<BrowseCollection>, id: String, name: String): List<BrowseCollection> =
        if (list.any { it.browseId == id }) list.filterNot { it.browseId == id } else list.filterNot { it.title.equals(name, true) }

    /** True when the change is finished with (sent, or the artist isn't on YouTube). */
    private suspend fun sendArtistNow(app: TgMusicApp, c: Change): Boolean {
        val id = c.pageId ?: _artists.value.firstOrNull { it.title.equals(c.name, true) }?.browseId
            ?: findArtist(app, c.name)?.also { LibraryFollows.setYouTubeId(app, c.name, it.browseId, it.thumbnailUrl) }?.browseId
            ?: return true
        if (!app.discoveryRepository.setArtistSubscribed(id, c.on)) return false
        _artists.value = if (c.on) {
            if (_artists.value.any { it.browseId == id }) _artists.value
            else listOf(BrowseCollection(id, null, c.name, "Artist", null, BrowseKind.ARTIST)) + _artists.value
        } else without(_artists.value, id, c.name)
        save(app)
        return true
    }

    private suspend fun sendAlbumNow(app: TgMusicApp, c: Change): Boolean {
        val pageId = c.pageId ?: _albums.value.firstOrNull { isAlbum(it, c.name, c.other) }?.browseId
            ?: findAlbum(app, c.name, c.other)?.also { LibraryFollows.setAlbumYouTubeId(app, c.name, it.browseId, it.thumbnailUrl) }?.browseId
            ?: return true
        val listId = c.playlistId ?: app.discoveryRepository.albumPlaylistId(pageId) ?: return false
        if (!app.discoveryRepository.setAlbumSaved(listId, c.on)) return false
        _albums.value = if (c.on) {
            if (_albums.value.any { it.browseId == pageId }) _albums.value
            else listOf(BrowseCollection(pageId, null, c.name, listOfNotNull("Album", c.other).joinToString(" • "), null, BrowseKind.ALBUM)) + _albums.value
        } else without(_albums.value, pageId, c.name)
        save(app)
        return true
    }

    /** Followed artists and added albums from the app that the account doesn't have yet. */
    fun notOnYouTube(context: Context): Pair<List<FollowedArtist>, List<SavedAlbum>> =
        LibraryFollows.artists(context).value.filterNot { hasArtist(context, it.name, it.youtubeId) } to
            LibraryFollows.albums(context).value.filterNot { hasAlbum(context, it.title, it.youtubeId) }

    /** Sends every one of [notOnYouTube] to the account, one at a time. */
    fun sendEarlier(app: TgMusicApp) {
        val (artists, albums) = notOnYouTube(app)
        sendMany(app, artists.map { it.name to it.youtubeId }, albums.map { it.title to it.artist })
    }

    // Only an exact name match: a near one could subscribe to the wrong artist.
    suspend fun findArtist(app: TgMusicApp, name: String, channelId: String? = null): BrowseCollection? {
        val found = app.discoveryRepository.searchCollections(name, SearchFilter.ARTISTS)
        return if (channelId != null) found.firstOrNull { it.browseId == channelId } else found.firstOrNull { it.title.equals(name, true) }
    }

    suspend fun findAlbum(app: TgMusicApp, title: String, artist: String?): BrowseCollection? =
        app.discoveryRepository.searchCollections(listOfNotNull(title, artist).joinToString(" "), SearchFilter.ALBUMS)
            .firstOrNull { isAlbum(it, title, artist) }

    /** The same title by the same artist: many albums share a title ("Greatest Hits"). With several
     * artists, one of them is enough. */
    private fun isAlbum(album: BrowseCollection, title: String, artist: String?): Boolean {
        if (!album.title.equals(title, true)) return false
        if (artist.isNullOrBlank()) return true
        val by = album.subtitle.orEmpty()
        return by.contains(artist.trim(), true) ||
            artist.split(",", "&", ";", " feat. ", " ft. ").map { it.trim() }.any { it.length > 1 && by.contains(it, true) }
    }

    private fun savePending(context: Context) {
        val text = synchronized(pending) {
            pending.joinToString(LINE.toString()) {
                listOf(if (it.artist) "A" else "L", it.name, it.other.orEmpty(), it.pageId.orEmpty(), it.playlistId.orEmpty(),
                    if (it.on) "1" else "0", it.tries.toString()).joinToString(FIELD.toString())
            }
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit { putString("pending", text) }
    }

    private fun set(context: Context, albums: List<BrowseCollection>, artists: List<BrowseCollection>) {
        if (albums == _albums.value && artists == _artists.value) return
        _albums.value = albums
        _artists.value = artists
        save(context)
    }

    private fun save(context: Context) {
        fun encode(list: List<BrowseCollection>) = list.joinToString(LINE.toString()) {
            listOf(it.browseId, it.title, it.subtitle.orEmpty(), it.thumbnailUrl.orEmpty()).joinToString(FIELD.toString())
        }
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit {
            putString("albums", encode(_albums.value))
            putString("artists", encode(_artists.value))
        }
    }

    private fun load(context: Context) {
        if (loaded) return
        synchronized(this) {
            if (loaded) return
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            fun decode(key: String, kind: BrowseKind) = prefs.getString(key, "").orEmpty().split(LINE).filter { it.isNotBlank() }.mapNotNull { line ->
                val f = line.split(FIELD)
                if (f.size < 2) null else BrowseCollection(f[0], null, f[1], f.getOrNull(2)?.ifBlank { null }, f.getOrNull(3)?.ifBlank { null }, kind)
            }
            _albums.value = decode("albums", BrowseKind.ALBUM)
            _artists.value = decode("artists", BrowseKind.ARTIST)
            synchronized(pending) {
                pending.clear()
                prefs.getString("pending", "").orEmpty().split(LINE).filter { it.isNotBlank() }.forEach { line ->
                    val f = line.split(FIELD)
                    if (f.size >= 7) pending += Change(f[0] == "A", f[1], f[2].ifBlank { null }, f[3].ifBlank { null },
                        f[4].ifBlank { null }, f[5] == "1", f[6].toIntOrNull() ?: 0)
                }
            }
            loaded = true
        }
    }
}
