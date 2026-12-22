package com.abn3li.telemusic.ui.library

import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.browse.googleArtworkAtSize
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtwork
import com.abn3li.telemusic.data.local.listArtwork
import com.abn3li.telemusic.repository.SortField
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/**
 * What the Library's pages last read from the phone. A page is read just before it opens (the
 * prepare functions) and starts from that, so its first frame already has its songs, cover and
 * colour; coming back to one starts from what it showed.
 */
internal object PageCache {
    private val kept = LruCache<String, Any>(24)

    @Suppress("UNCHECKED_CAST")
    fun <T : Any> get(key: String): T? = kept.get(key) as T?
    fun put(key: String, value: Any) { kept.put(key, value) }
    fun clear() = kept.evictAll()

    fun albumKey(album: String) = "album:$album"
    fun artistKey(artist: String) = "artist:$artist"
    fun playlistKey(id: Long) = "playlist:$id"
    fun playlistRowKey(id: Long) = "playlist_row:$id"
    fun smartKey(kind: SmartPlaylistKind) = "smart:${kind.name}"

    fun albumSongs(app: TgMusicApp, album: String) = app.musicRepository.observeSongsByAlbum(album, SortField.TITLE, true, trackOrder = true)
    fun artistSongs(app: TgMusicApp, artist: String) = app.musicRepository.observeSongsByArtist(artist, SortField.TITLE, true)
    // In a list, so a row read and not there differs from one not read yet.
    fun playlistRow(app: TgMusicApp, id: Long) = app.musicRepository.observePlaylistById(id).map { listOf(it) }
    fun smartSongs(app: TgMusicApp, kind: SmartPlaylistKind) = when (kind) {
        SmartPlaylistKind.LIKED -> app.musicRepository.observeFavorites(SortField.TITLE, true)
        SmartPlaylistKind.TELEGRAM -> app.musicRepository.observeTelegramSongs(SortField.TITLE, true)
        SmartPlaylistKind.DOWNLOADED -> app.musicRepository.observeDownloadedSongs(SortField.TITLE, true)
    }

    suspend fun prepareAlbum(app: TgMusicApp, album: String) {
        val songs = albumSongs(app, album).first()
        put(albumKey(album), songs)
        warmCover(app, songs, albumCover(songs))
    }

    suspend fun prepareArtist(app: TgMusicApp, artist: String) {
        val songs = artistSongs(app, artist).first()
        put(artistKey(artist), songs)
        val photo = AccountLibrary.knownPhoto(app, artist)
        if (photo.isNullOrEmpty()) warmCover(app, songs, songs.firstNotNullOfOrNull { it.displayArtwork })
        else ArtworkTints.warm(app, photo, googleArtworkAtSize(photo, 120))
    }

    suspend fun preparePlaylist(app: TgMusicApp, id: Long) {
        val row = playlistRow(app, id).first()
        val songs = app.musicRepository.observeSongsInPlaylist(id).first()
        put(playlistRowKey(id), row)
        put(playlistKey(id), songs)
        ArtworkTints.of(app, playlistCovers(row.firstOrNull(), songs))
    }

    /** A YouTube page's colour, from the tile it's opened from (already on the phone). */
    suspend fun prepareYouTube(app: TgMusicApp, browseId: String, title: String) {
        val tile = ArtworkTints.hintFor(browseId.startsWith("UC"), title) ?: return
        ArtworkTints.of(app, tile.firstOrNull { "googleusercontent.com" in it }?.let(::listOf) ?: tile)
    }

    suspend fun prepareSmart(app: TgMusicApp, kind: SmartPlaylistKind) {
        val songs = smartSongs(app, kind).first()
        put(smartKey(kind), songs)
        // Liked Songs' cover also comes from the YouTube likes: the page keeps its own last one.
        if (kind != SmartPlaylistKind.LIKED) ArtworkTints.of(app, autoPlaylistCovers(songs))
    }

    /** The page's colour from the song row's small copy of [cover], already on the phone. */
    private suspend fun warmCover(app: TgMusicApp, songs: List<SongEntity>, cover: String?) {
        if (cover != null) ArtworkTints.warm(app, cover, songs.firstOrNull { it.displayArtwork == cover }?.listArtwork)
    }
}

/** An album's cover, the same one its tile shows whatever order its songs are in. */
internal fun albumCover(songs: List<SongEntity>): String? =
    songs.mapNotNull { song -> song.albumArtUrl?.takeIf { it.isNotBlank() } }.minOrNull() ?: songs.firstNotNullOfOrNull { it.displayArtwork }

/** [flow]'s latest value, starting from what was last read for [key]; null until there is one.
 * [keep] false: neither started from nor kept (an album in another order). */
@Composable
internal fun <T : Any> keptState(key: String, flow: Flow<T>, keep: Boolean = true): State<T?> =
    produceState(if (keep) PageCache.get<T>(key) else null, flow) {
        flow.collect {
            if (keep) PageCache.put(key, it)
            value = it
        }
    }
