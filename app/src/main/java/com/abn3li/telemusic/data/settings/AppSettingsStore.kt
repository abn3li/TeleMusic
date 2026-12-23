package com.abn3li.telemusic.data.settings

import com.abn3li.telemusic.repository.LyricsTranslator

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Independent visibility of the original library feed and YouTube recommendations on Home. */
data class HomeFeeds(val telegram: Boolean = true, val youtube: Boolean = true)

/** Where a new playlist is made. */
enum class NewPlaylistPlace { ASK, YOUTUBE, PHONE }

/** Who can see a playlist made on YouTube; the names are YouTube's own. */
enum class PlaylistPrivacy { PRIVATE, UNLISTED, PUBLIC }

/** What's shared with the signed-in YouTube account. Everything is on at first. */
data class SyncSettings(
    val likes: Boolean = true,
    val unlikes: Boolean = true,
    val showPlaylists: Boolean = true,
    val editPlaylists: Boolean = true,
    val newPlaylists: NewPlaylistPlace = NewPlaylistPlace.ASK,
    val privacy: PlaylistPrivacy = PlaylistPrivacy.PRIVATE,
    val telegramLikes: Boolean = true,
    val telegramPlaylists: Boolean = true,
    val askFirst: Boolean = true,
    // Add to Library and Follow also save the album and subscribe to the artist on YouTube.
    val albumsArtists: Boolean = true
) {
    /** Playlists that aren't shown can't be changed either. */
    val playlistsEditable: Boolean get() = showPlaylists && editPlaylists
}

/** Now Playing visual effects the user can switch off in Settings. */
data class PlayerEffects(
    val lyricsBlur: Boolean = true,
    // Words lift as they're sung, and long-held words glow letter by letter.
    val lyricsWordMotion: Boolean = true,
    val animatedBackground: Boolean = true,
    val animatedCovers: Boolean = true,
    val animatedCoversOnMobileData: Boolean = false,
    // The Vinyl player style: the cover page shows the song on a spinning record.
    val vinylPlayer: Boolean = false
)

/** How songs leave the player untouched. Off plays through Android's mixer as usual. */
enum class BitPerfectMode { OFF, USB_ANDROID, USB_DIRECT, DAP_EXCLUSIVE }

/** How songs reach an external output (USB DAC, wired, Bluetooth). Both are off by default. */
data class AudioOutputSettings(
    val bitPerfect: BitPerfectMode = BitPerfectMode.OFF,
    val floatOutput: Boolean = false
)

/** How one song leads into the next. Off by default. */
data class CrossfadeSettings(
    val enabled: Boolean = false,
    val seconds: Int = 5,
    // A short fade on Next and Previous.
    val onSkip: Boolean = true,
    // Songs of one album follow each other as they were made to.
    val keepAlbums: Boolean = true
) {
    companion object { val LENGTHS = 1..12 }
}

enum class DnsResolver(
    val displayName: String,
    val source: String,
    val dnsIps: String,
    val description: String
) {
    SYSTEM("System Default", "ISP", "", "Uses default network/ISP DNS"),
    CLOUDFLARE("Cloudflare (1.1.1.1)", "Telegram X", "1.1.1.1,1.0.0.1", "Fast, private global DNS resolver"),
    GOOGLE("Google Public (8.8.8.8)", "Telegram X", "8.8.8.8,8.8.4.4", "High-availability global DNS"),
    SHECAN("Shecan Anti-Censorship", "Nagram X", "178.22.122.100,185.51.200.2", "Bypasses site censorship"),
    FOUR_OH_THREE("403.online Anti-Censorship", "Nagram X", "10.202.10.202,10.202.10.102", "Bypasses domain restrictions"),
    ELECTRO("ElectroTM DNS", "Nagram X", "78.157.42.100,78.157.42.101", "Electro anti-filter DNS"),
    ADGUARD("AdGuard DNS", "Telegram", "94.140.14.14,94.140.15.15", "Secure DNS with tracking protection"),
    QUAD9("Quad9 DNS", "Telegram", "9.9.9.9,149.112.112.112", "Privacy-focused secure DNS"),
    OPENDNS("Cisco OpenDNS", "Telegram", "208.67.222.222,208.67.220.220", "Reliable Cisco DNS resolver"),
    CUSTOM("Custom DNS", "Custom", "", "Specify your own custom DNS server IPs")
}

data class ProxySettings(
    val enabled: Boolean = false,
    val server: String = "",
    val port: Int = 443,
    val secret: String = "",
    val type: String = "MTPROTO"
)

/** Plain (non-encrypted) settings - nothing sensitive lives here. */
class AppSettingsStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    init {
        // Left by the old Translate switch that applied to every song.
        if (prefs.contains("lyrics_translation_on")) prefs.edit().remove("lyrics_translation_on").apply()
        // The DNS used to do nothing, so everyone had Cloudflare set without choosing it. Now that
        // it's used for real, everyone starts once from the phone's own DNS and picks from there.
        if (!prefs.getBoolean(KEY_DNS_RESET_DONE, false))
            prefs.edit().remove(KEY_DNS_RESOLVER).remove(KEY_CUSTOM_DNS_IPS).putBoolean(KEY_DNS_RESET_DONE, true).apply()
    }

    val proxySettings: ProxySettings
        get() = ProxySettings(proxyEnabled, proxyServer, proxyPort, proxySecret)

    var dnsResolver: DnsResolver
        get() {
            val name = prefs.getString(KEY_DNS_RESOLVER, DnsResolver.SYSTEM.name) ?: DnsResolver.SYSTEM.name
            return runCatching { DnsResolver.valueOf(name) }.getOrDefault(DnsResolver.SYSTEM)
        }
        // Read on every web look-up (see AppDns), so a change applies at once.
        set(value) {
            prefs.edit().putString(KEY_DNS_RESOLVER, value.name).commit()
        }

    var customDnsIps: String
        get() = prefs.getString(KEY_CUSTOM_DNS_IPS, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_CUSTOM_DNS_IPS, value.trim()).commit()
        }

    var proxyEnabled: Boolean
        get() = prefs.getBoolean(KEY_PROXY_ENABLED, false)
        set(value) {
            prefs.edit().putBoolean(KEY_PROXY_ENABLED, value).apply()
        }

    var proxyServer: String
        get() = prefs.getString(KEY_PROXY_SERVER, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_PROXY_SERVER, value).apply()
        }

    var proxyPort: Int
        get() = prefs.getInt(KEY_PROXY_PORT, 443)
        set(value) {
            prefs.edit().putInt(KEY_PROXY_PORT, value).apply()
        }

    var proxySecret: String
        get() = prefs.getString(KEY_PROXY_SECRET, "") ?: ""
        set(value) {
            prefs.edit().putString(KEY_PROXY_SECRET, value).apply()
        }

    fun updateProxy(enabled: Boolean, server: String, port: Int, secret: String) {
        prefs.edit()
            .putBoolean(KEY_PROXY_ENABLED, enabled)
            .putString(KEY_PROXY_SERVER, server.trim())
            .putInt(KEY_PROXY_PORT, port)
            .putString(KEY_PROXY_SECRET, secret.trim())
            .apply()
    }

    /** Whether sync auto-fetches missing metadata/lyrics/artwork. Default ON. */
    var enrichMetadataOnSync: Boolean
        get() = prefs.getBoolean(KEY_ENRICH, true)
        set(value) = prefs.edit().putBoolean(KEY_ENRICH, value).apply()

    /** Max size of the AUTOMATIC streaming cache only - explicit downloads are never capped.
     * -1 means "Unlimited". Default 2GB. */
    var maxCacheSizeBytes: Long
        get() = prefs.getLong(KEY_CACHE_LIMIT, DEFAULT_CACHE_LIMIT)
        set(value) = prefs.edit().putLong(KEY_CACHE_LIMIT, value).apply()

    /** Last synced channel ID - used to look up fresh file IDs from TDLib if a song's fileId expires. */
    var lastSyncedChatId: Long
        get() = prefs.getLong(KEY_LAST_CHAT_ID, 0L)
        set(value) = prefs.edit().putLong(KEY_LAST_CHAT_ID, value).apply()

    /** Where library backups go: "telegram" (Saved Messages or [backupChatId]) or "file". */
    var backupDestination: String
        get() = prefs.getString("backup_destination", "telegram") ?: "telegram"
        set(value) = prefs.edit().putString("backup_destination", value).apply()

    /** The channel backups are sent to; 0 = Saved Messages. */
    var backupChatId: Long
        get() = prefs.getLong("backup_chat_id", 0L)
        set(value) = prefs.edit().putLong("backup_chat_id", value).apply()

    var backupChatTitle: String?
        get() = prefs.getString("backup_chat_title", null)
        set(value) = prefs.edit().putString("backup_chat_title", value).apply()

    var backupIncludeLyrics: Boolean
        get() = prefs.getBoolean("backup_include_lyrics", false)
        set(value) = prefs.edit().putBoolean("backup_include_lyrics", value).apply()

    var backupIncludeArtwork: Boolean
        get() = prefs.getBoolean("backup_include_artwork", true)
        set(value) = prefs.edit().putBoolean("backup_include_artwork", value).apply()

    var lastBackupAtMillis: Long
        get() = prefs.getLong("last_backup_at", 0L)
        set(value) = prefs.edit().putLong("last_backup_at", value).apply()

    /** The newest song seen on a chat's page; songs after it show as New next time. 0 = never opened. */
    fun chatSongsSeenUpTo(chatId: Long): Long = prefs.getLong("chat_songs_seen_$chatId", 0L)
    fun setChatSongsSeenUpTo(chatId: Long, messageId: Long) = prefs.edit().putLong("chat_songs_seen_$chatId", messageId).apply()

    /** A SAF tree the user picked (via ACTION_OPEN_DOCUMENT_TREE) to keep a visible, real copy
     * of every explicit download in shared/media storage - separate from the app-private copy
     * every download also keeps for playback (see MusicRepository's own doc on why both exist).
     * Null until the user has picked one, either from the YouTube download screen's first-run
     * prompt or from Settings directly. */
    var downloadFolderUri: String?
        get() = prefs.getString(KEY_DOWNLOAD_FOLDER_URI, null)
        set(value) = prefs.edit().putString(KEY_DOWNLOAD_FOLDER_URI, value).apply()

    /** Whether the user has answered "where should downloads go?" (app storage or a folder).
     * Someone who already set a folder before this existed counts as having chosen. */
    var downloadLocationChosen: Boolean
        get() = prefs.getBoolean(KEY_DOWNLOAD_LOCATION_CHOSEN, downloadFolderUri != null)
        set(value) = prefs.edit().putBoolean(KEY_DOWNLOAD_LOCATION_CHOSEN, value).apply()

    /** The one-time "keep only the folder copy" cleanup for downloads made before single-copy
     * downloads existed has run. */
    var singleCopyMigrationDone: Boolean
        get() = prefs.getBoolean(KEY_SINGLE_COPY_DONE, false)
        set(value) = prefs.edit().putBoolean(KEY_SINGLE_COPY_DONE, value).apply()

    /** Lyrics songs already had were copied into the lyrics cache (a one-time step). */
    var lyricsCacheBackfilled: Boolean
        get() = prefs.getBoolean(KEY_LYRICS_CACHE_BACKFILLED, false)
        set(value) = prefs.edit().putBoolean(KEY_LYRICS_CACHE_BACKFILLED, value).apply()

    /** Thumbnails marked failed while the phone was merely offline got their one retry. */
    var failedThumbnailsRetried: Boolean
        get() = prefs.getBoolean("failed_thumbnails_retried", false)
        set(value) = prefs.edit().putBoolean("failed_thumbnails_retried", value).apply()

    /** The one-time upgrade of saved 120 px YouTube artwork links to the sharp size has run. */
    var youTubeArtworkUpgraded: Boolean
        get() = prefs.getBoolean(KEY_YT_ARTWORK_UPGRADED, false)
        set(value) = prefs.edit().putBoolean(KEY_YT_ARTWORK_UPGRADED, value).apply()

    /** YouTube songs saved before albums were filled in got theirs (a one-time step). */
    var youTubeAlbumsAssigned: Boolean
        get() = prefs.getBoolean("youtube_albums_assigned", false)
        set(value) = prefs.edit().putBoolean("youtube_albums_assigned", value).apply()

    /** Songs left behind by playlists deleted before deleting a playlist removed them were
     * cleared (a one-time step). */
    var deletedPlaylistSongsCleared: Boolean
        get() = prefs.getBoolean("deleted_playlist_songs_cleared", false)
        set(value) = prefs.edit().putBoolean("deleted_playlist_songs_cleared", value).apply()

    /** Versions before the hello screens showed Android's permission pop-ups on first launch
     * and set this - it's now only read to tell those existing users apart (see onboardingDone). */
    var permissionsRequested: Boolean
        get() = prefs.getBoolean(KEY_PERMISSIONS_REQUESTED, false)
        set(value) = prefs.edit().putBoolean(KEY_PERMISSIONS_REQUESTED, value).apply()

    /** The first-start hello screens (OnboardingScreen) were finished. Anyone who already used
     * an older version counts as done, so they never see them: 2.1 set permissionsRequested, and
     * older versions left a download location or a synced chat behind. (Saved Telegram login
     * details, kept elsewhere, count too - see TgMusicNavGraph.) */
    var onboardingDone: Boolean
        get() = prefs.getBoolean(KEY_ONBOARDING_DONE, permissionsRequested || downloadLocationChosen || lastSyncedChatId != 0L)
        set(value) = prefs.edit().putBoolean(KEY_ONBOARDING_DONE, value).apply()

    // The three smart (dynamic) playlists' own "Hide from tracks" button - Liked/Telegram/
    // Downloaded aren't real PlaylistEntity rows (see SmartPlaylistKind's own doc), just a
    // different filter over the same songs table, so their own hidden-from-tracks flag lives
    // here instead of on a playlist row. Default OFF for all three (Tracks shows everything,
    // same as before this existed).
    var hideLikedFromTracks: Boolean
        get() = prefs.getBoolean(KEY_HIDE_LIKED, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_LIKED, value).apply()

    var hideTelegramFromTracks: Boolean
        get() = prefs.getBoolean(KEY_HIDE_TELEGRAM, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_TELEGRAM, value).apply()

    /** Playlists pinned to the Library page, in pin order: "p:<id>" for a playlist, "s:<KIND>"
     * for a smart playlist (Liked/Telegram/Downloaded). */
    var pinnedPlaylists: List<String>
        get() = prefs.getString(KEY_PINNED_PLAYLISTS, "").orEmpty().split(',').filter { it.isNotBlank() }
        set(value) = prefs.edit().putString(KEY_PINNED_PLAYLISTS, value.joinToString(",")).apply()

    /** A library reset is running. Still set at start: the app was closed before it finished, so
     * it's finished then. Written at once, as the app may be closed any moment. */
    var libraryResetPending: Boolean
        get() = prefs.getBoolean("library_reset_pending", false)
        set(value) { prefs.edit().putBoolean("library_reset_pending", value).commit() }

    /** Set once the Library's default pins (Songs, Liked, Telegram, Downloads) have been added. */
    var defaultPinsAdded: Boolean
        get() = prefs.getBoolean("default_pins_added", false)
        set(value) = prefs.edit().putBoolean("default_pins_added", value).apply()

    /** Songs page's A–Z index strip, toggled from its ••• menu. Off by default. */
    var showSongIndex: Boolean
        get() = prefs.getBoolean(KEY_SHOW_SONG_INDEX, false)
        set(value) = prefs.edit().putBoolean(KEY_SHOW_SONG_INDEX, value).apply()

    /** Which songs the Songs page shows (its ••• menu's Show): a SongsFilter name. */
    var songsFilter: String
        get() = prefs.getString("songs_filter", "ALL") ?: "ALL"
        set(value) = prefs.edit().putString("songs_filter", value).apply()

    var hideDownloadedFromTracks: Boolean
        get() = prefs.getBoolean(KEY_HIDE_DOWNLOADED, false)
        set(value) = prefs.edit().putBoolean(KEY_HIDE_DOWNLOADED, value).apply()

    /** YouTube downloads made on purpose although the library had the song in better quality:
     * never replaced by that other copy (see MusicRepository.mergeCrossSourceDuplicates). */
    var keepBothSongIds: Set<Long>
        get() = prefs.getStringSet("keep_both_song_ids", emptySet()).orEmpty().mapNotNull { it.toLongOrNull() }.toSet()
        set(value) = prefs.edit().putStringSet("keep_both_song_ids", value.map { it.toString() }.toSet()).apply()

    /** Lyrics sources switched off in Settings (LyricsProvider names); the rest are searched. */
    var lyricsSourcesOff: Set<String>
        get() = prefs.getStringSet(KEY_LYRICS_SOURCES_OFF, emptySet()).orEmpty().toSet()
        set(value) = prefs.edit().putStringSet(KEY_LYRICS_SOURCES_OFF, value).apply()

    // Lyrics translation: the feature itself and the language (Settings). Flows, so the open
    // player follows a change at once.
    private val _lyricsTranslationEnabled = MutableStateFlow(prefs.getBoolean(KEY_LYRICS_TRANSLATION_ENABLED, true))
    val lyricsTranslationEnabled: StateFlow<Boolean> = _lyricsTranslationEnabled

    fun setLyricsTranslationEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_LYRICS_TRANSLATION_ENABLED, enabled).apply()
        _lyricsTranslationEnabled.value = enabled
    }

    // Settings > Appearance > Font: the phone's own font in place of the app's.
    private val _phoneFont = MutableStateFlow(prefs.getBoolean(KEY_PHONE_FONT, false))
    val phoneFont: StateFlow<Boolean> = _phoneFont

    fun setPhoneFont(on: Boolean) {
        prefs.edit().putBoolean(KEY_PHONE_FONT, on).apply()
        _phoneFont.value = on
    }

    private val _lyricsTranslationLanguage = MutableStateFlow(
        prefs.getString(KEY_LYRICS_TRANSLATION_LANGUAGE, null) ?: LyricsTranslator.DEFAULT_LANGUAGE
    )
    val lyricsTranslationLanguage: StateFlow<String> = _lyricsTranslationLanguage

    fun setLyricsTranslationLanguage(code: String) {
        prefs.edit().putString(KEY_LYRICS_TRANSLATION_LANGUAGE, code).apply()
        _lyricsTranslationLanguage.value = code
    }

    // Dark, Light or follow the phone. A flow so the whole app recolours the moment it changes.
    private val _themeMode = MutableStateFlow(
        runCatching { ThemeMode.valueOf(prefs.getString(KEY_THEME_MODE, null) ?: ThemeMode.DARK.name) }.getOrDefault(ThemeMode.DARK)
    )
    val themeMode: StateFlow<ThemeMode> = _themeMode

    fun setThemeMode(mode: ThemeMode) {
        prefs.edit().putString(KEY_THEME_MODE, mode.name).apply()
        _themeMode.value = mode
    }

    // A flow rather than plain getters: the player is mounted once at the nav root and has to
    // react the moment one of these is flipped in Settings.
    private val _playerEffects = MutableStateFlow(
        PlayerEffects(
            lyricsBlur = prefs.getBoolean(KEY_LYRICS_BLUR, true),
            lyricsWordMotion = prefs.getBoolean(KEY_LYRICS_WORD_MOTION, true),
            animatedBackground = prefs.getBoolean(KEY_ANIMATED_BACKGROUND, true),
            animatedCovers = prefs.getBoolean(KEY_ANIMATED_COVERS, true),
            animatedCoversOnMobileData = prefs.getBoolean(KEY_ANIMATED_COVERS_MOBILE, false),
            vinylPlayer = prefs.getBoolean(KEY_VINYL_PLAYER, false)
        )
    )
    val playerEffects: StateFlow<PlayerEffects> = _playerEffects

    fun updatePlayerEffects(transform: (PlayerEffects) -> PlayerEffects) {
        val updated = transform(_playerEffects.value)
        prefs.edit()
            .putBoolean(KEY_LYRICS_BLUR, updated.lyricsBlur)
            .putBoolean(KEY_LYRICS_WORD_MOTION, updated.lyricsWordMotion)
            .putBoolean(KEY_ANIMATED_BACKGROUND, updated.animatedBackground)
            .putBoolean(KEY_ANIMATED_COVERS, updated.animatedCovers)
            .putBoolean(KEY_ANIMATED_COVERS_MOBILE, updated.animatedCoversOnMobileData)
            .putBoolean(KEY_VINYL_PLAYER, updated.vinylPlayer)
            .apply()
        _playerEffects.value = updated
    }

    // Read by the audio sink each time a song starts, so a change applies from the next song.
    private val _audioOutput = MutableStateFlow(AudioOutputSettings(
        bitPerfect = runCatching { BitPerfectMode.valueOf(prefs.getString(KEY_BIT_PERFECT, null) ?: "OFF") }.getOrDefault(BitPerfectMode.OFF),
        floatOutput = prefs.getBoolean(KEY_FLOAT_OUTPUT, false)
    ))
    val audioOutput: StateFlow<AudioOutputSettings> = _audioOutput

    fun updateAudioOutput(transform: (AudioOutputSettings) -> AudioOutputSettings) {
        val updated = transform(_audioOutput.value)
        prefs.edit().putString(KEY_BIT_PERFECT, updated.bitPerfect.name)
            .putBoolean(KEY_FLOAT_OUTPUT, updated.floatOutput).apply()
        _audioOutput.value = updated
    }

    private val _crossfade = MutableStateFlow(CrossfadeSettings(
        enabled = prefs.getBoolean(KEY_CROSSFADE, false),
        seconds = prefs.getInt(KEY_CROSSFADE_SECONDS, 5).coerceIn(CrossfadeSettings.LENGTHS),
        onSkip = prefs.getBoolean(KEY_CROSSFADE_SKIP, true),
        keepAlbums = prefs.getBoolean(KEY_CROSSFADE_ALBUMS, true)
    ))
    val crossfade: StateFlow<CrossfadeSettings> = _crossfade

    fun updateCrossfade(transform: (CrossfadeSettings) -> CrossfadeSettings) {
        val updated = transform(_crossfade.value)
        prefs.edit().putBoolean(KEY_CROSSFADE, updated.enabled)
            .putInt(KEY_CROSSFADE_SECONDS, updated.seconds)
            .putBoolean(KEY_CROSSFADE_SKIP, updated.onSkip)
            .putBoolean(KEY_CROSSFADE_ALBUMS, updated.keepAlbums).apply()
        _crossfade.value = updated
    }

    private val _volumeNormalization = MutableStateFlow(prefs.getBoolean(KEY_VOLUME_NORMALIZATION, false))
    val volumeNormalization: StateFlow<Boolean> = _volumeNormalization

    fun setVolumeNormalization(on: Boolean) {
        prefs.edit().putBoolean(KEY_VOLUME_NORMALIZATION, on).apply()
        _volumeNormalization.value = on
    }

    // Each output (the speaker, one pair of headphones, a DAC) keeps its own sound.
    private val _equalizers = MutableStateFlow(
        prefs.all.entries.filter { it.key.startsWith(KEY_EQUALIZER) }
            .associate { it.key.removePrefix(KEY_EQUALIZER) to EqualizerSettings.decode(it.value.toString()) }
    )
    val equalizers: StateFlow<Map<String, EqualizerSettings>> = _equalizers

    /** Heard at once; [save] can wait until the finger lifts. */
    fun updateEqualizer(output: String, save: Boolean = true, transform: (EqualizerSettings) -> EqualizerSettings) {
        val updated = transform(_equalizers.value[output] ?: EqualizerSettings())
        if (save) prefs.edit().putString(KEY_EQUALIZER + output, updated.encode()).apply()
        _equalizers.value = _equalizers.value + (output to updated)
    }

    private val _homeFeeds = MutableStateFlow(HomeFeeds(
        telegram = prefs.getBoolean(KEY_HOME_TELEGRAM, true),
        youtube = prefs.getBoolean(KEY_HOME_YOUTUBE, true)
    ))
    val homeFeeds: StateFlow<HomeFeeds> = _homeFeeds

    fun updateHomeFeeds(transform: (HomeFeeds) -> HomeFeeds) {
        val updated = transform(_homeFeeds.value)
        prefs.edit().putBoolean(KEY_HOME_TELEGRAM, updated.telegram)
            .putBoolean(KEY_HOME_YOUTUBE, updated.youtube).apply()
        _homeFeeds.value = updated
    }

    private val _sync = MutableStateFlow(SyncSettings().let { base ->
        SyncSettings(
            likes = prefs.getBoolean("sync2_likes", base.likes),
            unlikes = prefs.getBoolean("sync2_unlikes", base.unlikes),
            showPlaylists = prefs.getBoolean("sync2_show_playlists", base.showPlaylists),
            editPlaylists = prefs.getBoolean("sync2_edit_playlists", base.editPlaylists),
            newPlaylists = runCatching { NewPlaylistPlace.valueOf(prefs.getString("sync_new_playlists", null).orEmpty()) }.getOrDefault(base.newPlaylists),
            privacy = runCatching { PlaylistPrivacy.valueOf(prefs.getString("sync_playlist_privacy", null).orEmpty()) }.getOrDefault(base.privacy),
            telegramLikes = prefs.getBoolean("sync2_telegram_likes", base.telegramLikes),
            telegramPlaylists = prefs.getBoolean("sync2_telegram_playlists", base.telegramPlaylists),
            askFirst = prefs.getBoolean("sync2_ask_first", base.askFirst),
            albumsArtists = prefs.getBoolean("sync2_albums_artists", base.albumsArtists)
        )
    })
    val sync: StateFlow<SyncSettings> = _sync

    fun updateSync(transform: (SyncSettings) -> SyncSettings) {
        val updated = transform(_sync.value)
        prefs.edit().putBoolean("sync2_likes", updated.likes)
            .putBoolean("sync2_unlikes", updated.unlikes)
            .putBoolean("sync2_show_playlists", updated.showPlaylists)
            .putBoolean("sync2_edit_playlists", updated.editPlaylists)
            .putString("sync_new_playlists", updated.newPlaylists.name)
            .putString("sync_playlist_privacy", updated.privacy.name)
            .putBoolean("sync2_telegram_likes", updated.telegramLikes)
            .putBoolean("sync2_telegram_playlists", updated.telegramPlaylists)
            .putBoolean("sync2_ask_first", updated.askFirst)
            .putBoolean("sync2_albums_artists", updated.albumsArtists).apply()
        _sync.value = updated
    }

    // What was last searched for, newest first; Search shows them while its field is empty.
    // Written only when a search is committed (the keyboard's Search key, or a result opened).
    private val _recentSearches = MutableStateFlow(
        prefs.getString(KEY_RECENT_SEARCHES, "").orEmpty().split('\n').filter { it.isNotBlank() }
    )
    val recentSearches: StateFlow<List<String>> = _recentSearches

    fun addRecentSearch(query: String) {
        val text = query.trim().replace('\n', ' ')
        if (text.isEmpty() || _recentSearches.value.firstOrNull() == text) return
        saveRecentSearches((listOf(text) + _recentSearches.value.filterNot { it.equals(text, true) }).take(MAX_RECENT_SEARCHES))
    }

    fun removeRecentSearch(query: String) = saveRecentSearches(_recentSearches.value - query)

    fun clearRecentSearches() = saveRecentSearches(emptyList())

    private fun saveRecentSearches(values: List<String>) {
        prefs.edit().putString(KEY_RECENT_SEARCHES, values.joinToString("\n")).apply()
        _recentSearches.value = values
    }

    companion object {
        private const val KEY_RECENT_SEARCHES = "recent_searches"
        private const val MAX_RECENT_SEARCHES = 8
        private const val KEY_LYRICS_SOURCES_OFF = "lyrics_sources_off"
        private const val KEY_LYRICS_TRANSLATION_ENABLED = "lyrics_translation_enabled"
        private const val KEY_PHONE_FONT = "phone_font"
        private const val KEY_LYRICS_TRANSLATION_LANGUAGE = "lyrics_translation_language"
        private const val KEY_HOME_TELEGRAM = "home_feed_telegram"
        private const val KEY_HOME_YOUTUBE = "home_feed_youtube"
        private const val KEY_BIT_PERFECT = "audio_bit_perfect_mode"
        private const val KEY_EQUALIZER = "equalizer:"
        private const val KEY_CROSSFADE = "crossfade"
        private const val KEY_CROSSFADE_SECONDS = "crossfade_seconds"
        private const val KEY_CROSSFADE_SKIP = "crossfade_skip"
        private const val KEY_CROSSFADE_ALBUMS = "crossfade_albums"
        private const val KEY_VOLUME_NORMALIZATION = "volume_normalization"
        private const val KEY_FLOAT_OUTPUT = "audio_float_output"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_LYRICS_BLUR = "player_lyrics_blur"
        private const val KEY_LYRICS_WORD_MOTION = "player_lyrics_word_motion"
        private const val KEY_ANIMATED_BACKGROUND = "player_animated_background"
        private const val KEY_ANIMATED_COVERS = "player_animated_covers"
        private const val KEY_ANIMATED_COVERS_MOBILE = "player_animated_covers_mobile"
        private const val KEY_VINYL_PLAYER = "player_vinyl"
        private const val KEY_DNS_RESOLVER = "dns_resolver"
        private const val KEY_CUSTOM_DNS_IPS = "custom_dns_ips"
        private const val KEY_DNS_RESET_DONE = "dns_reset_to_system_v1"
        private const val KEY_PROXY_ENABLED = "proxy_enabled"
        private const val KEY_PROXY_SERVER = "proxy_server"
        private const val KEY_PROXY_PORT = "proxy_port"
        private const val KEY_PROXY_SECRET = "proxy_secret"
        private const val KEY_ENRICH = "enrich_metadata_on_sync"
        private const val KEY_CACHE_LIMIT = "max_cache_size_bytes"
        private const val KEY_LAST_CHAT_ID = "last_synced_chat_id"
        private const val KEY_DOWNLOAD_FOLDER_URI = "download_folder_uri"
        private const val KEY_DOWNLOAD_LOCATION_CHOSEN = "download_location_chosen"
        private const val KEY_SINGLE_COPY_DONE = "single_copy_migration_done"
        private const val KEY_PERMISSIONS_REQUESTED = "permissions_requested"
        private const val KEY_ONBOARDING_DONE = "onboarding_done"
        private const val KEY_YT_ARTWORK_UPGRADED = "yt_artwork_upgraded"
        // v2: the first key was too loose (see MusicRepository.backfillLyricsCache).
        private const val KEY_LYRICS_CACHE_BACKFILLED = "lyrics_cache_backfilled_v2"
        private const val KEY_HIDE_LIKED = "hide_liked_from_tracks"
        private const val KEY_HIDE_TELEGRAM = "hide_telegram_from_tracks"
        private const val KEY_HIDE_DOWNLOADED = "hide_downloaded_from_tracks"
        private const val KEY_SHOW_SONG_INDEX = "show_song_index"
        private const val KEY_PINNED_PLAYLISTS = "pinned_playlists"
        const val UNLIMITED = -1L
        const val DEFAULT_CACHE_LIMIT = 2L * 1024 * 1024 * 1024 // 2GB

        val CACHE_PRESETS = listOf(
            "500 MB" to 500L * 1024 * 1024,
            "1 GB" to 1L * 1024 * 1024 * 1024,
            "2 GB" to 2L * 1024 * 1024 * 1024,
            "5 GB" to 5L * 1024 * 1024 * 1024,
            "Unlimited" to UNLIMITED
        )

        fun parseTelegramProxyUrl(input: String): ProxySettings? {
            val trimmed = input.trim()
            if (!trimmed.contains("server=") || !trimmed.contains("port=")) return null

            val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
            val server = uri.getQueryParameter("server") ?: return null
            val port = uri.getQueryParameter("port")?.toIntOrNull() ?: 443
            val secret = uri.getQueryParameter("secret") ?: ""

            return ProxySettings(enabled = true, server = server, port = port, secret = secret)
        }
    }
}

/** Settings > Appearance. Dark is the default, as the app always looked. */
enum class ThemeMode(val label: String) { DARK("Dark"), LIGHT("Light"), SYSTEM("System") }
