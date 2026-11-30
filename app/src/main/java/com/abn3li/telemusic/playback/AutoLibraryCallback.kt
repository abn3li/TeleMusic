package com.abn3li.telemusic.playback

import android.net.Uri
import android.util.Base64
import android.util.Log
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.displayArtworkUri
import com.abn3li.telemusic.repository.DiscoveryRepository
import com.abn3li.telemusic.repository.MusicRepository
import com.abn3li.telemusic.repository.SortField
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ROOT = "root"
private const val RECENTLY_PLAYED = "recently_played"
private const val LIKED_SONGS = "liked_songs"
private const val PLAYLISTS = "playlists"
private const val ALBUMS = "albums"
private const val ARTISTS = "artists"
private const val ALL_TRACKS = "all_tracks"
private const val PLAYLIST_PREFIX = "playlist:"
private const val ALBUM_PREFIX = "album:"
private const val ARTIST_PREFIX = "artist:"
private const val MAX_REMEMBERED_SONG_LISTS = 4
private val NotLetters = Regex("""[^\p{L}\p{N}]+""")

/** Lowercased, punctuation gone, and Arabic letter forms that speech writes either way made one
 * (أ إ آ to ا, ة to ه, ى to ي), so a spoken name matches the one saved. */
private fun normalizeSpoken(text: String?): String = text.orEmpty().lowercase()
    .replace('أ', 'ا').replace('إ', 'ا').replace('آ', 'ا').replace('ة', 'ه').replace('ى', 'ي')
    .replace(NotLetters, " ").trim()

// What a spoken request for the liked songs may say, in English and Arabic.
private val LikedNames = setOf("liked songs", "liked", "my likes", "favorites", "favourites", "my favorites", "likes",
    "الاغاني المفضله", "المفضله", "الاغاني المفضلة", "المفضلة", "اللايكات", "الاعجابات", "اغاني المفضله").map(::normalizeSpoken).toSet()

/**
 * Android Auto/Automotive's browse tree - mirrors the phone app's own Library tabs (Playlists,
 * Tracks, Albums, Artists) rather than inventing a separate car-only structure, so anything found
 * here matches what's already on the phone. [MediaLibraryService.MediaLibrarySession.Callback]
 * answers "what's browsable from here" (onGetLibraryRoot/onGetChildren/onGetItem); the base
 * [MediaSession.Callback.onAddMediaItems] (also overridden here) answers "the user tapped a
 * playable leaf - turn its bare id into something actually playable," reusing the exact same
 * [MusicRepository.resolvePlaybackUri] MusicService's own next/previous handling uses, so a song
 * played from the car resolves identically to one played from the phone.
 *
 * A song leaf's mediaId is always just its plain [SongEntity.telegramMessageId] - the same id
 * used everywhere else in the app - so onAddMediaItems needs no special parsing for the common
 * case. Playlist/album/artist folder ids carry a Base64-encoded name/id after their prefix since
 * names can contain characters that don't belong in an id string.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class AutoLibraryCallback(
    private val repository: MusicRepository,
    private val playbackQueue: PlaybackQueue,
    private val serviceScope: CoroutineScope,
    private val discovery: () -> DiscoveryRepository
) : MediaLibraryService.MediaLibrarySession.Callback {

    // The song lists the car showed most recently, newest last. A song tapped in the car queues
    // up the list it was tapped from, so Next/Previous work there like they do on the phone.
    // Only touched on the main thread (every callback here runs in serviceScope).
    private val recentSongLists = ArrayDeque<List<Long>>()

    override fun onGetLibraryRoot(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> =
        immediateResult(LibraryResult.ofItem(folderItem(ROOT, "TeleMusic", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED), params))

    override fun onGetItem(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> = future {
        val songId = mediaId.toLongOrNull() ?: return@future LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_BAD_VALUE)
        val song = repository.getSongById(songId) ?: return@future LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_BAD_VALUE)
        LibraryResult.ofItem(song.toMediaItem(), null)
    }

    override fun onGetChildren(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val children: List<MediaItem> = when {
            parentId == ROOT -> listOf(
                folderItem(RECENTLY_PLAYED, "Recently Played", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                folderItem(LIKED_SONGS, "Liked Songs", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED),
                folderItem(PLAYLISTS, "Playlists", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
                folderItem(ALBUMS, "Albums", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
                folderItem(ARTISTS, "Artists", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
                folderItem(ALL_TRACKS, "All Tracks", mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            )
            parentId == RECENTLY_PLAYED -> repository.getRecentlyPlayed().map { it.toMediaItem() }
            parentId == LIKED_SONGS -> firstSnapshot(repository.observeFavorites(SortField.TITLE, true)).map { it.toMediaItem() }
            parentId == ALL_TRACKS -> firstSnapshot(repository.observeLibrary(SortField.TITLE, true)).map { it.toMediaItem() }
            parentId == PLAYLISTS -> firstSnapshot(repository.observePlaylistSummaries()).map { summary ->
                folderItem(
                    PLAYLIST_PREFIX + summary.id,
                    summary.name,
                    artUri = summary.artworkUrl?.let(Uri::parse),
                    mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST
                )
            }
            parentId == ALBUMS -> firstSnapshot(repository.observeAlbums()).map { summary ->
                folderItem(
                    ALBUM_PREFIX + encode(summary.album),
                    summary.album,
                    subtitle = summary.artist,
                    artUri = summary.albumArtUrl?.let(Uri::parse),
                    mediaType = MediaMetadata.MEDIA_TYPE_ALBUM
                )
            }
            parentId == ARTISTS -> firstSnapshot(repository.observeArtists()).map { summary ->
                folderItem(
                    ARTIST_PREFIX + encode(summary.artist),
                    summary.artist,
                    artUri = summary.albumArtUrl?.let(Uri::parse),
                    mediaType = MediaMetadata.MEDIA_TYPE_ARTIST
                )
            }
            parentId.startsWith(PLAYLIST_PREFIX) -> {
                val playlistId = parentId.removePrefix(PLAYLIST_PREFIX).toLongOrNull()
                    ?: return@future LibraryResult.ofItemList(ImmutableList.of(), params)
                firstSnapshot(repository.observeSongsInPlaylist(playlistId)).map { it.toMediaItem() }
            }
            parentId.startsWith(ALBUM_PREFIX) -> {
                val album = decode(parentId.removePrefix(ALBUM_PREFIX))
                firstSnapshot(repository.observeSongsByAlbum(album, SortField.TITLE, true)).map { it.toMediaItem() }
            }
            parentId.startsWith(ARTIST_PREFIX) -> {
                val artist = decode(parentId.removePrefix(ARTIST_PREFIX))
                firstSnapshot(repository.observeSongsByArtist(artist, SortField.TITLE, true)).map { it.toMediaItem() }
            }
            else -> emptyList()
        }
        rememberSongList(children.filter { it.mediaMetadata.isPlayable == true }.mapNotNull { it.mediaId.toLongOrNull() })
        LibraryResult.ofItemList(ImmutableList.copyOf(children), params)
    }

    private fun rememberSongList(ids: List<Long>) {
        if (ids.isEmpty()) return
        recentSongLists.remove(ids)
        recentSongLists.addLast(ids)
        while (recentSongLists.size > MAX_REMEMBERED_SONG_LISTS) recentSongLists.removeFirst()
    }

    /**
     * The user tapped a playable leaf in the car's UI - [mediaItems] arrives as the bare browse
     * item (mediaId only, no real URI, built by [SongEntity.toMediaItem] above), which needs
     * resolving into something the player can actually open. Also sets the shared [PlaybackQueue]
     * to the car list the song was tapped from (see [recentSongLists]), starting at that song, so
     * Next/Previous in the car move through that list and the app's queue-driven UI (MiniPlayer,
     * Now Playing) stays consistent with what the car is playing.
     *
     * Media3's framework routes EVERY controller's setMediaItem()/addMediaItems() call through
     * this same session-wide callback, not just Android Auto's - including PlaybackController
     * .playUri(), which the phone's own in-app UI uses for every single song play. An item that
     * already has a real URI (item.localConfiguration != null) is one of those - already fully
     * resolved and already correctly queued by NowPlayingViewModel - and MUST pass through
     * unchanged here. Without this check, every ordinary phone-side song change was ALSO stomping
     * the real multi-song queue down to a 1-song one via the branch below, which is exactly what
     * made Next/Previous appear to restart the same song: hasNext()/hasPrevious() both go false
     * the instant the queue only has one entry.
     */
    override fun onAddMediaItems(
        mediaSession: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: MutableList<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        if (mediaItems.all { it.localConfiguration != null }) {
            return Futures.immediateFuture(mediaItems)
        }
        val result = SettableFuture.create<List<MediaItem>>()
        // A spoken request ("play X on TeleMusic") comes as a search, with no song id.
        val spoken = mediaItems.singleOrNull()?.takeIf { it.mediaId.isEmpty() && it.localConfiguration == null }
        if (spoken != null) {
            serviceScope.launch {
                try {
                    // Nothing found: an error leaves what's playing alone (an empty list would stop it).
                    result.set(playSpoken(spoken.requestMetadata.searchQuery.orEmpty(), spoken.requestMetadata.extras))
                } catch (e: Exception) {
                    Log.w("AutoLibraryCallback", "Couldn't play the spoken request", e)
                    result.setException(e)
                }
            }
            return result
        }
        serviceScope.launch {
            // The future must always complete - left unset, the car waits on it forever.
            try {
                val resolved = mediaItems.mapNotNull { item ->
                    if (item.localConfiguration != null) return@mapNotNull item.mediaId.toLongOrNull()?.let { it to item }
                    // One song that can't be resolved (Telegram not connected yet, no network)
                    // is skipped rather than failing the whole request.
                    runCatching {
                        val songId = item.mediaId.toLongOrNull() ?: return@runCatching null
                        val song = repository.getSongById(songId) ?: return@runCatching null
                        val uri = repository.resolvePlaybackUri(song) ?: return@runCatching null
                        repository.stampLastPlayed(song)
                        song.telegramMessageId to buildPlayableItem(song, uri)
                    }.getOrNull()
                }
                if (resolved.isNotEmpty()) {
                    val ids = resolved.map { it.first }
                    val tapped = ids.first()
                    val sourceList = if (ids.size == 1) recentSongLists.lastOrNull { tapped in it } else null
                    if (sourceList != null) playbackQueue.setQueue(sourceList, sourceList.indexOf(tapped))
                    else playbackQueue.setQueue(ids, 0)
                }
                result.set(resolved.map { it.second })
            } catch (e: Exception) {
                Log.w("AutoLibraryCallback", "Couldn't resolve songs picked in the car", e)
                result.setException(e)
            }
        }
        return result
    }

    /**
     * What a spoken request plays, first found wins: Liked Songs, a playlist, an artist or an
     * album by name, songs on the phone by title or artist, then YouTube. A request with nothing
     * after "play" plays what was played last. The whole list is queued; only the first song is
     * opened now, the rest open as they come up, like a list tapped in the car.
     */
    private suspend fun playSpoken(query: String, extras: android.os.Bundle?): List<MediaItem> {
        val q = normalize(query)
        val focus = extras?.getString(android.provider.MediaStore.EXTRA_MEDIA_FOCUS)
        val ids = when {
            q.isEmpty() -> repository.getRecentlyPlayed().map { it.telegramMessageId }
                .ifEmpty { firstSnapshot(repository.observeFavorites(SortField.TITLE, true)).map { it.telegramMessageId } }
            else -> spokenList(q, focus, extras) ?: emptyList()
        }
        // Each song in turn until one opens (Telegram not connected yet, no internet for one).
        for ((index, id) in ids.withIndex().take(10)) {
            val song = repository.getSongById(id) ?: continue
            val uri = runCatching { repository.resolvePlaybackUri(song) }.getOrNull() ?: continue
            repository.stampLastPlayed(song)
            playbackQueue.setQueue(ids, index)
            return listOf(buildPlayableItem(song, uri))
        }
        throw IllegalStateException("Nothing found for \"$query\"")
    }

    private suspend fun spokenList(q: String, focus: String?, extras: android.os.Bundle?): List<Long>? {
        val wantsPlaylist = focus == android.provider.MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE
        val wantsArtist = focus == android.provider.MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE
        val wantsAlbum = focus == android.provider.MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE
        // The assistant may name the playlist, artist or album on its own besides the full phrase.
        val named = { key: String -> extras?.getString(key)?.let(::normalize)?.takeIf { it.isNotEmpty() } ?: q }

        if (q in LikedNames || (wantsPlaylist && named(android.provider.MediaStore.EXTRA_MEDIA_PLAYLIST) in LikedNames)) {
            firstSnapshot(repository.observeFavorites(SortField.TITLE, true)).map { it.telegramMessageId }.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val playlistName = named(android.provider.MediaStore.EXTRA_MEDIA_PLAYLIST)
        val playlists = firstSnapshot(repository.observePlaylistSummaries())
        (playlists.firstOrNull { normalize(it.name) == playlistName }
            ?: if (wantsPlaylist) playlists.firstOrNull { playlistName in normalize(it.name) } else null)
            ?.let { p -> firstSnapshot(repository.observeSongsInPlaylist(p.id)).map { it.telegramMessageId }.takeIf { it.isNotEmpty() }?.let { return it } }

        val artistName = named(android.provider.MediaStore.EXTRA_MEDIA_ARTIST)
        if (!wantsAlbum) firstSnapshot(repository.observeArtists()).firstOrNull { normalize(it.artist) == artistName }?.let { a ->
            firstSnapshot(repository.observeSongsByArtist(a.artist, SortField.TITLE, true)).map { it.telegramMessageId }
                .takeIf { it.isNotEmpty() }?.let { return it.shuffled() }
        }
        val albumName = named(android.provider.MediaStore.EXTRA_MEDIA_ALBUM)
        if (!wantsArtist) firstSnapshot(repository.observeAlbums()).firstOrNull { normalize(it.album) == albumName }?.let { a ->
            firstSnapshot(repository.observeSongsByAlbum(a.album, SortField.TITLE, true)).map { it.telegramMessageId }
                .takeIf { it.isNotEmpty() }?.let { return it }
        }
        if (wantsPlaylist) return null

        // Songs on the phone: an exact title first, then any title or artist containing it.
        val title = named(android.provider.MediaStore.EXTRA_MEDIA_TITLE)
        val local = localSongs(title)
        if (local.isNotEmpty()) return local.map { it.telegramMessageId }
        return youtubeSongs(q)
    }

    private suspend fun localSongs(q: String): List<SongEntity> {
        if (q.isEmpty()) return emptyList()
        val library = firstSnapshot(repository.observeLibrary(SortField.TITLE, true))
        // Off the main thread: a big library is a lot of names to compare.
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            library.mapNotNull { song ->
                val title = normalize(song.title)
                val artist = normalize(song.artist)
                if (q in title || q in artist || q in "$title $artist") song to (title == q) else null
            }.sortedByDescending { it.second }.map { it.first }
        }
    }

    private suspend fun youtubeSongs(q: String): List<Long> {
        val tracks = runCatching { discovery().searchSongs(q) }.getOrNull().orEmpty()
        return if (tracks.isEmpty()) emptyList() else repository.queueIdsForStreams(tracks.take(20))
    }

    // The car's own search: its results are kept until the next search asks for them.
    private var lastSearch: Pair<String, List<MediaItem>>? = null

    override fun onSearch(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        val result = SettableFuture.create<LibraryResult<Void>>()
        serviceScope.launch {
            val items = runCatching { searchItems(query) }.getOrElse { e ->
                Log.w("AutoLibraryCallback", "Car search failed", e); emptyList()
            }
            lastSearch = query to items
            session.notifySearchResultChanged(browser, query, items.size, params)
            result.set(LibraryResult.ofVoid())
        }
        return result
    }

    override fun onGetSearchResult(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
        val items = lastSearch?.takeIf { it.first == query }?.second ?: searchItems(query)
        val from = (page * pageSize).coerceAtMost(items.size)
        val shown = items.subList(from, (from + pageSize).coerceAtMost(items.size))
        rememberSongList(items.filter { it.mediaMetadata.isPlayable == true }.mapNotNull { it.mediaId.toLongOrNull() })
        LibraryResult.ofItemList(ImmutableList.copyOf(shown), params)
    }

    /** Playlists, artists and albums by name, then songs on the phone, then songs on YouTube. */
    private suspend fun searchItems(query: String): List<MediaItem> {
        val q = normalize(query)
        if (q.isEmpty()) return emptyList()
        val folders = buildList {
            firstSnapshot(repository.observePlaylistSummaries()).filter { q in normalize(it.name) }.forEach {
                add(folderItem(PLAYLIST_PREFIX + it.id, it.name, artUri = it.artworkUrl?.let(Uri::parse), mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST))
            }
            firstSnapshot(repository.observeArtists()).filter { q in normalize(it.artist) }.take(5).forEach {
                add(folderItem(ARTIST_PREFIX + encode(it.artist), it.artist, artUri = it.albumArtUrl?.let(Uri::parse), mediaType = MediaMetadata.MEDIA_TYPE_ARTIST))
            }
            firstSnapshot(repository.observeAlbums()).filter { q in normalize(it.album) }.take(5).forEach {
                add(folderItem(ALBUM_PREFIX + encode(it.album), it.album, subtitle = it.artist, artUri = it.albumArtUrl?.let(Uri::parse), mediaType = MediaMetadata.MEDIA_TYPE_ALBUM))
            }
        }
        val local = localSongs(q).take(30)
        val localIds = local.map { it.telegramMessageId }.toSet()
        val online = youtubeSongs(q).filter { it !in localIds }.mapNotNull { repository.getSongById(it) }
        return folders + (local + online).map { it.toMediaItem() }
    }

    private fun normalize(text: String?): String = normalizeSpoken(text)

    private fun buildPlayableItem(song: SongEntity, uri: Uri): MediaItem =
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
                    .setIsPlayable(true)
                    .setIsBrowsable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
                    .build()
            )
            .build()

    private fun SongEntity.toMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setArtworkUri(displayArtworkUri)
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setFolderType(MediaMetadata.FOLDER_TYPE_NONE)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
        return MediaItem.Builder().setMediaId(telegramMessageId.toString()).setMediaMetadata(metadata).build()
    }

    private fun folderItem(id: String, title: String, subtitle: String? = null, artUri: Uri? = null, mediaType: Int): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setArtworkUri(artUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setFolderType(MediaMetadata.FOLDER_TYPE_MIXED)
            .setMediaType(mediaType)
            .build()
        return MediaItem.Builder().setMediaId(id).setMediaMetadata(metadata).build()
    }

    private fun encode(value: String): String =
        Base64.encodeToString(value.toByteArray(Charsets.UTF_8), Base64.URL_SAFE or Base64.NO_WRAP)

    private fun decode(value: String): String =
        String(Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP), Charsets.UTF_8)

    private suspend fun <T> firstSnapshot(flow: Flow<List<T>>): List<T> = flow.first()

    private fun <V> immediateResult(value: V): ListenableFuture<V> = Futures.immediateFuture(value)

    private fun <V : Any> future(block: suspend () -> LibraryResult<V>): ListenableFuture<LibraryResult<V>> {
        val result = SettableFuture.create<LibraryResult<V>>()
        serviceScope.launch {
            // Always completes: a browse request left unanswered spins in the car forever.
            val value: LibraryResult<V> = try {
                block()
            } catch (e: Exception) {
                Log.w("AutoLibraryCallback", "Car browse request failed", e)
                LibraryResult.ofError(androidx.media3.session.SessionError.ERROR_UNKNOWN)
            }
            result.set(value)
        }
        return result
    }
}
