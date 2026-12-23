package com.abn3li.telemusic.data.local

import androidx.room.*
import kotlinx.coroutines.flow.Flow

@Dao
interface SongDao {
    @Query("UPDATE songs SET trackNumber = :track, discNumber = :disc WHERE telegramMessageId = :id AND (trackNumber IS NULL OR trackNumber != :track OR discNumber IS NULL OR discNumber != :disc)")
    suspend fun setAlbumPosition(id: Long, disc: Int, track: Int)


    @Transaction
    @Query("SELECT * FROM songs ORDER BY addedAtMillis DESC")
    fun observeAll(): Flow<List<SongEntity>>

    // Android Auto's "Recently Played" browse category - see MusicService's MediaLibrarySession
    // callback. Excludes lastPlayedAtMillis = 0 (never actually played, just added/synced).
    @Query("SELECT * FROM songs WHERE lastPlayedAtMillis > 0 ORDER BY lastPlayedAtMillis DESC LIMIT :limit")
    suspend fun getRecentlyPlayed(limit: Int = 50): List<SongEntity>

    @Query("SELECT * FROM songs WHERE telegramMessageId = :id")
    suspend fun getById(id: Long): SongEntity?

    // Telegram sync's duplicate checks: only another Telegram song counts as "already synced" -
    // a YouTube or local copy of the same song is a different source and doesn't block it.
    @Query("SELECT * FROM songs WHERE telegramFileId != 0 AND LOWER(TRIM(title)) = LOWER(TRIM(:title)) AND LOWER(TRIM(artist)) = LOWER(TRIM(:artist)) LIMIT 1")
    suspend fun findTelegramByTitleAndArtist(title: String, artist: String): SongEntity?

    /** Every Telegram song with this title and artist (any letter case) - an original and its
     * live version can share both. */
    @Query("SELECT * FROM songs WHERE telegramFileId != 0 AND youtubeVideoId IS NULL AND LOWER(TRIM(title)) = LOWER(TRIM(:title)) AND LOWER(TRIM(artist)) = LOWER(TRIM(:artist))")
    suspend fun findTelegramCopies(title: String, artist: String): List<SongEntity>

    @Query("SELECT * FROM songs WHERE telegramFileId != 0 AND LOWER(TRIM(title)) = LOWER(TRIM(:title)) AND ABS(durationSeconds - :duration) <= 2 LIMIT 1")
    suspend fun findTelegramByTitleAndDuration(title: String, duration: Int): SongEntity?

    @Transaction
    @Query("SELECT * FROM songs WHERE metadataEnriched = 0")
    suspend fun getUnenriched(): List<SongEntity>

    @Transaction
    @Query("SELECT * FROM songs WHERE albumArtUrl IS NOT NULL AND albumArtUrl != '' AND (thumbnailPath IS NULL OR thumbnailPath = '')")
    suspend fun getSongsMissingThumbnail(): List<SongEntity>

    @Query("UPDATE songs SET thumbnailPath = :path WHERE telegramMessageId = :id")
    suspend fun setThumbnailPath(id: Long, path: String)

    @Query("UPDATE songs SET sourceSizeBytes = :sizeBytes, sourceMime = :mime WHERE telegramMessageId = :id")
    suspend fun setSourceInfo(id: Long, sizeBytes: Long, mime: String?)

    @Query("UPDATE songs SET localFilePath = :path, isExplicitDownload = 1, exportedFileUri = :exportedUri, sourceSizeBytes = :sizeBytes, sourceMime = 'audio/flac' WHERE telegramMessageId = :id")
    suspend fun setFlacDownloaded(id: Long, path: String, exportedUri: String?, sizeBytes: Long): Int

    /** Library songs from YouTube with this title and artist (any letter case). */
    @Query("SELECT * FROM songs WHERE youtubeVideoId IS NOT NULL AND LOWER(TRIM(title)) = LOWER(TRIM(:title)) AND LOWER(TRIM(artist)) = LOWER(TRIM(:artist))")
    suspend fun findYoutubeByTitleAndArtist(title: String, artist: String): List<SongEntity>

    /** Gives songs whose thumbnail was marked failed ("none") another try - see
     * MusicRepository.backfillThumbnails. */
    @Query("UPDATE songs SET thumbnailPath = NULL WHERE thumbnailPath = 'none' AND albumArtUrl IS NOT NULL AND albumArtUrl != ''")
    suspend fun clearFailedThumbnails()

    // Full-size local artwork path (ThumbnailGenerator.saveFullArtwork) for embedded/Telegram-
    // provided art that has no online URL of its own - see displayArtwork's own doc for why this
    // reuses the albumArtUrl column rather than adding a new one (every artwork-display site
    // already reads that column first).
    @Query("UPDATE songs SET albumArtUrl = :path WHERE telegramMessageId = :id")
    suspend fun setAlbumArtUrl(id: Long, path: String)

    /** Every album in the library with an artist who has songs in it. */
    @Query("SELECT DISTINCT album, artist FROM songs WHERE album IS NOT NULL AND album != ''")
    suspend fun getLibraryAlbums(): List<com.abn3li.telemusic.repository.LibraryAlbumMatcher.LibraryAlbum>

    /** YouTube songs in the library with no album yet. */
    @Transaction
    @Query("SELECT * FROM songs WHERE youtubeVideoId IS NOT NULL AND isLocalImport = 0 AND telegramFileId = 0 AND (album IS NULL OR album = '')")
    suspend fun getYouTubeSongsWithoutAlbum(): List<SongEntity>

    // Fills in an album only where none is known yet, so a tag or a rename is never overwritten.
    @Query("UPDATE songs SET album = :album WHERE telegramMessageId = :id AND (album IS NULL OR album = '')")
    suspend fun setAlbumIfMissing(id: Long, album: String)

    @Transaction
    @Query("SELECT * FROM songs WHERE title LIKE '%' || :query || '%' OR artist LIKE '%' || :query || '%'")
    fun search(query: String): Flow<List<SongEntity>>

    /** The liked songs that are on YouTube. */
    @Query("SELECT youtubeVideoId FROM songs WHERE isFavorite = 1 AND youtubeVideoId IS NOT NULL AND youtubeVideoId != ''")
    suspend fun likedYouTubeIds(): List<String>

    @Transaction
    @Query("SELECT * FROM songs WHERE isFavorite = 1")
    fun observeFavorites(): Flow<List<SongEntity>>

    // Single-field updates: a whole-row update from a copy read earlier wrote that copy's stale
    // fields back - saved lyrics were erased that way every time a stream corrected a duration.
    @Query("UPDATE songs SET durationSeconds = :seconds WHERE telegramMessageId = :id")
    suspend fun setDuration(id: Long, seconds: Int)

    @Query("INSERT OR REPLACE INTO song_lyrics (songId, plain, synced) VALUES (:id, :plain, :synced)")
    suspend fun putLyrics(id: Long, plain: String?, synced: String?)

    /** Saves a song's lyrics; text too long to be lyrics (a broken file tag) isn't kept. */
    suspend fun setLyrics(id: Long, plain: String?, synced: String?) =
        putLyrics(id, plain?.takeIf { it.length <= MAX_LYRICS_CHARS }, synced?.takeIf { it.length <= MAX_LYRICS_CHARS })

    @Query("SELECT * FROM song_lyrics WHERE songId = :id")
    suspend fun lyricsFor(id: Long): SongLyricsEntity?

    /** Clear Cache: every song's saved lyrics; returns how many songs had some. */
    @Query("DELETE FROM song_lyrics")
    suspend fun clearAllLyrics(): Int

    // Only what the lyrics cache needs, not whole rows - see MusicRepository.backfillLyricsCache.
    // Paged by id ("after the last one seen"), not OFFSET: each page is a direct index jump, and
    // a song deleted meanwhile can't shift the rest and make a page skip one.
    @Query("SELECT s.telegramMessageId, s.title, s.artist, l.plain AS lyricsPlain, l.synced AS lyricsSynced FROM songs s JOIN song_lyrics l ON l.songId = s.telegramMessageId WHERE s.telegramMessageId > :afterId AND (TRIM(COALESCE(l.plain, '')) != '' OR TRIM(COALESCE(l.synced, '')) != '') ORDER BY s.telegramMessageId LIMIT :limit")
    suspend fun getLyricsToBackfill(afterId: Long, limit: Int): List<SongLyricsRow>

    @Query("UPDATE songs SET telegramFileId = :fileId WHERE telegramMessageId = :id")
    suspend fun setTelegramFileId(id: Long, fileId: Int)

    @Query("UPDATE songs SET telegramFileId = :fileId, resolvedChatId = :chatId WHERE telegramMessageId = :id")
    suspend fun setTelegramFile(id: Long, fileId: Int, chatId: Long)

    @Query("UPDATE songs SET localFilePath = :path WHERE telegramMessageId = :id")
    suspend fun setLocalFilePath(id: Long, path: String?)

    @Query("UPDATE songs SET localFilePath = :path WHERE telegramMessageId = :id AND isExplicitDownload = 0")
    suspend fun setCachedFilePath(id: Long, path: String)

    /** A finished Telegram download. [exportedUri] null keeps whatever folder copy was recorded. */
    @Query("UPDATE songs SET telegramFileId = :fileId, localFilePath = :path, isExplicitDownload = 1, exportedFileUri = COALESCE(:exportedUri, exportedFileUri) WHERE telegramMessageId = :id")
    suspend fun setDownloaded(id: Long, fileId: Int, path: String, exportedUri: String?)

    /** Delete Download on a song that stays in the library (it streams again). */
    @Query("UPDATE songs SET localFilePath = NULL, isExplicitDownload = 0, exportedFileUri = NULL WHERE telegramMessageId = :id")
    suspend fun clearDownload(id: Long)

    @Query("UPDATE songs SET metadataEnriched = 1 WHERE telegramMessageId = :id")
    suspend fun markEnriched(id: Long)

    /** Title/artist/album/artwork from a metadata lookup (or the user's own correction). */
    @Query("UPDATE songs SET title = :title, artist = :artist, album = :album, albumArtUrl = :albumArtUrl, metadataEnriched = 1 WHERE telegramMessageId = :id")
    suspend fun setSongInfo(id: Long, title: String, artist: String, album: String?, albumArtUrl: String?)

    @Query("UPDATE songs SET albumArtUrl = :albumArtUrl WHERE telegramMessageId = :id")
    suspend fun setArtwork(id: Long, albumArtUrl: String?)

    @Query("SELECT COUNT(*) FROM songs WHERE albumArtUrl = :albumArtUrl")
    suspend fun countWithArtwork(albumArtUrl: String): Int

    @Query("UPDATE songs SET isFavorite = :isFavorite WHERE telegramMessageId = :id")
    suspend fun setFavorite(id: Long, isFavorite: Boolean)

    // A real Telegram-synced row always has a non-zero telegramFileId - both a YouTube download
    // and a local import use 0 there (see SongEntity's own doc), so this is the same check the
    // rest of the app already relies on to tell a Telegram row apart from the other two sources.
    @Transaction
    @Query("SELECT * FROM songs WHERE telegramFileId != 0")
    fun observeTelegramSongs(): Flow<List<SongEntity>>

    /** Songs that play from Telegram only (see [isTelegramSong]). */
    @Query("SELECT * FROM songs WHERE telegramFileId != 0 AND youtubeVideoId IS NULL AND addonId IS NULL AND isLocalImport = 0")
    suspend fun getTelegramOnlySongs(): List<SongEntity>

    @Query("SELECT COUNT(*) FROM songs WHERE telegramFileId != 0 AND youtubeVideoId IS NULL AND addonId IS NULL AND isLocalImport = 0")
    suspend fun countTelegramOnlySongs(): Int

    @Query("SELECT * FROM songs WHERE telegramFileId != 0 AND localFilePath IS NOT NULL AND localFilePath NOT LIKE 'content:%'")
    suspend fun getTelegramSongsWithFile(): List<SongEntity>

    /** The covers of the newest Telegram songs, one per artwork, for that list's own cover. */
    @Query(
        """
        SELECT art FROM (
            SELECT COALESCE(NULLIF(NULLIF(thumbnailPath, ''), 'none'), NULLIF(albumArtUrl, '')) AS art,
                   MAX(addedAtMillis) AS newest
            FROM songs WHERE telegramFileId != 0
            GROUP BY COALESCE(NULLIF(albumArtUrl, ''), thumbnailPath)
        ) WHERE art IS NOT NULL ORDER BY newest DESC LIMIT 4
        """
    )
    fun observeTelegramCovers(): Flow<List<String>>

    // Only ever true for a song the user explicitly tapped Download on (YouTube or a re-download
    // of a Telegram track) - never a plain streaming cache hit, see isExplicitDownload's own doc.
    @Transaction
    @Query("SELECT * FROM songs WHERE isExplicitDownload = 1")
    fun observeDownloaded(): Flow<List<SongEntity>>

    /** The YouTube videos that are downloaded, for the mark on their rows in YouTube's own lists. */
    @Query("SELECT youtubeVideoId FROM songs WHERE isExplicitDownload = 1 AND youtubeVideoId IS NOT NULL")
    fun observeDownloadedVideoIds(): Flow<List<String>>

    /** How many songs are in Liked, Telegram, Downloaded and Local music - the same filters as their pages, counted
     * in one query instead of loading every row (the Library page's buttons). */
    @Query("""SELECT
        (SELECT COUNT(*) FROM songs WHERE isFavorite = 1) AS liked,
        (SELECT COUNT(*) FROM songs WHERE telegramFileId != 0) AS telegram,
        (SELECT COUNT(*) FROM songs WHERE isExplicitDownload = 1) AS downloaded,
        (SELECT COUNT(*) FROM songs WHERE isLocalImport = 1 AND localFilePath IS NOT NULL) AS local""")
    fun observeSmartPlaylistCounts(): Flow<SmartPlaylistCounts>

    @Query(
        """
        SELECT COALESCE(NULLIF(album, ''), 'Unknown Album') AS album, artist AS artist,
               COUNT(*) AS songCount, MIN(albumArtUrl) AS albumArtUrl
        FROM songs GROUP BY COALESCE(NULLIF(album, ''), 'Unknown Album') ORDER BY album ASC
        """
    )
    fun observeAlbums(): Flow<List<AlbumSummary>>

    @Transaction
    @Query("SELECT * FROM songs WHERE COALESCE(NULLIF(album, ''), 'Unknown Album') = :album ORDER BY title ASC")
    fun observeSongsByAlbum(album: String): Flow<List<SongEntity>>

    @Query(
        """
        SELECT artist AS artist, COUNT(*) AS songCount, MIN(albumArtUrl) AS albumArtUrl
        FROM songs GROUP BY artist ORDER BY artist ASC
        """
    )
    fun observeArtists(): Flow<List<ArtistSummary>>

    @Query("SELECT DISTINCT artist FROM songs")
    suspend fun getDistinctArtists(): List<String>

    @Query("UPDATE songs SET artist = :newArtist WHERE artist = :oldArtist")
    suspend fun renameArtist(oldArtist: String, newArtist: String)

    @Transaction
    @Query("SELECT * FROM songs WHERE artist = :artist ORDER BY title ASC")
    fun observeSongsByArtist(artist: String): Flow<List<SongEntity>>

    // --- Cache management: only ever touches the auto-cache, never explicit downloads or a
    // local import (isLocalImport's localFilePath is the user's OWN file, never safe to delete) ---
    @Transaction
    @Query("SELECT * FROM songs WHERE localFilePath IS NOT NULL AND isExplicitDownload = 0 AND isLocalImport = 0 ORDER BY lastPlayedAtMillis ASC")
    suspend fun getAutoCachedSongsOldestFirst(): List<SongEntity>

    /** The same songs, as they change (Downloads' Cached tab). */
    @Transaction
    @Query("SELECT * FROM songs WHERE localFilePath IS NOT NULL AND isExplicitDownload = 0 AND isLocalImport = 0")
    fun observeAutoCached(): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE youtubeVideoId IN (:videoIds)")
    suspend fun getByYoutubeVideoIds(videoIds: List<String>): List<SongEntity>

    // Every localFilePath currently referenced by ANY song row, regardless of source/flags - see
    // MusicRepository.reconcileOrphanedTdlibFiles's own doc for why this needs to span the whole
    // table rather than just the auto-cache subset.
    @Query("SELECT localFilePath FROM songs WHERE localFilePath IS NOT NULL")
    suspend fun getAllReferencedLocalFilePaths(): List<String>

    @Query("UPDATE songs SET lastPlayedAtMillis = :timestamp WHERE telegramMessageId = :id")
    suspend fun stampLastPlayed(id: Long, timestamp: Long): Int

    /** A real play start: the time, and one more play. Same single write as the stamp alone. */
    @Query("UPDATE songs SET lastPlayedAtMillis = :timestamp, playCount = playCount + 1 WHERE telegramMessageId = :id")
    suspend fun markPlayed(id: Long, timestamp: Long): Int

    @Query("UPDATE songs SET playCount = playCount + :plays WHERE telegramMessageId = :id")
    suspend fun addPlays(id: Long, plays: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(song: SongEntity)

    @Update
    suspend fun update(song: SongEntity)

    @Query("DELETE FROM songs")
    suspend fun deleteAll()

    @Query("DELETE FROM songs WHERE telegramMessageId = :id")
    suspend fun delete(id: Long)

    // For the local-import picker's "already imported" check - see LocalAudioFile.stableSongId().
    @Query("SELECT telegramMessageId FROM songs WHERE isLocalImport = 1")
    suspend fun getLocalImportSongIds(): List<Long>

    // Artwork already in hand counts as "has artwork" whether it came from an online lookup
    // (albumArtUrl) or was pulled straight from the source - an embedded picture for a local
    // import, a Telegram-provided cover for a synced song (both land in thumbnailPath with no
    // albumArtUrl at all). Without the thumbnailPath half of this OR, a song with real local/
    // Telegram artwork would never satisfy this query, stay metadataEnriched=0 forever, and get
    // re-queued for an online lookup on every single enrichMissingMetadata() run - the exact
    // repeated-work loop this flag exists to prevent.
    @Query("UPDATE songs SET metadataEnriched = 1 WHERE title IS NOT NULL AND title != '' AND title != 'Unknown title' AND artist IS NOT NULL AND artist != '' AND artist != 'Unknown artist' AND ((albumArtUrl IS NOT NULL AND albumArtUrl != '') OR (thumbnailPath IS NOT NULL AND thumbnailPath != ''))")
    suspend fun markCompleteSongsEnriched()

    // For a library backup (see LibraryBackup).
    @Transaction
    @Query("SELECT * FROM songs")
    suspend fun getAll(): List<SongEntity>

    @Query("SELECT * FROM song_lyrics")
    suspend fun allLyrics(): List<SongLyricsEntity>

    @Query("SELECT * FROM songs WHERE LOWER(TRIM(title)) = LOWER(TRIM(:title)) AND LOWER(TRIM(artist)) = LOWER(TRIM(:artist))")
    suspend fun findByTitleAndArtist(title: String, artist: String): List<SongEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(song: SongEntity): Long
}
