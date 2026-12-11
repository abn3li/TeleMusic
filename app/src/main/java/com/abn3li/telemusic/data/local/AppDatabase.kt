package com.abn3li.telemusic.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.room.migration.Migration

@Database(
    entities = [SongEntity::class, PlaylistEntity::class, PlaylistSongCrossRef::class, ImportedPlaylistEntity::class, SpotifyLinkEntity::class, SpotifyTrackMapEntity::class, LyricsCacheEntity::class, SpotifyMissingEntity::class, SongLyricsEntity::class],
    version = 17,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun songDao(): SongDao
    abstract fun playlistDao(): PlaylistDao
    abstract fun importedPlaylistDao(): ImportedPlaylistDao
    abstract fun spotifyDao(): SpotifyDao
    abstract fun lyricsCacheDao(): LyricsCacheDao

    companion object {
        @Volatile private var INSTANCE: AppDatabase? = null

        // Adds the list-thumbnail cache column - a plain nullable TEXT column needs no data
        // backfill here, ThumbnailGenerator populates it lazily after this runs, so users don't
        // lose their synced library (downloads, favorites, playlists) just for this.
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN thumbnailPath TEXT")
            }
        }

        // Adds the local-import flag for the "import from local storage" feature - defaults to
        // 0 (false) for every existing row, which is correct: nothing synced from Telegram
        // before this existed is a local import.
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN isLocalImport INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Adds the exported-copy Uri column for "Delete download" to also remove the shared-
        // storage copy, not just the app-private one - null for every existing row, correct
        // since nothing downloaded before this existed has a tracked export to clean up.
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN exportedFileUri TEXT")
            }
        }

        // Adds the imported-playlists table for Discovery's "Import playlist by URL" feature -
        // a brand new table, so there's no existing data to backfill.
        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS imported_playlists (
                        browseId TEXT NOT NULL PRIMARY KEY,
                        title TEXT NOT NULL,
                        subtitle TEXT,
                        thumbnailUrl TEXT,
                        addedAtMillis INTEGER NOT NULL
                    )
                    """
                )
            }
        }

        // Adds the YouTube video id column - lets "Import to Library" add a real, lightweight
        // library row (streams on demand, downloads separately) instead of forcing a real
        // download for every track just to have something to add to a playlist. Null for every
        // existing row, correct since nothing before this existed is YouTube-sourced-but-not-
        // downloaded.
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN youtubeVideoId TEXT")
            }
        }

        // Adds the per-playlist "Hide from tracks" flag - 0 (false, still shown in Tracks) for
        // every existing playlist, correct since nothing before this existed had that toggled.
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN hiddenFromTracks INTEGER NOT NULL DEFAULT 0")
            }
        }

        // Adds the resolved-chat-id cache column - lets a song's fresh-file-id lookup go
        // straight to the right chat on every later play instead of re-sweeping every candidate
        // chat each time (see SongEntity.resolvedChatId's own doc). Null for every existing row,
        // correct since nothing has been resolved yet - the very next play of each song runs one
        // sweep same as before, then remembers it from there on.
        private val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN resolvedChatId INTEGER")
            }
        }

        // Spotify sign-in: which Spotify source became which playlist, and which song each
        // Spotify track matched (see SpotifyEntities.kt). Two new tables, nothing else touched.
        private val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `spotify_links` (`sourceKey` TEXT NOT NULL, `playlistId` INTEGER NOT NULL, `name` TEXT NOT NULL, `lastImportedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`sourceKey`))")
                db.execSQL("CREATE TABLE IF NOT EXISTS `spotify_track_map` (`spotifyTrackId` TEXT NOT NULL, `songId` INTEGER NOT NULL, PRIMARY KEY(`spotifyTrackId`))")
            }
        }

        // The lyrics cache (LyricsCacheEntity) - a new table, nothing existing changes. Lyrics
        // songs already have are copied in once at startup (MusicRepository.backfillLyricsCache).
        private val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `lyrics_cache` (`key` TEXT NOT NULL, `plain` TEXT, `synced` TEXT, `provider` TEXT, `fetchedAtMillis` INTEGER NOT NULL, PRIMARY KEY(`key`))")
            }
        }

        // A Telegram song's file size and type, for picking the better of two copies of one
        // song (Telegram and YouTube). Unknown (0 / null) until the next sync fills them in.
        private val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN sourceSizeBytes INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE songs ADD COLUMN sourceMime TEXT")
            }
        }

        internal val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN trackNumber INTEGER")
                db.execSQL("ALTER TABLE songs ADD COLUMN discNumber INTEGER")
            }
        }

        // A playlist's own cover choice (see PlaylistEntity) - both null keeps the automatic one.
        internal val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE playlists ADD COLUMN coverSongId INTEGER")
                db.execSQL("ALTER TABLE playlists ADD COLUMN coverImagePath TEXT")
            }
        }

        // Spotify songs an import couldn't find, kept with their playlist (see SpotifyMissingEntity).
        internal val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN playCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        internal val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS spotify_missing (id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "playlistId INTEGER NOT NULL, spotifyTrackId TEXT NOT NULL, title TEXT NOT NULL, artists TEXT NOT NULL, " +
                        "album TEXT, durationMs INTEGER NOT NULL, orderAt INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_missing_playlistId ON spotify_missing (playlistId)")
            }
        }

        private const val SONG_LYRICS_TABLE =
            "CREATE TABLE IF NOT EXISTS `song_lyrics` (`songId` INTEGER NOT NULL, `plain` TEXT, `synced` TEXT, PRIMARY KEY(`songId`))"
        // A song removed from the library takes its lyrics with it. (A song rewritten in place -
        // REPLACE - isn't a delete here, so its lyrics stay.)
        private const val SONG_LYRICS_TRIGGER =
            "CREATE TRIGGER IF NOT EXISTS song_lyrics_follow_song AFTER DELETE ON songs BEGIN DELETE FROM song_lyrics WHERE songId = OLD.telegramMessageId; END"

        /** Lyrics move out of the songs table into song_lyrics (see SongEntity.lyricsPlain); text
         * too long to be lyrics is dropped on the way, in the lookup cache too. */
        internal val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val cap = MAX_LYRICS_CHARS
                db.execSQL(SONG_LYRICS_TABLE)
                db.execSQL(
                    "INSERT OR REPLACE INTO song_lyrics (songId, plain, synced) SELECT telegramMessageId, " +
                        "CASE WHEN length(lyricsPlain) <= $cap THEN lyricsPlain END, " +
                        "CASE WHEN length(lyricsSynced) <= $cap THEN lyricsSynced END FROM songs " +
                        "WHERE (lyricsPlain IS NOT NULL AND length(lyricsPlain) <= $cap) OR (lyricsSynced IS NOT NULL AND length(lyricsSynced) <= $cap)"
                )
                db.execSQL("DELETE FROM lyrics_cache WHERE length(plain) > $cap OR length(synced) > $cap")
                val columns = "telegramMessageId, telegramFileId, title, artist, album, durationSeconds, albumArtUrl, thumbnailPath, " +
                    "localFilePath, isExplicitDownload, isLocalImport, exportedFileUri, lastPlayedAtMillis, metadataEnriched, isFavorite, " +
                    "addedAtMillis, youtubeVideoId, resolvedChatId, sourceSizeBytes, sourceMime, trackNumber, discNumber, playCount"
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `songs_new` (`telegramMessageId` INTEGER NOT NULL, `telegramFileId` INTEGER NOT NULL, " +
                        "`title` TEXT NOT NULL, `artist` TEXT NOT NULL, `album` TEXT, `durationSeconds` INTEGER NOT NULL, `albumArtUrl` TEXT, " +
                        "`thumbnailPath` TEXT, `localFilePath` TEXT, `isExplicitDownload` INTEGER NOT NULL, `isLocalImport` INTEGER NOT NULL, " +
                        "`exportedFileUri` TEXT, `lastPlayedAtMillis` INTEGER NOT NULL, `metadataEnriched` INTEGER NOT NULL, " +
                        "`isFavorite` INTEGER NOT NULL, `addedAtMillis` INTEGER NOT NULL, `youtubeVideoId` TEXT, `resolvedChatId` INTEGER, " +
                        "`sourceSizeBytes` INTEGER NOT NULL, `sourceMime` TEXT, `trackNumber` INTEGER, `discNumber` INTEGER, " +
                        "`playCount` INTEGER NOT NULL, PRIMARY KEY(`telegramMessageId`))"
                )
                db.execSQL("INSERT INTO songs_new ($columns) SELECT $columns FROM songs")
                db.execSQL("DROP TABLE songs")
                db.execSQL("ALTER TABLE songs_new RENAME TO songs")
                db.execSQL(SONG_LYRICS_TRIGGER)
            }
        }

        /** Songs that play from an addon, and each song's ISRC (see SongEntity.addonId). */
        internal val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE songs ADD COLUMN addonId TEXT")
                db.execSQL("ALTER TABLE songs ADD COLUMN addonTrackId TEXT")
                db.execSQL("ALTER TABLE songs ADD COLUMN isrc TEXT")
            }
        }

        /** The trigger on a fresh install (the migration adds it for everyone else). */
        private val CALLBACK = object : RoomDatabase.Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) { db.execSQL(SONG_LYRICS_TRIGGER) }
        }

        fun get(context: Context): AppDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "tgmusic.db")
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11, MIGRATION_11_12, MIGRATION_12_13, MIGRATION_13_14, MIGRATION_14_15, MIGRATION_15_16, MIGRATION_16_17)
                    .addCallback(CALLBACK)
                    .build().also { INSTANCE = it }
            }
    }
}
