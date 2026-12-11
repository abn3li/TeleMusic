package com.abn3li.telemusic.data.local

import android.net.Uri
import androidx.core.net.toUri
import androidx.room.Entity
import androidx.room.Ignore
import androidx.room.PrimaryKey
import java.io.File

@Entity(tableName = "songs")
data class SongEntity(
    @PrimaryKey val telegramMessageId: Long,
    val telegramFileId: Int,
    val title: String,
    val artist: String,
    val album: String? = null,
    val durationSeconds: Int = 0,
    val albumArtUrl: String? = null,
    // A small (160x160) pre-decoded local copy of albumArtUrl, generated once on first
    // enrichment/backfill - see ThumbnailGenerator. List rows use this instead of albumArtUrl
    // so Coil never has to decode down from a 600-1000px artwork source on every row that
    // scrolls into view; Now Playing's big cover still uses the full-res albumArtUrl.
    val thumbnailPath: String? = null,
    // A file currently exists on disk at this path - true for BOTH a streamed temp cache
    // file and an explicit download. Cache eviction and the download icon must NOT rely on
    // this alone - see isExplicitDownload below.
    val localFilePath: String? = null,
    // True ONLY when the user tapped the dedicated download button. Never set true just
    // from streaming/playing a song. This is what the "Downloaded" icon actually checks,
    // and what cache eviction must NEVER touch.
    val isExplicitDownload: Boolean = false,
    // True for a song imported directly from the device's own storage rather than synced from
    // Telegram - telegramFileId is meaningless (0) for these. localFilePath is normally the
    // original file's own content:// URI (LocalAudioImporter.persistReadPermission - a
    // persisted read grant, same as most real media players use, not a copy), falling back to
    // an app-private COPY (LocalAudioImporter.importToPrivateStorage) only when that grant
    // couldn't be persisted. MusicRepository.resolvePlaybackUri/clearSong/clearAllLibrarySongs
    // all branch on the "content://" prefix to tell which one a given row has - a copy is safe
    // to delete outright, a referenced URI is not (it's the user's own original file; only its
    // permission grant gets released). Cache eviction and getFreshFileIdForSong() must still
    // NEVER touch these: touching telegramFileId would spam TDLib with lookups for a message
    // that doesn't exist, and cache eviction only ever
    // targets auto-cached (non-explicit, non-import) files in the first place.
    val isLocalImport: Boolean = false,
    // The SAF document Uri of this song's exported copy in the user's chosen shared-storage
    // folder (see MusicRepository.exportToDownloadFolderIfConfigured), if one was ever made -
    // null when no download folder was configured at download time. Kept so "Delete download"
    // can remove that copy too, not just the app-private one - without this, deleting a download
    // in-app left the shared-storage copy behind with nothing pointing back to it.
    val exportedFileUri: String? = null,
    // Stamped every time the song actually starts playing - used to pick which auto-cached
    // (non-explicit-download) files to evict first when the cache size limit is hit.
    val lastPlayedAtMillis: Long = 0L,
    // Lyrics live in their own table (song_lyrics), read only for the song in the player: a
    // library read never carries them, so one song's huge lyrics can't break it. Filled in by
    // MusicRepository.withLyrics.
    @Ignore val lyricsPlain: String? = null,
    @Ignore val lyricsSynced: String? = null,
    val metadataEnriched: Boolean = false,
    val isFavorite: Boolean = false,
    val addedAtMillis: Long = System.currentTimeMillis(),
    // Non-null for a real library row backed by a YouTube video rather than a Telegram message
    // or a local import - telegramFileId is meaningless (0) for these too, same as isLocalImport.
    // UNLIKE isLocalImport, this row often has NO localFilePath: it plays by resolving a fresh
    // stream URL from this video id on demand (see NowPlayingViewModel/MusicService's playback
    // resolution), and can be downloaded for real later via the ordinary Download action - see
    // MusicRepository.downloadExplicitly's own doc. Set once, at import time, and never cleared.
    val youtubeVideoId: String? = null,
    // Which chat this Telegram-sourced song's message actually lives in, once resolved - lets
    // getFreshFileIdForSong() go straight to the right chat on every later play instead of
    // re-running its whole parallel candidate-chat sweep every single time a song from a
    // different chat than the current lastSyncedChatId is played (see that function's own doc).
    // Null until the first successful resolve; a stale/wrong value here just means one sweep to
    // correct it, never worse than not caching at all.
    val resolvedChatId: Long? = null,
    // A Telegram song's file size and type (from the message), for choosing the better copy
    // when the same song is also in the library from YouTube. 0 / null until a sync records them.
    val sourceSizeBytes: Long = 0L,
    val sourceMime: String? = null,
    val trackNumber: Int? = null,
    val discNumber: Int? = null,
    // How many times the song started playing (one per start, see stampLastPlayed); counts from
    // the version that added it, so older plays aren't in it.
    val playCount: Int = 0,
    // Set for a song that plays from an addon (see AddonRepository): which addon, and the
    // addon's own id for it. Both null for every Telegram, YouTube and phone song.
    val addonId: String? = null,
    val addonTrackId: String? = null,
    // The recording's ISRC when known, for finding the same recording elsewhere.
    val isrc: String? = null
) {
    /** The one Room uses: a row from the songs table, without lyrics (see [lyricsPlain]). */
    constructor(
        telegramMessageId: Long,
        telegramFileId: Int,
        title: String,
        artist: String,
        album: String?,
        durationSeconds: Int,
        albumArtUrl: String?,
        thumbnailPath: String?,
        localFilePath: String?,
        isExplicitDownload: Boolean,
        isLocalImport: Boolean,
        exportedFileUri: String?,
        lastPlayedAtMillis: Long,
        metadataEnriched: Boolean,
        isFavorite: Boolean,
        addedAtMillis: Long,
        youtubeVideoId: String?,
        resolvedChatId: Long?,
        sourceSizeBytes: Long,
        sourceMime: String?,
        trackNumber: Int?,
        discNumber: Int?,
        playCount: Int,
        addonId: String?,
        addonTrackId: String?,
        isrc: String?
    ) : this(
        telegramMessageId = telegramMessageId,
        telegramFileId = telegramFileId,
        title = title,
        artist = artist,
        album = album,
        durationSeconds = durationSeconds,
        albumArtUrl = albumArtUrl,
        thumbnailPath = thumbnailPath,
        localFilePath = localFilePath,
        isExplicitDownload = isExplicitDownload,
        isLocalImport = isLocalImport,
        exportedFileUri = exportedFileUri,
        lastPlayedAtMillis = lastPlayedAtMillis,
        metadataEnriched = metadataEnriched,
        isFavorite = isFavorite,
        addedAtMillis = addedAtMillis,
        youtubeVideoId = youtubeVideoId,
        resolvedChatId = resolvedChatId,
        sourceSizeBytes = sourceSizeBytes,
        sourceMime = sourceMime,
        trackNumber = trackNumber,
        discNumber = discNumber,
        playCount = playCount,
        addonId = addonId,
        addonTrackId = addonTrackId,
        isrc = isrc,
        lyricsPlain = null,
        lyricsSynced = null
    )
}

/**
 * The best artwork this song has for a full-size display (Now Playing's big cover, the media
 * notification/lock screen, MiniPlayer, Queue, Lyrics) - prefers [SongEntity.albumArtUrl] (either
 * the full-res 600-1000px online source, or a local import's embedded cover art saved as-is via
 * ThumbnailGenerator.saveFullArtwork - see LocalAudioImporter.extractEmbeddedArtwork) when set,
 * otherwise falls back to [SongEntity.thumbnailPath] (the small 160x160 list-row copy, better
 * than nothing for a song that predates either artwork path having run yet).
 *
 * Telegram-synced songs deliberately do NOT get this treatment - they rely entirely on
 * MusicRepository.enrichMissingMetadata()'s online iTunes/Deezer/MusicBrainz lookup for artwork,
 * same as always. Every artwork-display site should read this instead of albumArtUrl directly -
 * see [displayArtworkUri] for the MediaMetadata (notification/lock screen) equivalent, which
 * needs a real Uri instead of a plain path string.
 *
 * Excludes the literal "none" sentinel [ThumbnailGenerator]/ensureThumbnail's failure path writes
 * to thumbnailPath - that string is not a path, it's a "don't retry" marker.
 */
/** The small list-row cover: the cached 160 px thumbnail when there is one, else the art link.
 * Skips the "none" marker a failed thumbnail leaves behind (loading it as an image showed a blank
 * cover even though the song has art). */
/** A song that plays from an addon rather than Telegram, YouTube or this phone. */
val SongEntity.isAddonSong: Boolean get() = addonId != null

/** A song that plays from Telegram: not from YouTube, an addon, or this phone. */
val SongEntity.isTelegramSong: Boolean get() = !isLocalImport && youtubeVideoId == null && addonId == null

val SongEntity.listArtwork: String?
    get() = thumbnailPath?.takeIf { it.isNotBlank() && it != "none" }
        ?: albumArtUrl?.takeIf { it.isNotBlank() }

val SongEntity.displayArtwork: String?
    get() = albumArtUrl?.takeIf { it.isNotBlank() }
        ?: thumbnailPath?.takeIf { it.isNotBlank() && it != "none" }

/**
 * Same source as [displayArtwork], but as a real [Uri] for MediaMetadata (the media notification/
 * lock screen/Android Auto artwork, set via MediaMetadata.Builder.setArtworkUri) rather than
 * Coil's AsyncImage - Coil resolves a bare local file path string fine (proven by the Library
 * list already doing exactly that via thumbnailPath), but MediaMetadata's artwork consumers need
 * an actual scheme. A real https:// URL (the online enrichment path) already has one; a local
 * path (a local import's saved embedded artwork, or thumbnailPath) has none at all, so that case
 * needs wrapping through File(...).toUri() to become a proper file:// Uri instead of being
 * handed to androidx.core.net.toUri() as-is.
 */
val SongEntity.displayArtworkUri: Uri?
    get() {
        val art = displayArtwork ?: return null
        return if (art.startsWith("http://") || art.startsWith("https://") || art.startsWith("content://")) {
            art.toUri()
        } else {
            File(art).toUri()
        }
    }
