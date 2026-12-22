package com.abn3li.telemusic.repository

import android.net.Uri
import androidx.room.withTransaction
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.local.AppDatabase
import com.abn3li.telemusic.data.local.ImportedPlaylistEntity
import com.abn3li.telemusic.data.local.MAX_LYRICS_CHARS
import com.abn3li.telemusic.data.local.PlaylistEntity
import com.abn3li.telemusic.data.local.PlaylistSongCrossRef
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.local.SpotifyLinkEntity
import com.abn3li.telemusic.data.local.SpotifyMissingEntity
import com.abn3li.telemusic.data.local.SpotifyTrackMapEntity
import com.abn3li.telemusic.data.telegram.TdlibManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import com.abn3li.telemusic.data.telegram.TelegramConnectionState
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * A copy of the library - songs with their info, likes and plays, playlists, pinned YouTube
 * playlists, Spotify imports, and optionally lyrics and artwork picked by hand - in one zip
 * holding library.json (and the artwork files). The music itself isn't in it.
 *
 * Restoring adds to the library and never removes: a song already there gets the backup's info,
 * a missing YouTube song is added back, a missing Telegram song is added back from its chat (it
 * plays once that chat can be opened from the signed-in account), and a song from the phone's
 * storage is matched by name to one imported again, else skipped.
 */
class LibraryBackup(private val app: TgMusicApp) {

    /** What the Backup page shows: work in progress, and how the last one went. */
    /** [restore]: this is (or was) a restore, not a backup, so the page shows it by Restore.
     * [source]: which backup is being restored - its message id, or [Source.FILE]. */
    data class Status(
        val working: Boolean = false, val message: String? = null, val failed: Boolean = false,
        val restore: Boolean = false, val source: Long? = null
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status
    private val running = Mutex()

    private val db get() = AppDatabase.get(app)
    private val tdlib: TdlibManager get() = app.tdlibManager

    /** [Status.source] of a restore from a file. */
    object Source { const val FILE = -1L }

    /** One backup in a Telegram chat. */
    data class TelegramBackup(val chatId: Long, val messageId: Long, val fileId: Int, val dateSeconds: Int)

    /** Songs left out: [songsSkipped] from the phone's storage and not found, [telegramSignedOut]
     * Telegram songs while signed out of Telegram, [telegramGone] Telegram songs whose chat can't be
     * opened any more, [songsUnplayable] anything else (nothing to play from, or its place in the
     * library is taken by another song). */
    data class RestoreResult(
        val songsAdded: Int, val songsUpdated: Int, val songsSkipped: Int, val telegramSignedOut: Int, val telegramGone: Int,
        val songsUnplayable: Int, val playlistsAdded: Int, val playlistsMerged: Int
    )

    // ---- Backing up ----

    /** Backs up to Telegram ([chatId] 0 = Saved Messages), keeping its newest [KEEP] there. */
    suspend fun backUpToTelegram(chatId: Long) = work("Backing up…") {
        val target = if (chatId != 0L) chatId else tdlib.getSavedMessagesChat()?.id ?: error("Telegram isn't signed in")
        val (file, counts) = buildFile()
        try {
            val sent = tdlib.sendDocument(target, file.path, CAPTION)
            // Older backups go, so the chat doesn't fill up with them. The one just sent always
            // counts, even if the search doesn't list it yet.
            runCatching {
                tdlib.deleteMessages(target, findBackups(target).filter { it.messageId != sent }.drop(KEEP - 1).map { it.messageId })
            }
        } finally {
            file.delete()
        }
        app.settingsStore.lastBackupAtMillis = System.currentTimeMillis()
        "Backed up $counts"
    }

    /** Backs up into the file at [uri] (picked by the user). */
    suspend fun backUpToFile(uri: Uri) = work("Backing up…") {
        val (file, counts) = buildFile()
        try {
            app.contentResolver.openOutputStream(uri, "w")?.use { out -> file.inputStream().use { it.copyTo(out) } }
                ?: error("Couldn't write the file")
        } finally {
            file.delete()
        }
        app.settingsStore.lastBackupAtMillis = System.currentTimeMillis()
        "Backed up $counts"
    }

    /** A name for a new backup file. */
    fun fileName(): String = "TeleMusic Backup ${SimpleDateFormat("yyyy-MM-dd HH.mm", Locale.US).format(Date())}.zip"

    /** The backup file, and what's in it in words. */
    private suspend fun buildFile(): Pair<File, String> = withContext(Dispatchers.IO) {
        val settings = app.settingsStore
        val includeLyrics = settings.backupIncludeLyrics
        val includeArtwork = settings.backupIncludeArtwork
        val songs = db.songDao().getAll()
        val playlists = db.playlistDao().getAll()
        val entries = db.playlistDao().allEntries().groupBy { it.playlistId }
        val filesDir = app.filesDir.canonicalFile
        // Edit Info's names and covers from before a song was changed by hand.
        val originalInfo = app.getSharedPreferences(ORIGINAL_INFO_PREFS, android.content.Context.MODE_PRIVATE)
        val originalArt = app.getSharedPreferences(ORIGINAL_ART_PREFS, android.content.Context.MODE_PRIVATE)

        // Artwork picked or saved on this phone: files under the app's own storage.
        val artwork = LinkedHashMap<String, File>()
        fun artworkEntry(path: String?): String? {
            if (!includeArtwork || path.isNullOrBlank() || path.contains("://")) return null
            val file = runCatching { File(path).canonicalFile }.getOrNull() ?: return null
            if (!file.isFile || !file.path.startsWith(filesDir.path + File.separator)) return null
            val relative = file.path.removePrefix(filesDir.path + File.separator).replace(File.separatorChar, '/')
            artwork[relative] = file
            return relative
        }

        val root = JSONObject()
            .put("format", FORMAT)
            .put("version", VERSION)
            .put("createdAt", System.currentTimeMillis())
            .put("lastSyncedChatId", settings.lastSyncedChatId)
        root.put("songs", JSONArray().apply {
            songs.forEach { s ->
                put(JSONObject().apply {
                    put("id", s.telegramMessageId)
                    put("kind", kindOf(s))
                    put("title", s.title)
                    put("artist", s.artist)
                    putOpt("album", s.album)
                    put("duration", s.durationSeconds)
                    putOpt("art", s.albumArtUrl)
                    putOpt("artFile", artworkEntry(s.albumArtUrl))
                    putOpt("youtubeVideoId", s.youtubeVideoId)
                    // Which addon and its own id for the song: no link or key, those stay on the phone.
                    putOpt("addonId", s.addonId)
                    putOpt("addonTrackId", s.addonTrackId)
                    putOpt("isrc", s.isrc)
                    if (s.telegramFileId != 0) put("telegramFileId", s.telegramFileId)
                    putOpt("chatId", s.resolvedChatId)
                    if (s.isLocalImport) putOpt("localUri", s.localFilePath)
                    put("favorite", s.isFavorite)
                    put("enriched", s.metadataEnriched)
                    put("addedAt", s.addedAtMillis)
                    put("lastPlayedAt", s.lastPlayedAtMillis)
                    put("playCount", s.playCount)
                    putOpt("track", s.trackNumber)
                    putOpt("disc", s.discNumber)
                    if (s.sourceSizeBytes > 0) put("sizeBytes", s.sourceSizeBytes)
                    putOpt("mime", s.sourceMime)
                    val key = s.telegramMessageId.toString()
                    originalInfo.getString(key, null)?.let { info -> runCatching { put("originalInfo", JSONObject(info)) } }
                    originalArt.getString(key, null)?.let { art ->
                        when {
                            art.isEmpty() || art.contains("://") -> put("originalArt", art)
                            else -> artworkEntry(art)?.let { put("originalArtFile", it) }
                        }
                    }
                })
            }
        })
        root.put("playlists", JSONArray().apply {
            playlists.forEach { p ->
                put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("createdAt", p.createdAtMillis)
                    put("hiddenFromTracks", p.hiddenFromTracks)
                    putOpt("coverSongId", p.coverSongId)
                    putOpt("coverFile", artworkEntry(p.coverImagePath))
                    // Library rows show the cover's small copy, kept beside it.
                    p.coverImagePath?.let { artworkEntry(com.abn3li.telemusic.data.local.playlistCoverThumbPath(it)) }
                    put("songs", JSONArray().apply {
                        entries[p.id].orEmpty().forEach { put(JSONObject().put("id", it.songId).put("addedAt", it.addedAtMillis)) }
                    })
                })
            }
        })
        root.put("pinnedYouTubePlaylists", JSONArray().apply {
            db.importedPlaylistDao().getAll().forEach { p ->
                put(JSONObject().put("browseId", p.browseId).put("title", p.title).putOpt("subtitle", p.subtitle)
                    .putOpt("thumbnailUrl", p.thumbnailUrl).put("addedAt", p.addedAtMillis))
            }
        })
        val spotify = db.spotifyDao()
        root.put("spotify", JSONObject().apply {
            put("links", JSONArray().apply {
                spotify.allLinks().forEach { put(JSONObject().put("sourceKey", it.sourceKey).put("playlistId", it.playlistId).put("name", it.name).put("lastImportedAt", it.lastImportedAtMillis)) }
            })
            put("matches", JSONArray().apply {
                spotify.allMatches().forEach { put(JSONObject().put("trackId", it.spotifyTrackId).put("songId", it.songId)) }
            })
            put("missing", JSONArray().apply {
                spotify.allMissing().forEach {
                    put(JSONObject().put("playlistId", it.playlistId).put("trackId", it.spotifyTrackId).put("title", it.title)
                        .put("artists", it.artists).putOpt("album", it.album).put("durationMs", it.durationMs).put("orderAt", it.orderAt))
                }
            })
        })
        if (includeLyrics) {
            root.put("lyrics", JSONArray().apply {
                db.songDao().allLyrics().forEach { l ->
                    if (!l.plain.isNullOrBlank() || !l.synced.isNullOrBlank()) {
                        put(JSONObject().put("id", l.songId).putOpt("plain", l.plain).putOpt("synced", l.synced))
                    }
                }
            })
        }

        val folder = File(app.cacheDir, "backup").apply { mkdirs() }
        val file = File(folder, fileName())
        ZipOutputStream(file.outputStream().buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(LIBRARY_ENTRY))
            zip.write(root.toString().toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            artwork.forEach { (relative, source) ->
                zip.putNextEntry(ZipEntry("$ARTWORK_FOLDER$relative"))
                source.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        file to countsText(songs.size, playlists.size)
    }

    // ---- Finding backups on Telegram ----

    /** The backups in [chatId] (0 = Saved Messages), newest first. */
    suspend fun telegramBackups(chatId: Long): List<TelegramBackup> {
        val target = if (chatId != 0L) chatId else tdlib.getSavedMessagesChat()?.id ?: return emptyList()
        return findBackups(target).map { TelegramBackup(target, it.messageId, it.fileId, it.dateSeconds) }
    }

    private suspend fun findBackups(chatId: Long) =
        tdlib.findDocuments(chatId, CAPTION).filter { it.fileName.startsWith("TeleMusic Backup") && it.fileName.endsWith(".zip") }

    // ---- Restoring ----

    suspend fun restoreFromTelegram(backup: TelegramBackup) = work("Restoring…", restore = true, source = backup.messageId) {
        val path = tdlib.downloadWhileMoving(backup.fileId)
        restoreText(File(path).inputStream())
    }

    suspend fun restoreFromFile(uri: Uri) = work("Restoring…", restore = true, source = Source.FILE) {
        val input = app.contentResolver.openInputStream(uri) ?: error("Couldn't open the file")
        restoreText(input)
    }

    private suspend fun restoreText(input: java.io.InputStream): String {
        val result = restore(input)
        val parts = mutableListOf<String>()
        parts += "Restored ${result.songsAdded + result.songsUpdated} songs and ${result.playlistsAdded + result.playlistsMerged} playlists."
        if (result.songsSkipped > 0) {
            parts += "${result.songsSkipped} ${if (result.songsSkipped == 1) "song" else "songs"} from phone storage weren't found - import them again, then restore once more."
        }
        if (result.telegramSignedOut > 0) {
            parts += "Sign in to Telegram and restore again to add your ${result.telegramSignedOut} Telegram ${if (result.telegramSignedOut == 1) "song" else "songs"}."
        }
        if (result.telegramGone > 0) {
            parts += "${result.telegramGone} Telegram ${if (result.telegramGone == 1) "song wasn't" else "songs weren't"} added because ${if (result.telegramGone == 1) "its chat is" else "their chats are"} gone or can't be opened."
        }
        if (result.songsUnplayable > 0) {
            parts += "${result.songsUnplayable} more ${if (result.songsUnplayable == 1) "song" else "songs"} couldn't be added."
        }
        return parts.joinToString(" ")
    }

    private suspend fun restore(input: java.io.InputStream): RestoreResult = withContext(Dispatchers.IO) {
        // Read the zip: library.json, and artwork files into a folder of their own. They're put
        // back where they were only once the file is known to be a TeleMusic backup.
        var json: String? = null
        val restoredFiles = HashSet<String>()
        val filesDir = app.filesDir.canonicalFile
        val unpacked = File(app.cacheDir, "restore").canonicalFile.apply { deleteRecursively(); mkdirs() }
        val root = try {
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    when {
                        entry.isDirectory -> Unit
                        entry.name == LIBRARY_ENTRY -> json = zip.readBytes().toString(Charsets.UTF_8)
                        entry.name.startsWith(ARTWORK_FOLDER) -> {
                            val relative = entry.name.removePrefix(ARTWORK_FOLDER)
                            val target = File(filesDir, relative).canonicalFile
                            val temp = File(unpacked, relative).canonicalFile
                            // Only inside the app's own storage, whatever the file says.
                            if (target.path.startsWith(filesDir.path + File.separator) && temp.path.startsWith(unpacked.path + File.separator)) {
                                temp.parentFile?.mkdirs()
                                temp.outputStream().use { zip.copyTo(it) }
                                restoredFiles += relative
                            }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val root = JSONObject(json ?: error("This isn't a TeleMusic backup"))
            if (root.optString("format") != FORMAT) error("This isn't a TeleMusic backup")
            if (root.optInt("version") > VERSION) error("This backup is from a newer TeleMusic - update the app first")
            // Only files the backup itself names come back, and never over one already here.
            val named = HashSet<String>()
            root.optJSONArray("songs")?.let { all -> for (i in 0 until all.length()) all.getJSONObject(i).let { b ->
                b.optStringOrNull("artFile")?.let(named::add); b.optStringOrNull("originalArtFile")?.let(named::add)
            } }
            root.optJSONArray("playlists")?.let { all -> for (i in 0 until all.length()) all.getJSONObject(i).optStringOrNull("coverFile")?.let { cover ->
                named += cover
                named += com.abn3li.telemusic.data.local.playlistCoverThumbPath(File(filesDir, cover).path)
                    .removePrefix(filesDir.path + File.separator).replace(File.separatorChar, '/')
            } }
            restoredFiles.retainAll(named)
            for (relative in restoredFiles) {
                val target = File(filesDir, relative)
                if (!target.exists()) {
                    target.parentFile?.mkdirs()
                    File(unpacked, relative).copyTo(target)
                }
            }
            root
        } finally {
            unpacked.deleteRecursively()
        }
        fun restoredPath(relative: String?): String? =
            relative?.takeIf { it in restoredFiles }?.let { File(filesDir, it).path }

        val songDao = db.songDao()
        val playlistDao = db.playlistDao()
        val spotify = db.spotifyDao()
        val fallbackChat = root.optLong("lastSyncedChatId", 0L).takeIf { it != 0L }

        var added = 0; var updated = 0; var skipped = 0; var unplayable = 0; var signedOut = 0; var gone = 0

        // Telegram songs come back only from chats this account can still open: each chat is
        // checked once, by asking for one of its songs (a few, in case one was deleted).
        val telegramReady = tdlib.authState.value == com.abn3li.telemusic.data.telegram.TelegramAuthState.Ready
        val openChats = HashSet<Long>()
        val hasTelegramSongs = root.optJSONArray("songs")?.let { all -> (0 until all.length()).any { all.getJSONObject(it).optString("kind") == KIND_TELEGRAM } } == true
        if (telegramReady && hasTelegramSongs) {
            // Offline, every chat would look gone: wait a little for Telegram, else stop here.
            val online = kotlinx.coroutines.withTimeoutOrNull(10_000L) {
                tdlib.connectionState.first { it == TelegramConnectionState.CONNECTED || it == TelegramConnectionState.UPDATING }
            } != null
            if (!online) error("You're offline. Connect to the internet and restore again.")
        }
        if (telegramReady) {
            val byChat = HashMap<Long, MutableList<Long>>()
            root.optJSONArray("songs")?.let { all ->
                for (i in 0 until all.length()) {
                    val b = all.getJSONObject(i)
                    if (b.optString("kind") != KIND_TELEGRAM) continue
                    val chat = b.optLongOrNull("chatId") ?: fallbackChat ?: continue
                    byChat.getOrPut(chat) { mutableListOf() }.add(b.getLong("id"))
                }
            }
            if (byChat.isNotEmpty()) {
                // Loads the account's chats first, so a chat the app hasn't opened yet can be read.
                // Each chat is then asked directly: an account can have more chats than that list.
                runCatching { tdlib.listMyChats(resolvePublicStatus = false) }
                runCatching { tdlib.getSavedMessagesChat() }
                byChat.forEach { (chat, messages) ->
                    if (messages.shuffled().take(3).any { tdlib.getFreshFileId(chat, it) != null }) openChats += chat
                }
            }
        }
        var playlistsAdded = 0; var playlistsMerged = 0
        val songIds = HashMap<Long, Long>()

        db.withTransaction {
            val songs = root.optJSONArray("songs") ?: JSONArray()
            for (i in 0 until songs.length()) {
                val b = songs.getJSONObject(i)
                val id = b.getLong("id")
                val kind = b.optString("kind")
                val title = b.getString("title")
                val artist = b.getString("artist")
                val art = restoredPath(b.optStringOrNull("artFile")) ?: b.optStringOrNull("art")?.takeIf { it.contains("://") }
                val chatId = b.optLongOrNull("chatId") ?: fallbackChat

                val byId = songDao.getById(id)?.takeIf { sameSong(it, kind, b, chatId) }
                val byName = if (byId == null) songDao.findByTitleAndArtist(title, artist) else emptyList()
                val match = byId ?: byName.firstOrNull { kindOf(it) == kind }

                if (match != null) {
                    songDao.update(mergeInto(match, b, art))
                    songIds[id] = match.telegramMessageId
                    updated++
                    continue
                }
                val fresh = when (kind) {
                    KIND_YOUTUBE -> b.optStringOrNull("youtubeVideoId")?.let { newSong(b, id, art, youtubeVideoId = it) }
                    KIND_ADDON -> b.optStringOrNull("addonId")?.let { addon -> b.optStringOrNull("addonTrackId")?.let { track ->
                        newSong(b, id, art).copy(addonId = addon, addonTrackId = track) } }
                    // Its old file id only marks it as a Telegram song: a fresh one is asked for before it plays.
                    KIND_TELEGRAM -> chatId?.takeIf { it in openChats }?.let { newSong(b, id, art, telegramFileId = b.optInt("telegramFileId", 1).takeIf { f -> f != 0 } ?: 1, chatId = it) }
                    // Back on the phone it came from, while the app may still read the file.
                    else -> b.optStringOrNull("localUri")?.takeIf { canRead(it) }?.let { newSong(b, id, art, localUri = it) }
                }
                if (fresh != null && songDao.insertIfAbsent(fresh) != -1L) {
                    songIds[id] = id
                    added++
                    continue
                }
                // Not addable (a song from the phone's storage, or its id is taken): any copy of
                // the same song in the library stands in for it.
                val other = byName.firstOrNull()
                if (other != null) {
                    songDao.update(mergeInto(other, b, art, keepSource = true))
                    songIds[id] = other.telegramMessageId
                    updated++
                } else if (kind == KIND_LOCAL) {
                    skipped++
                } else if (kind == KIND_TELEGRAM && !telegramReady) {
                    signedOut++
                } else if (kind == KIND_TELEGRAM && chatId !in openChats) {
                    gone++
                } else {
                    unplayable++
                }
            }

            // Edit Info's originals, for songs that don't have their own yet.
            val originalInfo = app.getSharedPreferences(ORIGINAL_INFO_PREFS, android.content.Context.MODE_PRIVATE)
            val originalArt = app.getSharedPreferences(ORIGINAL_ART_PREFS, android.content.Context.MODE_PRIVATE)
            val infoEdit = originalInfo.edit()
            val artEdit = originalArt.edit()
            for (i in 0 until songs.length()) {
                val b = songs.getJSONObject(i)
                val key = (songIds[b.getLong("id")] ?: continue).toString()
                b.optJSONObject("originalInfo")?.let { if (!originalInfo.contains(key)) infoEdit.putString(key, it.toString()) }
                val art = if (b.has("originalArt")) b.optString("originalArt") else restoredPath(b.optStringOrNull("originalArtFile"))
                if (art != null && !originalArt.contains(key)) artEdit.putString(key, art)
            }
            infoEdit.apply()
            artEdit.apply()

            // Lyrics, when the backup has them.
            root.optJSONArray("lyrics")?.let { lyrics ->
                for (i in 0 until lyrics.length()) {
                    val l = lyrics.getJSONObject(i)
                    val songId = songIds[l.getLong("id")] ?: continue
                    songDao.setLyrics(songId, l.optStringOrNull("plain")?.take(MAX_LYRICS_CHARS), l.optStringOrNull("synced")?.take(MAX_LYRICS_CHARS))
                }
            }

            // Playlists: one with the same name gets the backup's songs added; others are made.
            val existing = playlistDao.getAll().associateBy { it.name.trim().lowercase() }.toMutableMap()
            val playlistIds = HashMap<Long, Long>()
            val createdPlaylists = HashSet<Long>()
            val playlists = root.optJSONArray("playlists") ?: JSONArray()
            for (i in 0 until playlists.length()) {
                val b = playlists.getJSONObject(i)
                val name = b.getString("name")
                val cover = restoredPath(b.optStringOrNull("coverFile"))
                val coverSong = b.optLongOrNull("coverSongId")?.let { songIds[it] }
                val same = existing[name.trim().lowercase()]
                val playlistId = if (same != null) {
                    if (same.coverSongId == null && same.coverImagePath == null && (cover != null || coverSong != null)) {
                        playlistDao.setCover(same.id, if (cover != null) null else coverSong, cover)
                    }
                    playlistsMerged++
                    same.id
                } else {
                    val newId = playlistDao.insert(
                        PlaylistEntity(
                            name = name,
                            createdAtMillis = b.optLong("createdAt", System.currentTimeMillis()),
                            hiddenFromTracks = b.optBoolean("hiddenFromTracks"),
                            coverSongId = if (cover != null) null else coverSong,
                            coverImagePath = cover
                        )
                    )
                    existing[name.trim().lowercase()] = PlaylistEntity(id = newId, name = name)
                    createdPlaylists += newId
                    playlistsAdded++
                    newId
                }
                playlistIds[b.getLong("id")] = playlistId
                val entries = b.optJSONArray("songs") ?: JSONArray()
                for (j in 0 until entries.length()) {
                    val e = entries.getJSONObject(j)
                    val songId = songIds[e.getLong("id")] ?: continue
                    playlistDao.addSong(PlaylistSongCrossRef(playlistId, songId, e.optLong("addedAt", System.currentTimeMillis())))
                }
            }

            root.optJSONArray("pinnedYouTubePlaylists")?.let { pinned ->
                val have = db.importedPlaylistDao().getAll().mapTo(HashSet()) { it.browseId }
                for (i in 0 until pinned.length()) {
                    val p = pinned.getJSONObject(i)
                    if (p.getString("browseId") in have) continue
                    db.importedPlaylistDao().upsert(
                        ImportedPlaylistEntity(p.getString("browseId"), p.getString("title"), p.optStringOrNull("subtitle"),
                            p.optStringOrNull("thumbnailUrl"), p.optLong("addedAt", System.currentTimeMillis()))
                    )
                }
            }

            // Spotify imports: updating one later fills the restored playlist instead of a new one.
            root.optJSONObject("spotify")?.let { s ->
                s.optJSONArray("links")?.let { links ->
                    for (i in 0 until links.length()) {
                        val l = links.getJSONObject(i)
                        val playlistId = playlistIds[l.getLong("playlistId")] ?: continue
                        if (spotify.getLink(l.getString("sourceKey")) != null) continue
                        spotify.upsertLink(SpotifyLinkEntity(l.getString("sourceKey"), playlistId, l.getString("name"), l.optLong("lastImportedAt")))
                    }
                }
                s.optJSONArray("matches")?.let { matches ->
                    for (i in 0 until matches.length()) {
                        val m = matches.getJSONObject(i)
                        val songId = songIds[m.getLong("songId")] ?: continue
                        if (spotify.songIdFor(m.getString("trackId")) == null) spotify.saveMatch(SpotifyTrackMapEntity(m.getString("trackId"), songId))
                    }
                }
                s.optJSONArray("missing")?.let { missing ->
                    val rows = (0 until missing.length()).mapNotNull { i ->
                        val m = missing.getJSONObject(i)
                        val playlistId = playlistIds[m.getLong("playlistId")]?.takeIf { it in createdPlaylists } ?: return@mapNotNull null
                        SpotifyMissingEntity(playlistId = playlistId, spotifyTrackId = m.getString("trackId"), title = m.getString("title"),
                            artists = m.getString("artists"), album = m.optStringOrNull("album"), durationMs = m.optLong("durationMs"), orderAt = m.optLong("orderAt"))
                    }
                    if (rows.isNotEmpty()) spotify.insertMissing(rows)
                }
            }
        }

        // Small covers for list rows, for songs whose artwork came back.
        runCatching { app.musicRepository.backfillThumbnails() }
        RestoreResult(added, updated, skipped, signedOut, gone, unplayable, playlistsAdded, playlistsMerged)
    }

    /** [existing] is the backed-up song itself: same source, and for Telegram the same chat. */
    private fun sameSong(existing: SongEntity, kind: String, b: JSONObject, chatId: Long?): Boolean = when (kind) {
        KIND_YOUTUBE -> existing.youtubeVideoId != null && existing.youtubeVideoId == b.optStringOrNull("youtubeVideoId")
        KIND_ADDON -> existing.addonId != null && existing.addonId == b.optStringOrNull("addonId") &&
            existing.addonTrackId == b.optStringOrNull("addonTrackId")
        // Message ids repeat across chats: with a chat missing on either side, the names must match too.
        KIND_TELEGRAM -> kindOf(existing) == KIND_TELEGRAM && when {
            existing.resolvedChatId != null && chatId != null -> existing.resolvedChatId == chatId
            else -> existing.title.trim().equals(b.getString("title").trim(), ignoreCase = true) &&
                existing.artist.trim().equals(b.getString("artist").trim(), ignoreCase = true)
        }
        else -> existing.isLocalImport
    }

    /** [song] with the backup's info, likes and plays. [keepSource]: it's another copy of the
     * song, so its own album position and file details stay. */
    private fun mergeInto(song: SongEntity, b: JSONObject, art: String?, keepSource: Boolean = false): SongEntity {
        val newArt = art ?: song.albumArtUrl
        return song.copy(
            title = b.getString("title"),
            artist = b.getString("artist"),
            album = b.optStringOrNull("album") ?: song.album,
            albumArtUrl = newArt,
            thumbnailPath = if (newArt != song.albumArtUrl) null else song.thumbnailPath,
            isFavorite = song.isFavorite || b.optBoolean("favorite"),
            metadataEnriched = song.metadataEnriched || b.optBoolean("enriched"),
            addedAtMillis = minOf(song.addedAtMillis, b.optLong("addedAt", song.addedAtMillis)),
            lastPlayedAtMillis = maxOf(song.lastPlayedAtMillis, b.optLong("lastPlayedAt")),
            playCount = maxOf(song.playCount, b.optInt("playCount")),
            trackNumber = if (keepSource) song.trackNumber else b.optIntOrNull("track") ?: song.trackNumber,
            discNumber = if (keepSource) song.discNumber else b.optIntOrNull("disc") ?: song.discNumber
        )
    }

    private fun canRead(uri: String): Boolean = uri.startsWith("content://") &&
        runCatching { app.contentResolver.openFileDescriptor(Uri.parse(uri), "r")?.use { true } ?: false }.getOrDefault(false)

    private fun newSong(b: JSONObject, id: Long, art: String?, youtubeVideoId: String? = null, telegramFileId: Int = 0, chatId: Long? = null, localUri: String? = null) = SongEntity(
        telegramMessageId = id,
        telegramFileId = telegramFileId,
        title = b.getString("title"),
        artist = b.getString("artist"),
        album = b.optStringOrNull("album"),
        durationSeconds = b.optInt("duration"),
        albumArtUrl = art,
        isFavorite = b.optBoolean("favorite"),
        metadataEnriched = b.optBoolean("enriched") && art != null,
        addedAtMillis = b.optLong("addedAt", System.currentTimeMillis()),
        lastPlayedAtMillis = b.optLong("lastPlayedAt"),
        playCount = b.optInt("playCount"),
        youtubeVideoId = youtubeVideoId,
        resolvedChatId = chatId,
        sourceSizeBytes = b.optLong("sizeBytes"),
        sourceMime = b.optStringOrNull("mime"),
        localFilePath = localUri,
        isLocalImport = localUri != null,
        trackNumber = b.optIntOrNull("track"),
        discNumber = b.optIntOrNull("disc"),
        isrc = b.optStringOrNull("isrc")
    )

    private suspend fun work(label: String, restore: Boolean = false, source: Long? = null, block: suspend () -> String) {
        if (!running.tryLock()) return
        try {
            _status.value = Status(working = true, message = label, restore = restore, source = source)
            // A notification, and the app kept running if you leave it.
            runCatching { BackupService.start(app) }
            val message = runCatching { LibraryWork.run { withContext(Dispatchers.IO) { block() } } }
            _status.value = message.fold(
                { Status(message = it, restore = restore) },
                { Status(message = friendly(it), failed = true, restore = restore) }
            )
        } finally {
            running.unlock()
        }
    }

    /** Our own messages as they are; Telegram's and the system's in plain words. */
    private fun friendly(e: Throwable): String {
        val text = e.message.orEmpty()
        return when {
            e is LibraryResetException -> "Stopped, because the library was reset."
            e is com.abn3li.telemusic.data.telegram.TelegramNotSetUpException -> "Sign in to Telegram first."
            "CHAT_WRITE_FORBIDDEN" in text || "CHAT_ADMIN_REQUIRED" in text || "Have no write access" in text ->
                "You can't post in this channel. Pick another place."
            "Upload didn't finish" in text -> "The upload took too long. Try again."
            "Download stopped" in text -> "The backup stopped downloading. Try again."
            text.startsWith("TDLib error") -> "Telegram couldn't do that right now. Try again."
            e is java.io.IOException || e is org.json.JSONException -> "This file couldn't be read. Is it a TeleMusic backup?"
            e is IllegalStateException && text.isNotBlank() -> text
            else -> "Something went wrong. Try again."
        }
    }

    private fun countsText(songs: Int, playlists: Int) =
        "$songs ${if (songs == 1) "song" else "songs"} and $playlists ${if (playlists == 1) "playlist" else "playlists"}."

    private companion object {
        const val FORMAT = "telemusic-backup"
        const val VERSION = 1
        const val CAPTION = "#TeleMusicBackup"
        const val KEEP = 3
        const val LIBRARY_ENTRY = "library.json"
        const val ARTWORK_FOLDER = "artwork/"
        const val KIND_TELEGRAM = "telegram"
        const val KIND_YOUTUBE = "youtube"
        const val KIND_LOCAL = "local"
        const val KIND_ADDON = "addon"
        const val ORIGINAL_INFO_PREFS = "original_info"
        const val ORIGINAL_ART_PREFS = "original_artwork"

        fun kindOf(s: SongEntity) = when {
            s.isLocalImport -> KIND_LOCAL
            s.addonId != null -> KIND_ADDON
            s.youtubeVideoId != null && s.telegramFileId == 0 -> KIND_YOUTUBE
            else -> KIND_TELEGRAM
        }

        fun JSONObject.optStringOrNull(key: String): String? = if (has(key) && !isNull(key)) optString(key).takeIf { it.isNotEmpty() } else null
        fun JSONObject.optLongOrNull(key: String): Long? = if (has(key) && !isNull(key)) optLong(key) else null
        fun JSONObject.optIntOrNull(key: String): Int? = if (has(key) && !isNull(key)) optInt(key) else null
    }
}
