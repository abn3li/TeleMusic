package com.abn3li.telemusic

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.abn3li.telemusic.data.download.MediaFolderExporter
import com.abn3li.telemusic.data.download.YtDlpRepository
import com.abn3li.telemusic.data.local.AppDatabase
import com.abn3li.telemusic.data.settings.AppSettingsStore
import com.abn3li.telemusic.data.telegram.TdlibManager
import com.abn3li.telemusic.data.telegram.TelegramCredentialsStore
import com.abn3li.telemusic.playback.PlaybackController
import com.abn3li.telemusic.playback.PlaybackQueue
import com.abn3li.telemusic.repository.LocalAudioImporter
import com.abn3li.telemusic.repository.LyricsRepository
import com.abn3li.telemusic.repository.LyricsTranslator
import com.abn3li.telemusic.repository.MetadataRepository
import com.abn3li.telemusic.repository.MusicRepository
import com.abn3li.telemusic.repository.ThumbnailGenerator
import com.abn3li.telemusic.repository.LibraryWork
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class TgMusicApp : Application(), ImageLoaderFactory {
    val flacUpgradeStore by lazy { com.abn3li.telemusic.data.quality.FlacUpgradeStore(this) }
    val addons by lazy { com.abn3li.telemusic.data.addons.AddonRepository(this) }
    internal val flacCache by lazy { com.abn3li.telemusic.data.quality.FlacCache(java.io.File(filesDir, "flac_cache")) }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    val audioOutput by lazy { com.abn3li.telemusic.playback.AudioOutputRouter(
        this, settingsStore.audioOutput, settingsStore.equalizers, settingsStore.volumeNormalization, loudness) }
    val loudness by lazy { com.abn3li.telemusic.playback.LoudnessStore(java.io.File(filesDir, "loudness.txt"), workScope) }
    val youtubeAudioCache by lazy { com.abn3li.telemusic.playback.YouTubeAudioCache(this) }
    val animatedCovers by lazy { com.abn3li.telemusic.data.animatedcover.AnimatedCoverRepository(this) }
    val sleepTimer = com.abn3li.telemusic.playback.SleepTimer()
    val libraryBackup by lazy { com.abn3li.telemusic.repository.LibraryBackup(this) }
    lateinit var tdlibManager: TdlibManager; private set
    lateinit var musicRepository: MusicRepository; private set
    lateinit var lyricsTranslator: LyricsTranslator; private set
    lateinit var spotifyImporter: com.abn3li.telemusic.repository.SpotifyImporter; private set
    lateinit var spotifyAccount: com.abn3li.telemusic.data.spotify.SpotifyAccount; private set
    lateinit var spotifyDao: com.abn3li.telemusic.data.local.SpotifyDao; private set
    lateinit var downloadGate: com.abn3li.telemusic.data.settings.DownloadLocationGate; private set
    lateinit var credentialsStore: TelegramCredentialsStore; private set
    lateinit var settingsStore: AppSettingsStore; private set
    lateinit var playbackQueue: PlaybackQueue; private set
    lateinit var playbackController: PlaybackController; private set
    lateinit var ytDlpRepository: YtDlpRepository; private set
    lateinit var discoveryRepository: com.abn3li.telemusic.repository.DiscoveryRepository; private set

    val youtubeAccount: com.abn3li.telemusic.data.youtube.YouTubeAccount by lazy {
        com.abn3li.telemusic.data.youtube.YouTubeAccount(this) {
            // Invalidate before the new account state reaches any screen.
            youtubeWebSession.forget()
            if (::discoveryRepository.isInitialized) discoveryRepository.forgetAccountContent()
            // Songs are looked up as you too: age-restricted songs, and Premium's audio when you have it.
            com.abn3li.telemusic.data.youtube.stream.NativeStreamResolver.setAccount(youtubeAccount.playbackAccount())
        }
    }

    /** What music.youtube.com says about the signed-in session - read once, on the first listen
     * reported (see YouTubeWebSession). */
    internal val youtubeWebSession: com.abn3li.telemusic.data.youtube.YouTubeWebSession by lazy {
        com.abn3li.telemusic.data.youtube.YouTubeWebSession({ session -> youtubeAccount.authHeadersForSession(session) })
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    /** For work a screen starts that must finish even if the screen closes - a YouTube download
     * or a playlist Import to Library. (Main thread, like a ViewModel's own scope.) */
    val workScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    /** Likes and playlists that belong to the signed-in YouTube account. */
    val youtubeLibrary by lazy { com.abn3li.telemusic.data.youtube.YouTubeLibrary(this, appScope) }

    override fun onCreate() {
        super.onCreate()
        if (com.abn3li.telemusic.crash.CrashReporter.isCrashProcess()) return
        // The song-link token's WebView runs on its own; nothing else of the app starts there.
        if (isTokenProcess()) {
            android.webkit.WebView.setDataDirectorySuffix("potoken")
            // Its requests go through the DNS picked in Settings too.
            val settings = AppSettingsStore(this)
            com.abn3li.telemusic.data.network.AppDns.settings = { settings.dnsResolver to settings.customDnsIps }
            return
        }
        com.abn3li.telemusic.data.youtube.stream.NativeStreamResolver.init(this)
        com.abn3li.telemusic.data.settings.DataSaver.init(this)
        com.abn3li.telemusic.data.settings.OfflineMode.init(this)
        com.abn3li.telemusic.ui.library.ArtworkTints.init(this)
        com.abn3li.telemusic.playback.SabrSessions.tempDirectory = cacheDir
        com.abn3li.telemusic.playback.SabrSessions.store = { videoId, itag, capture ->
            youtubeAudioCache.storeComplete(videoId, itag, capture)
        }
        com.abn3li.telemusic.crash.CrashReporter.install(this)
        val db = AppDatabase.get(this)
        credentialsStore = TelegramCredentialsStore(this)
        settingsStore = AppSettingsStore(this)
        com.abn3li.telemusic.data.network.AppDns.settings = { settingsStore.dnsResolver to settingsStore.customDnsIps }
        downloadGate = com.abn3li.telemusic.data.settings.DownloadLocationGate(settingsStore)
        tdlibManager = TdlibManager(this)
        playbackQueue = PlaybackQueue()
        playbackController = PlaybackController(this)
        playbackController.connect(onReady = {})
        ytDlpRepository = YtDlpRepository(this)
        discoveryRepository = com.abn3li.telemusic.repository.DiscoveryRepository(
            db.importedPlaylistDao(), java.io.File(filesDir, "search_categories.json"),
            com.abn3li.telemusic.data.browse.InnertubeBrowseClient(
                auth = { youtubeAccount.authHeaders() },
                webScope = { youtubeWebSession.cached(youtubeAccount.state.value.sessionId) }
            )
        )
        appScope.launch(Dispatchers.IO) { youtubeAccount.load(); youtubeLibrary.resume() }
        com.abn3li.telemusic.data.settings.OfflineMode.onChange = { offline ->
            tdlibManager.setOffline(offline)
            // What was already being fetched stops too.
            if (offline) appScope.launch(Dispatchers.IO) { com.abn3li.telemusic.data.network.AppHttp.client.dispatcher.cancelAll() }
            // Likes made meanwhile.
            if (!offline) youtubeLibrary.resume()
        }

        lyricsTranslator = LyricsTranslator(java.io.File(filesDir, "lyrics_translations"))
        musicRepository = MusicRepository(
            songDao = db.songDao(), playlistDao = db.playlistDao(), tdlibManager = tdlibManager,
            lyricsRepository = LyricsRepository().also { it.addonLyrics = { artist, title -> if (addons.hasAddons) addons.lyrics(artist, title) else null } }, metadataRepository = MetadataRepository(),
            settingsStore = settingsStore, thumbnailGenerator = ThumbnailGenerator(this),
            localAudioImporter = LocalAudioImporter(this),
            mediaFolderExporter = MediaFolderExporter(this),
            ytDlpRepository = ytDlpRepository,
            database = db,
            context = this,
            // The queue lives on the main thread.
            songsInUse = { kotlinx.coroutines.withContext(Dispatchers.Main) { playbackQueue.songIds() } }
        )
        // Started with Offline Mode on: what plays is known before the first Next.
        appScope.launch { musicRepository.keptSongs }
        // Once, a while after start: songs already on the phone get their own file's cover.
        appScope.launch(Dispatchers.IO) { kotlinx.coroutines.delay(20_000); musicRepository.recheckFileArtworkOnce() }
        spotifyAccount = com.abn3li.telemusic.data.spotify.SpotifyAccount(this, appScope)
        spotifyDao = db.spotifyDao()
        spotifyImporter = com.abn3li.telemusic.repository.SpotifyImporter(musicRepository, appScope, spotifyAccount, spotifyDao, this)
        if (credentialsStore.hasCredentials()) {
            startTelegram()
        }

        // The app was closed in the middle of a reset: it's finished first.
        val reset = if (settingsStore.libraryResetPending) resetLibrary() else null

        // One-shot catch-up for songs enriched before the thumbnail cache existed - runs once
        // in the background at startup rather than blocking the Library screen's first load.
        appScope.launch { reset?.join(); musicRepository.backfillThumbnails() }
        appScope.launch { reset?.join(); musicRepository.normalizeArtistCredits() }
        appScope.launch { reset?.join(); musicRepository.reconcileOrphanedTdlibFiles() }
        appScope.launch { reset?.join(); musicRepository.migrateDownloadsToSingleCopy() }
        appScope.launch { reset?.join(); musicRepository.enforceCacheLimit() }
        appScope.launch { reset?.join(); musicRepository.upgradeYouTubeArtwork() }
        appScope.launch { reset?.join(); musicRepository.clearDeletedPlaylistSongs() }
        appScope.launch { reset?.join(); musicRepository.assignMissingYouTubeAlbums() }
        appScope.launch { reset?.join(); musicRepository.backfillLyricsCache() }
        // The Search tab's categories: ready from the saved copy before Search is opened, then
        // refreshed once in the background (nothing waits on it).
        appScope.launch { discoveryRepository.preloadGenres() }
        // Widgets show the last played song until something plays (no-op with no widget).
        com.abn3li.telemusic.widget.MusicWidgets.refresh(this)
    }

    private val _libraryResetting = MutableStateFlow(false)
    /** The library is being emptied right now. */
    val libraryResetting: StateFlow<Boolean> = _libraryResetting

    /**
     * Resets the library (see MusicRepository.clearLibrary). Runs on its own, whatever screen is
     * open, and is finished at the next start if the app is closed meanwhile. Null when a reset
     * is already running.
     */
    fun resetLibrary(): Job? {
        if (!_libraryResetting.compareAndSet(expect = false, update = true)) return null
        return appScope.launch(Dispatchers.IO) {
            val done = runCatching {
                settingsStore.libraryResetPending = true
                LibraryWork.close()
                withContext(Dispatchers.Main) {
                    playbackController.clear()
                    playbackQueue.clear()
                }
                musicRepository.clearLibrary()
                loudness.clear()
                if (!credentialsStore.hasCredentials()) tdlibManager.deleteLeftoverData()
            }.onFailure { android.util.Log.e("TgMusicApp", "library reset failed", it) }.isSuccess
            // Cleared after a failure too: a later start must never empty a library filled since.
            settingsStore.libraryResetPending = false
            LibraryWork.open()
            _libraryResetting.value = false
            withContext(Dispatchers.Main) { com.abn3li.telemusic.widget.MusicWidgets.refresh(this@TgMusicApp) }
            com.abn3li.telemusic.ui.message.AppMessages.show(this@TgMusicApp,
                if (done) "Library reset" else "Couldn't finish resetting the library. Try again.", long = !done)
        }
    }

    private val _telegramLoggingOut = MutableStateFlow(false)
    val telegramLoggingOut: StateFlow<Boolean> = _telegramLoggingOut

    /**
     * Logs out of Telegram on Telegram's side and wipes the session here, so it can't be silently
     * restored. Downloaded songs stay; the others leave the library when [removeSongs]. Runs on its
     * own, whatever screen is open. Null when a log out is already running.
     */
    fun logOutOfTelegram(removeSongs: Boolean): Job? {
        if (!_telegramLoggingOut.compareAndSet(expect = false, update = true)) return null
        return appScope.launch(Dispatchers.IO) {
            try {
                // Left running, it would put songs back after they were taken out.
                com.abn3li.telemusic.sync.SyncService.stop()
                musicRepository.moveDownloadsOutOfTelegram()
                val result = tdlibManager.logOut()
                credentialsStore.clear()
                musicRepository.forgetTelegramSession()
                if (removeSongs) {
                    val removed = musicRepository.removeTelegramSongs()
                    withContext(Dispatchers.Main) {
                        if (playbackController.currentSongId() in removed) playbackController.clear()
                        if (removed.isNotEmpty()) playbackQueue.removeAll(removed)
                    }
                }
                // Only a logout that didn't fully happen says anything.
                val problem = when {
                    !result.sessionEnded -> "Logged out on this phone, but Telegram couldn't be reached to end the session. To be sure, remove it in Telegram > Settings > Devices."
                    !result.localDataRemoved -> "Logged out, but some Telegram files couldn't be deleted from this phone. Reset Library or reinstalling removes them."
                    else -> null
                }
                problem?.let { com.abn3li.telemusic.ui.message.AppMessages.show(this@TgMusicApp, it, long = true) }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                android.util.Log.e("TgMusicApp", "log out failed", e)
                com.abn3li.telemusic.ui.message.AppMessages.show(this@TgMusicApp, "Couldn't finish logging out. Try again.", long = true)
            } finally {
                _telegramLoggingOut.value = false
            }
        }
    }

    private fun startTelegram() = tdlibManager.start(
        apiId = credentialsStore.getApiId(),
        apiHash = credentialsStore.getApiHash(),
        initialProxy = settingsStore.proxySettings
    )

    /** Leaves the Telegram QR code for the phone number; does nothing on any other step. */
    fun restartTelegramSignIn() {
        appScope.launch { tdlibManager.leaveQr { startTelegram() } }
    }

    /** Readies yt-dlp once, when the app is opened with the YouTube feed on - not for a process
     * started only for a widget or the player in the background. */
    fun warmUpYouTube() {
        if (settingsStore.homeFeeds.value.youtube) appScope.launch { ytDlpRepository.warmUp() }
    }

    /** The first screen has what it needs to show (Home's library, or the hello screens) - the
     * loading screen stays up until then (see AppActivity). Set once per process. */
    @Volatile var firstScreenReady: Boolean = false
        private set

    fun markFirstScreenReady() {
        firstScreenReady = true
    }

    /** Whether the first-start hello screens still need showing: nobody finished them, and
     * nothing says this is someone who used an older version (see onboardingDone). */
    fun needsOnboarding(): Boolean = !settingsStore.onboardingDone && !credentialsStore.hasCredentials()

    /**
     * Runs enrichMissingMetadata() on this Application-scoped coroutine rather than whatever
     * screen triggered it - it makes several sequential network calls per unenriched song, and
     * a plain rememberCoroutineScope() (tied to that screen's own composition) would get
     * cancelled the moment the user navigates away before it finishes, silently leaving newly
     * imported songs without artwork. This is exactly the failure mode SyncService's own doc
     * describes for channel sync, just for local-import artwork instead.
     */
    fun enrichLibraryInBackground() {
        appScope.launch { musicRepository.enrichMissingMetadata() }
    }

    /**
     * Runs importLocalSongs() on this Application-scoped coroutine for the exact same reason
     * enrichLibraryInBackground() above does - it copies every selected file's bytes into the
     * app's own storage one at a time (see LocalAudioImporter.importToPrivateStorage's own doc),
     * which for a large folder is easily slow enough to still be running after the user taps
     * Import and moves on. This was previously launched on the Settings screen's own
     * rememberCoroutineScope(), which gets cancelled the moment that screen leaves composition
     * (e.g. switching bottom-nav tabs) - the import silently stopped wherever it happened to be,
     * even though the "Import (N)" button's own count was always correct. That mismatch (a
     * correct count, an incomplete result) is exactly what made it look like some fixed built-in
     * limit, when the real cause was navigating away mid-copy.
     */
    fun importLocalSongsInBackground(files: List<com.abn3li.telemusic.repository.LocalAudioFile>, onImported: () -> Unit) {
        appScope.launch {
            musicRepository.importLocalSongs(files)
            withContext(Dispatchers.Main) { onImported() }
        }
    }

    /**
     * Every album-art thumbnail in the Tracks/Albums lists goes through Coil's default
     * ImageLoader, sized at Coil's default 25% of app memory - with libraries running into the
     * thousands of songs, that's not enough to keep more than a screenful or two of thumbnails
     * cached, so a fast fling keeps re-decoding from disk instead of hitting memory cache.
     * allowRgb565 halves the per-pixel cost of decoding these (opaque) thumbnails, so more of
     * them fit in the same cache budget.
     */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .memoryCache { MemoryCache.Builder(this).maxSizePercent(0.35).build() }
        .diskCache {
            DiskCache.Builder()
                .directory(cacheDir.resolve("image_cache"))
                .maxSizeBytes(100L * 1024 * 1024)
                .build()
        }
        .allowRgb565(true)
        // A cover fades in over its grey tile the first time it loads; one already in memory is
        // drawn at once, so scrolling back over a list shows no fade.
        .crossfade(250)
        // Cover links never change what they point to, so a saved copy is always good. Left on,
        // an "expired" cover is re-checked online first - and offline that check fails, so
        // downloaded songs showed no artwork.
        .respectCacheHeaders(false)
        // Through the DNS picked in Settings, like the rest of the app.
        .okHttpClient { com.abn3li.telemusic.data.network.AppHttp.client }
        .build()

    private fun isTokenProcess(): Boolean = runCatching {
        java.io.File("/proc/self/cmdline").readText().trimEnd('\u0000').endsWith(":potoken")
    }.getOrDefault(false)
}
