package com.abn3li.telemusic.ui.settings

import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.ui.draw.drawWithContent
import androidx.activity.compose.BackHandler
import com.abn3li.telemusic.data.settings.ThemeMode
import com.abn3li.telemusic.ui.theme.LocalPalette
import com.abn3li.telemusic.ui.theme.paper
import com.abn3li.telemusic.ui.theme.ink
import com.abn3li.telemusic.ui.library.AppAlert
import com.abn3li.telemusic.ui.library.AlertAction
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.layout.Column
import com.abn3li.telemusic.ui.library.GroupLabelColor
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Translate
import com.abn3li.telemusic.repository.LyricsProvider
import com.abn3li.telemusic.repository.LyricsTranslator
import com.abn3li.telemusic.data.settings.DnsResolver
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.material.icons.rounded.VpnKey
import androidx.compose.material.icons.rounded.Animation
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.settings.AppSettingsStore
import com.abn3li.telemusic.data.update.UpdateCheckResult
import com.abn3li.telemusic.data.update.UpdateChecker
import com.abn3li.telemusic.repository.LocalAudioFile
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.DestructiveRed
import com.abn3li.telemusic.ui.library.GroupActionRow
import com.abn3li.telemusic.ui.library.GroupCard
import com.abn3li.telemusic.ui.library.GroupDivider
import com.abn3li.telemusic.ui.library.GroupFooter
import com.abn3li.telemusic.ui.library.GroupHeader
import com.abn3li.telemusic.ui.library.GroupOption
import com.abn3li.telemusic.ui.library.GroupIcon
import com.abn3li.telemusic.ui.library.GroupRow
import com.abn3li.telemusic.ui.library.GroupSwitch
import com.abn3li.telemusic.ui.library.GroupValue
import com.abn3li.telemusic.ui.library.LargeTitleList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A SAF tree URI's own document id looks like "primary:Music/TeleMusic" - the part after the
 * last "/" is the folder name the user actually picked. */
internal fun readableFolderName(uri: Uri): String =
    uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "Folder selected"

// Icon tile colours.
private val TilePink = Color(0xFFE64366)
private val TileBlue = Color(0xFF0A84FF)
private val TileGreen = Color(0xFF30D158)
private val TileOrange = Color(0xFFFF9F0A)
private val TilePurple = Color(0xFFBF5AF2)
private val TileGrey = Color(0xFF636366)
private val TileIndigo = Color(0xFF5E5CE6)

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onOpenSpotifyPlaylist: (Long, String) -> Unit,
    onLoggedOut: () -> Unit,
    onYouTubeSignIn: () -> Unit,
    onSpotifySignIn: () -> Unit,
    // True while a page that hides the tab bar (Spotify) is open over Settings.
    onTabsHidden: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val app = context.applicationContext as TgMusicApp
    val scope = rememberCoroutineScope()
    val uriHandler = LocalUriHandler.current

    var enrichEnabled by remember { mutableStateOf(app.settingsStore.enrichMetadataOnSync) }
    val playerEffects by app.settingsStore.playerEffects.collectAsState()
    val homeFeeds by app.settingsStore.homeFeeds.collectAsState()
    val themeMode by app.settingsStore.themeMode.collectAsState()
    val phoneFont by app.settingsStore.phoneFont.collectAsState()
    var cacheLimit by remember { mutableStateOf(app.settingsStore.maxCacheSizeBytes) }
    // The pages open over Settings, innermost last: a section (Lyrics), then a list opened from it
    // (Lyrics Sources). Back closes the innermost one.
    var pageNames by rememberSaveable { mutableStateOf("") }
    val pageStack = remember(pageNames) { pageNames.split(',').filter { it.isNotEmpty() }.map { SettingsPage.valueOf(it) } }
    fun openPage(page: SettingsPage) { pageNames = (pageStack + page).joinToString(",") { it.name } }
    fun closePage() { pageNames = pageStack.dropLast(1).joinToString(",") { it.name } }
    val settingsPage = pageStack.lastOrNull()
    val openSpotifyLibrary by app.spotifyAccount.openLibraryRequest.collectAsState()
    androidx.compose.runtime.LaunchedEffect(openSpotifyLibrary) {
        if (openSpotifyLibrary) {
            pageNames = SettingsPage.SPOTIFY.name
            app.spotifyAccount.consumeOpenLibrary()
        }
    }
    val pageTransition = updateTransition(pageStack, label = "settingsPage")
    // A page fully slid in covers Settings: Settings stops drawing underneath it.
    val pageCovers = pageTransition.currentState.isNotEmpty() && pageTransition.targetState.isNotEmpty() && !pageTransition.isRunning
    val tabsHidden = settingsPage == SettingsPage.SPOTIFY
    DisposableEffect(tabsHidden) {
        onTabsHidden(tabsHidden)
        onDispose { onTabsHidden(false) }
    }
    var lyricsSourcesOff by remember { mutableStateOf(app.settingsStore.lyricsSourcesOff) }
    val translationLanguage by app.settingsStore.lyricsTranslationLanguage.collectAsState()
    val translationEnabled by app.settingsStore.lyricsTranslationEnabled.collectAsState()
    var licensesOpen by remember { mutableStateOf(false) }

    // DNS and proxy save as they're changed - no Save buttons. Before Telegram is set up in Settings there's nothing to connect or restart.
    // The app icon on the home screen now; changed here at once, applied in the background.
    var appIcon by remember { mutableStateOf(AppIcons.current(app)) }
    val network = rememberTelegramNetworkForm(app.settingsStore)
    val telegramRunning = app.tdlibManager.isStarted
    var proxyStatusMessage by remember { mutableStateOf<String?>(null) }
    var savedDns by remember { mutableStateOf(app.settingsStore.dnsResolver to app.settingsStore.customDnsIps) }
    // Proxy fields typed but not connected yet - connected on leaving Settings.
    var proxyEditsPending by remember { mutableStateOf(false) }

    // DNS is written with a blocking commit() (see AppSettingsStore.dnsResolver), so never on the
    // main thread while typing: a picked resolver saves in the background, typed servers save
    // after a pause, or on leaving Settings.
    var dnsEditsPending by remember { mutableStateOf(false) }
    fun writeDns(resolver: com.abn3li.telemusic.data.settings.DnsResolver, custom: String) {
        app.settingsStore.dnsResolver = resolver
        app.settingsStore.customDnsIps = custom
    }
    fun saveDns(typing: Boolean) {
        savedDns = network.dns to network.customDns
        if (typing) { dnsEditsPending = true; return }
        dnsEditsPending = false
        val (resolver, custom) = savedDns
        scope.launch {
            withContext(Dispatchers.IO) { writeDns(resolver, custom) }
            network.markSaved(app.settingsStore)
        }
    }
    // Typed servers also save after a pause in typing, so Telegram's phone-number step, which
    // opens over Settings, shows them too.
    androidx.compose.runtime.LaunchedEffect(dnsEditsPending, network.customDns) {
        if (!dnsEditsPending) return@LaunchedEffect
        kotlinx.coroutines.delay(400L)
        saveDns(typing = false)
    }

    fun saveProxy(connectNow: Boolean) {
        val enabled = network.proxyEnabled
        val server = network.proxyServer
        val port = network.proxyPort
        val secret = network.proxySecret
        app.settingsStore.updateProxy(enabled, server, port, secret)
        network.markSaved(app.settingsStore)
        if (!telegramRunning) return
        if (!connectNow) { proxyEditsPending = true; return }
        proxyEditsPending = false
        if (enabled && server.isBlank()) { proxyStatusMessage = null; return }
        scope.launch {
            proxyStatusMessage = if (enabled) "Connecting…" else null
            val success = app.tdlibManager.applyProxy(enabled, server, port, secret)
            proxyStatusMessage = when {
                !enabled -> "Using a direct connection."
                success -> "Proxy connected."
                else -> "Couldn't connect to the proxy."
            }
        }
    }

    // Typed proxy details connect once, when leaving Settings, not on every keystroke.
    val latestProxyPending by rememberUpdatedState(proxyEditsPending)
    val latestDnsPending by rememberUpdatedState(dnsEditsPending)
    DisposableEffect(Unit) {
        onDispose {
            if (latestDnsPending) {
                val resolver = network.dns
                val custom = network.customDns
                app.workScope.launch(Dispatchers.IO) { writeDns(resolver, custom) }
            }
            if (latestProxyPending) {
                val enabled = network.proxyEnabled
                val server = network.proxyServer
                val port = network.proxyPort
                val secret = network.proxySecret
                app.workScope.launch { app.tdlibManager.applyProxy(enabled, server, port, secret) }
            }
        }
    }

    var showClearCacheConfirm by remember { mutableStateOf(false) }
    var showClearLibraryConfirm by remember { mutableStateOf(false) }
    var storageActionStatus by remember { mutableStateOf<String?>(null) }
    var showLogoutConfirm by remember { mutableStateOf(false) }

    val updateChecker = remember { UpdateChecker() }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateCheckStatus by remember { mutableStateOf<String?>(null) }
    var availableUpdate by remember { mutableStateOf<UpdateCheckResult.UpdateAvailable?>(null) }
    val versionName = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "1.0"
    }

    var localAudioFiles by remember { mutableStateOf<List<LocalAudioFile>>(emptyList()) }
    var alreadyImportedSongIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var isScanningLocalFolder by remember { mutableStateOf(false) }
    var showImportSheet by remember { mutableStateOf(false) }

    // The system folder picker (Storage Access Framework) - no storage permission needed.
    val importFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            runCatching { context.contentResolver.takePersistableUriPermission(treeUri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            showImportSheet = true
            isScanningLocalFolder = true
            scope.launch {
                localAudioFiles = withContext(Dispatchers.IO) { app.musicRepository.scanLocalFolder(treeUri) }
                alreadyImportedSongIds = withContext(Dispatchers.IO) { app.musicRepository.getLocalImportSongIds() }
                isScanningLocalFolder = false
            }
        }
    }

    // Where every explicit download also keeps a visible copy in shared storage - needs write.
    var downloadFolderUri by remember { mutableStateOf(app.settingsStore.downloadFolderUri?.let { Uri.parse(it) }) }
    val downloadFolderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            app.downloadGate.useFolder(context.contentResolver, treeUri)
            downloadFolderUri = treeUri
        }
    }
    var downloadOptionsOpen by remember { mutableStateOf(false) }

    val youtube by app.youtubeAccount.state.collectAsState()
    val telegramAuth by app.tdlibManager.authState.collectAsState()
    var showYouTubeAccount by remember { mutableStateOf(false) }
    if (showYouTubeAccount) AppAlert(
        title = "YouTube Music",
        message = youtube.name ?: "Connected to YouTube Music",
        onDismiss = { showYouTubeAccount = false },
        actions = listOf(
            AlertAction("Cancel") { showYouTubeAccount = false },
            AlertAction("Change Account") { showYouTubeAccount = false; onYouTubeSignIn() },
            AlertAction("Sign Out", destructive = true) {
                showYouTubeAccount = false
                scope.launch { withContext(Dispatchers.IO) { app.youtubeAccount.signOut() } }
            }
        )
    )

    Box(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize().drawWithContent { if (!pageCovers) drawContent() }) {
    LargeTitleList(title = "Settings", onBack = onBack, grouped = true) {
        item("accounts") {
            GroupHeader("Accounts")
            GroupCard {
                GroupRow(title = "YouTube Music", icon = { GroupIcon(Icons.Rounded.PlayCircle, TilePink) },
                    onClick = { if (youtube.signedIn) showYouTubeAccount = true else onYouTubeSignIn() },
                    trailing = { GroupValue(if (youtube.signedIn) youtube.name ?: "Connected" else "Sign In") })
                GroupDivider(start = 57.dp)
                GroupRow(title = "Telegram",
                    icon = { GroupIcon(Icons.AutoMirrored.Rounded.Send, TileBlue) }, onClick = { openPage(SettingsPage.TELEGRAM) },
                    trailing = { GroupValue(telegramStatus(telegramAuth, app.credentialsStore.hasCredentials())) })
                GroupDivider(start = 57.dp)
                com.abn3li.telemusic.ui.spotify.SpotifyAccountRow(
                    onOpenPlaylists = { openPage(SettingsPage.SPOTIFY) },
                    onSignIn = onSpotifySignIn,
                    onHelp = { uriHandler.openUri("https://developer.spotify.com/dashboard") }
                )
            }
        }

        // Everything else, one row per section; each opens its own page.
        item("sections") {
            GroupHeader("Look and Playback")
            GroupCard {
                SectionRow("Appearance", Icons.Rounded.DarkMode, TileGrey, themeMode.label) { openPage(SettingsPage.APPEARANCE) }
                GroupDivider(start = 57.dp)
                SectionRow("Home", Icons.Rounded.Home, TileOrange) { openPage(SettingsPage.HOME) }
                GroupDivider(start = 57.dp)
                SectionRow("Player", Icons.Rounded.Album, TilePurple) { openPage(SettingsPage.PLAYER) }
                GroupDivider(start = 57.dp)
                SectionRow("Lyrics", Icons.Rounded.Lyrics, TileOrange) { openPage(SettingsPage.LYRICS) }
                GroupDivider(start = 57.dp)
                SectionRow("Audio Quality", Icons.Rounded.GraphicEq, TileGreen) { openPage(SettingsPage.AUDIO) }
                GroupDivider(start = 57.dp)
                SectionRow("Addons", Icons.Rounded.Extension, TileIndigo) { openPage(SettingsPage.ADDONS) }
            }
            GroupHeader("Library and Data")
            GroupCard {
                SectionRow("Library", Icons.Rounded.LibraryMusic, TileBlue) { openPage(SettingsPage.LIBRARY) }
                GroupDivider(start = 57.dp)
                SectionRow("TeleMusic Tweaks", Icons.Rounded.Sync, TilePurple) { openPage(SettingsPage.SYNC) }
                GroupDivider(start = 57.dp)
                SectionRow("Backup", Icons.Rounded.Backup, TileIndigo) { openPage(SettingsPage.BACKUP) }
                GroupDivider(start = 57.dp)
                val cacheLabel = AppSettingsStore.CACHE_PRESETS.firstOrNull { it.second == cacheLimit }?.first ?: "Custom"
                SectionRow("Storage", Icons.Rounded.SdStorage, TileGrey, cacheLabel) { openPage(SettingsPage.STORAGE) }
                GroupDivider(start = 57.dp)
                SectionRow("Connection", Icons.Rounded.Dns, TileGreen, network.dns.displayName.substringBefore(" (")) { openPage(SettingsPage.CONNECTION) }
            }
            GroupHeader("App")
            GroupCard {
                SectionRow("About", Icons.Rounded.Info, TileGrey, "v$versionName") { openPage(SettingsPage.ABOUT) }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    }

    BackHandler(pageStack.isNotEmpty()) { closePage() }
    // Over Settings, sliding in from the side like a pushed page; Back returns to Settings where it
    // was. A slide only: a fade draws the page into a layer its own size, cutting off the part it
    // draws up behind the status bar until the animation ends - that strip then popped in late.
    // No size transform either: it clips the same way.
    @OptIn(ExperimentalAnimationApi::class)
    pageTransition.AnimatedContent(
        transitionSpec = {
            // Only a page opened from Settings itself slides; a list opened inside a page (Cache
            // Limit, Sources, Translate To, DNS) just takes its place, and Back just returns.
            if (maxOf(targetState.size, initialState.size) > 1) (EnterTransition.None togetherWith ExitTransition.None).using(null)
            else (if (targetState.size > initialState.size) slideInHorizontally(tween(300, easing = FastOutSlowInEasing)) { it } togetherWith ExitTransition.None
            else EnterTransition.None togetherWith slideOutHorizontally(tween(260, easing = FastOutSlowInEasing)) { it }).using(null)
        }
    ) { stack ->
        when (stack.lastOrNull()) {
            SettingsPage.HOME -> LargeTitleList(title = "Home", onBack = ::closePage, grouped = true) {
                item("feeds") {
                    GroupHeader("Feeds")
                    GroupCard {
                        GroupRow(title = "Telegram Feed", desc = "Library mixes, history, pinned playlists and artists",
                            icon = { GroupIcon(Icons.AutoMirrored.Rounded.Send, TileBlue) },
                            trailing = { GroupSwitch(homeFeeds.telegram, { enabled -> app.settingsStore.updateHomeFeeds { it.copy(telegram = enabled) } }) })
                        GroupDivider(start = 57.dp)
                        GroupRow(title = "YouTube Feed", desc = "Recommendations, mixes, community playlists and new releases",
                            icon = { GroupIcon(Icons.Rounded.PlayCircle, TilePink) },
                            trailing = { GroupSwitch(homeFeeds.youtube, { enabled -> app.settingsStore.updateHomeFeeds { it.copy(youtube = enabled) } }) })
                    }
                }
            }
            SettingsPage.SYNC -> SyncPage(app, onBack = ::closePage, onSignIn = onYouTubeSignIn)
            SettingsPage.BACKUP -> BackupPage(app, onBack = ::closePage)
            SettingsPage.ADDONS -> AddonsPage(app, onBack = ::closePage)
            SettingsPage.APPEARANCE -> LargeTitleList(title = "Appearance", onBack = ::closePage, grouped = true) {
                item("theme") {
                    Spacer(Modifier.height(8.dp))
                    GroupCard {
                        GroupRow(title = "Theme", trailing = {
                            com.abn3li.telemusic.ui.library.SegmentedChoice(
                                ThemeMode.entries.map { it to it.label }, themeMode,
                                { app.settingsStore.setThemeMode(it) }, Modifier.width(204.dp))
                        })
                        GroupDivider()
                        GroupRow(title = "Font", trailing = {
                            com.abn3li.telemusic.ui.library.SegmentedChoice(
                                listOf(false to "TeleMusic", true to "Phone"), phoneFont,
                                { app.settingsStore.setPhoneFont(it) }, Modifier.width(204.dp))
                        })
                    }
                }
                item("app_icon") {
                    GroupHeader("App Icon")
                    GroupCard {
                        AppIcon.entries.forEachIndexed { index, icon ->
                            if (index > 0) GroupDivider(start = 71.dp)
                            GroupRow(
                                title = icon.label,
                                desc = icon.note,
                                icon = { AppIconImage(icon, 44.dp, outlined = icon == AppIcon.LIGHT) },
                                onClick = {
                                    if (icon != appIcon) {
                                        appIcon = icon
                                        scope.launch(Dispatchers.IO) { AppIcons.set(app, icon) }
                                    }
                                },
                                trailing = if (icon == appIcon) {
                                    { Icon(Icons.Rounded.Check, contentDescription = "Selected", tint = AppAccent, modifier = Modifier.size(20.dp)) }
                                } else null
                            )
                        }
                    }
                    GroupFooter("Shown on your home screen. It can take a few seconds to change.")
                }
            }
            SettingsPage.PLAYER -> LargeTitleList(title = "Player", onBack = ::closePage, grouped = true) {
                item("background") {
                    GroupHeader("Background")
                    GroupCard {
                        GroupRow(
                            title = "Animated Background",
                            icon = { GroupIcon(Icons.Rounded.Wallpaper, TilePurple) },
                            trailing = { GroupSwitch(playerEffects.animatedBackground, { on -> app.settingsStore.updatePlayerEffects { it.copy(animatedBackground = on) } }) }
                        )
                    }
                }
                item("covers") {
                    GroupHeader("Animated Covers")
                    GroupCard {
                        GroupRow(
                            title = "Animated Covers",
                            icon = { GroupIcon(Icons.Rounded.Movie, TileOrange) },
                            trailing = { GroupSwitch(playerEffects.animatedCovers, { on -> app.settingsStore.updatePlayerEffects { it.copy(animatedCovers = on) } }) }
                        )
                        // Belongs to Animated Covers, so it sits under it like Translate To does.
                        AnimatedVisibility(playerEffects.animatedCovers) {
                            Column {
                                GroupDivider(start = 57.dp)
                                GroupRow(
                                    title = "Use Mobile Data",
                                    icon = { Spacer(Modifier.size(29.dp)) },
                                    trailing = { GroupSwitch(playerEffects.animatedCoversOnMobileData, { on -> app.settingsStore.updatePlayerEffects { it.copy(animatedCoversOnMobileData = on) } }) }
                                )
                            }
                        }
                    }
                    SettingsNote("The song is looked up on Apple Music, Tidal and a community list. Effects use more battery.")
                }
                item("experimental") {
                    GroupHeader("Experimental")
                    GroupCard {
                        GroupRow(
                            title = "Vinyl Player",
                            icon = { GroupIcon(Icons.Rounded.Album, TileGrey) },
                            trailing = { GroupSwitch(playerEffects.vinylPlayer, { on -> app.settingsStore.updatePlayerEffects { it.copy(vinylPlayer = on) } }) }
                        )
                    }
                    SettingsNote("The song plays on a spinning record. Still being worked on, so it may change.")
                }
            }
            SettingsPage.LYRICS -> LargeTitleList(title = "Lyrics", onBack = ::closePage, grouped = true) {
                item("lyrics") {
                    GroupHeader("Lyrics")
                    GroupCard {
                        val sourcesOn = LyricsProvider.entries.count { it.name !in lyricsSourcesOff }
                        GroupRow(
                            title = "Sources",
                            icon = { GroupIcon(Icons.Rounded.Lyrics, TileOrange) },
                            onClick = { openPage(SettingsPage.LYRICS_SOURCES) },
                            trailing = { GroupValue(if (sourcesOn == LyricsProvider.entries.size) "All" else "$sourcesOn of ${LyricsProvider.entries.size}") }
                        )
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = "Translation",
                            icon = { GroupIcon(Icons.Rounded.Translate, TileBlue) },
                            trailing = { GroupSwitch(translationEnabled, { on -> app.settingsStore.setLyricsTranslationEnabled(on) }) }
                        )
                        AnimatedVisibility(translationEnabled) {
                            Column {
                                GroupDivider(start = 57.dp)
                                GroupRow(
                                    title = "Translate To",
                                    icon = { Spacer(Modifier.size(29.dp)) },
                                    onClick = { openPage(SettingsPage.TRANSLATE_TO) },
                                    trailing = { GroupValue(LyricsTranslator.languageName(translationLanguage)) }
                                )
                            }
                        }
                    }
                    SettingsNote("Only lyrics with the same song name and artist are used.")
                }
                item("look") {
                    GroupHeader("Effects")
                    GroupCard {
                        GroupRow(
                            title = "Lyrics Blur",
                            icon = { GroupIcon(Icons.Rounded.Opacity, TileIndigo) },
                            trailing = { GroupSwitch(playerEffects.lyricsBlur, { on -> app.settingsStore.updatePlayerEffects { it.copy(lyricsBlur = on) } }) }
                        )
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = "Word Motion",
                            icon = { GroupIcon(Icons.Rounded.Animation, TileOrange) },
                            trailing = { GroupSwitch(playerEffects.lyricsWordMotion, { on -> app.settingsStore.updatePlayerEffects { it.copy(lyricsWordMotion = on) } }) }
                        )
                    }
                    SettingsNote("Lyrics Blur and Word Motion use more battery.")
                }
            }
            SettingsPage.AUDIO -> LargeTitleList(title = "Audio Quality", onBack = ::closePage, grouped = true) {
                item("audio") {
                    Spacer(Modifier.height(8.dp))
                    NowPlayingOutput()
                    AudioOutputSettingsGroup(onOpenBitPerfect = { openPage(SettingsPage.BIT_PERFECT) })
                    YouTubeQualitySettingsGroup()
                }
            }
            SettingsPage.BIT_PERFECT -> LargeTitleList(title = "Bit-Perfect", onBack = ::closePage, grouped = true) {
                item("modes") {
                    Spacer(Modifier.height(8.dp))
                    BitPerfectModes()
                }
            }
            SettingsPage.LIBRARY -> LargeTitleList(title = "Library", onBack = ::closePage, grouped = true) {
                item("library") {
                    Spacer(Modifier.height(8.dp))
                    GroupCard {
                        GroupRow(
                            title = "Auto-fetch Song Info",
                            icon = { GroupIcon(Icons.Rounded.Lyrics, TileBlue) },
                            trailing = { GroupSwitch(enrichEnabled, { enrichEnabled = it; app.settingsStore.enrichMetadataOnSync = it }) }
                        )
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = "Import Local Songs",
                            icon = { GroupIcon(Icons.Rounded.LibraryMusic, TilePink) },
                            onClick = { importFolderLauncher.launch(null) },
                            trailing = { GroupValue(null) }
                        )
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = "Download Location",
                            icon = { GroupIcon(Icons.Rounded.Folder, TileBlue) },
                            onClick = { downloadOptionsOpen = !downloadOptionsOpen },
                            trailing = { GroupValue(downloadFolderUri?.let { readableFolderName(it) } ?: "App Storage") }
                        )
                        if (downloadOptionsOpen) {
                            GroupDivider(start = 57.dp)
                            GroupOption(label = "App Storage", selected = downloadFolderUri == null, startPadding = 57) {
                                app.settingsStore.downloadFolderUri = null
                                app.settingsStore.downloadLocationChosen = true
                                downloadFolderUri = null
                                downloadOptionsOpen = false
                            }
                            GroupDivider(start = 57.dp)
                            GroupOption(
                                label = downloadFolderUri?.let { "Folder: ${readableFolderName(it)}" } ?: "Choose Folder…",
                                selected = downloadFolderUri != null,
                                startPadding = 57
                            ) {
                                downloadOptionsOpen = false
                                downloadFolderLauncher.launch(null)
                            }
                        }
                    }
                    storageActionStatus?.let { GroupFooter(it) }
                }
            }
            SettingsPage.STORAGE -> LargeTitleList(title = "Storage", onBack = ::closePage, grouped = true) {
                item("cache") {
                    GroupHeader("Cache")
                    GroupCard {
                        val cacheLabel = AppSettingsStore.CACHE_PRESETS.firstOrNull { it.second == cacheLimit }?.first ?: "Custom"
                        GroupRow(
                            title = "Cache Limit",
                            icon = { GroupIcon(Icons.Rounded.SdStorage, TileOrange) },
                            onClick = { openPage(SettingsPage.CACHE_LIMIT) },
                            trailing = { GroupValue(cacheLabel) }
                        )
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = "Clear Cache",
                            icon = { GroupIcon(Icons.Rounded.CleaningServices, TileGrey) },
                            titleColor = AppAccent,
                            onClick = { showClearCacheConfirm = true }
                        )
                    }
                    storageActionStatus?.let { GroupFooter(it) }
                }
                // On its own, away from everyday rows: it deletes the whole library.
                item("reset") {
                    Spacer(Modifier.height(24.dp))
                    GroupCard {
                        GroupActionRow("Reset Library", color = DestructiveRed) { showClearLibraryConfirm = true }
                    }
                }
            }
            SettingsPage.CONNECTION -> LargeTitleList(title = "Connection", onBack = ::closePage, grouped = true) {
                item("network") {
                    GroupHeader("DNS")
                    GroupCard {
                        DnsResolverRows(network, icon = { GroupIcon(Icons.Rounded.Dns, TileGreen) }, title = "DNS",
                            onOpenOptions = { openPage(SettingsPage.DNS) }, onChange = ::saveDns)
                    }
                    GroupFooter(DNS_USE_NOTE)
                    GroupHeader("Telegram")
                    GroupCard {
                        ProxyRows(
                            network,
                            onMessage = { proxyStatusMessage = it },
                            icon = { GroupIcon(Icons.Rounded.VpnKey, TileIndigo) },
                            onChange = ::saveProxy
                        )
                    }
                    proxyStatusMessage?.let { message ->
                        GroupFooter(message, color = if (message.startsWith("Couldn't") || message.startsWith("That")) DestructiveRed else GroupLabelColor)
                    }
                }
                // Nothing to log out of until Telegram is set up.
                if (app.credentialsStore.hasCredentials()) {
                    item("telegram_account") {
                        Spacer(Modifier.height(24.dp))
                        GroupCard {
                            GroupActionRow("Log Out of Telegram", color = DestructiveRed) { showLogoutConfirm = true }
                        }
                    }
                }
            }
            SettingsPage.ABOUT -> LargeTitleList(title = "About", onBack = ::closePage, grouped = true) {
                item("about") {
                    Spacer(Modifier.height(8.dp))
                    GroupCard {
                        GroupRow(
                            title = "TeleMusic",
                            icon = { GroupIcon(Icons.Rounded.Info, TileGrey) },
                            trailing = { GroupValue("v$versionName", showChevron = false) }
                        )
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = if (isCheckingUpdate) "Checking…" else "Check for Updates",
                            icon = { GroupIcon(Icons.Rounded.SystemUpdate, TileBlue) },
                            titleColor = AppAccent,
                            enabled = !isCheckingUpdate,
                            onClick = {
                                isCheckingUpdate = true
                                updateCheckStatus = null
                                scope.launch {
                                    when (val result = updateChecker.check(versionName)) {
                                        is UpdateCheckResult.UpdateAvailable -> availableUpdate = result
                                        UpdateCheckResult.UpToDate -> updateCheckStatus = "You're on the latest version."
                                        is UpdateCheckResult.Error -> updateCheckStatus = "Couldn't check for updates: ${result.message}"
                                    }
                                    isCheckingUpdate = false
                                }
                            }
                        )
                    }
                    updateCheckStatus?.let { GroupFooter(it) }
                }
                item("links") {
                    Spacer(Modifier.height(24.dp))
                    GroupCard {
                        LinkRow("GitHub", "abn3li/TeleMusic", Icons.Rounded.Code, TileGrey) { uriHandler.openUri("https://github.com/abn3li/TeleMusic") }
                        GroupDivider(start = 57.dp)
                        LinkRow("Developer", "@hjil_l", Icons.AutoMirrored.Rounded.Send, TileBlue) { uriHandler.openUri("https://t.me/hjil_l") }
                        GroupDivider(start = 57.dp)
                        LinkRow("Community", "t.me/telemusicco", Icons.Rounded.Groups, TileGreen) { uriHandler.openUri("https://t.me/telemusicco") }
                        GroupDivider(start = 57.dp)
                        GroupRow(
                            title = "Open-source Licenses",
                            icon = { GroupIcon(Icons.Rounded.Code, TileGrey) },
                            onClick = { licensesOpen = true },
                            trailing = { GroupValue("GPLv3") }
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            SettingsPage.LYRICS_SOURCES -> LyricsSourcesPage(
                off = lyricsSourcesOff,
                onChange = { lyricsSourcesOff = it; app.settingsStore.lyricsSourcesOff = it },
                onBack = { closePage() }
            )
            SettingsPage.TELEGRAM -> com.abn3li.telemusic.ui.sync.SyncScreen(onBack = { closePage() })
            SettingsPage.SPOTIFY -> com.abn3li.telemusic.ui.spotify.SpotifyLibraryScreen(
                onBack = { closePage() },
                onOpenPlaylist = onOpenSpotifyPlaylist
            )
            SettingsPage.CACHE_LIMIT -> OptionsPage(
                title = "Cache Limit",
                options = AppSettingsStore.CACHE_PRESETS.map { (label, bytes) -> Triple(bytes.toString(), label, null) },
                selected = cacheLimit.toString(),
                footer = "Songs played from Telegram and YouTube are kept on the phone up to this size; the oldest go first.",
                onPick = { picked ->
                    val bytes = picked.toLong()
                    cacheLimit = bytes
                    app.settingsStore.maxCacheSizeBytes = bytes
                    scope.launch { app.musicRepository.enforceCacheLimit() }
                    closePage()
                },
                onBack = { closePage() }
            )
            SettingsPage.DNS -> OptionsPage(
                title = "DNS",
                options = DnsResolver.entries.map { Triple(it.name, it.displayName, "${it.source} · ${it.description}") },
                selected = network.dns.name,
                footer = DNS_USE_NOTE,
                onPick = { picked ->
                    network.dns = DnsResolver.valueOf(picked)
                    saveDns(false)
                    closePage()
                },
                onBack = { closePage() }
            )
            SettingsPage.TRANSLATE_TO -> TranslateToPage(
                selected = translationLanguage,
                onPick = { app.settingsStore.setLyricsTranslationLanguage(it); closePage() },
                onBack = { closePage() }
            )
            null -> Unit
        }
    }
    }

    if (licensesOpen) LicensesSheet(onDismiss = { licensesOpen = false })

    if (showClearCacheConfirm) {
        AppAlert(
            title = "Clear Cache?",
            message = "Deletes cached and partially streamed songs, unfinished YouTube downloads and saved lyrics, to free up space. Lyrics are found again when you open them. Downloads, your songs and playlists stay in your library.",
            onDismiss = { showClearCacheConfirm = false },
            actions = listOf(
                AlertAction("Cancel") { showClearCacheConfirm = false },
                AlertAction("Clear", bold = true) {
                    showClearCacheConfirm = false
                    scope.launch {
                        val result = app.musicRepository.clearStreamingCache(keepSongId = app.playbackController.currentSongId())
                        val mb = result.freedBytes / (1024 * 1024)
                        storageActionStatus = "Cleared ${result.cachedSongs} cached songs, ${result.partialFiles} partial downloads (${mb} MB) and lyrics of ${result.lyricsCleared} songs."
                    }
                }
            )
        )
    }

    if (showClearLibraryConfirm) {
        AppAlert(
            title = "Reset Library?",
            message = "This deletes ALL songs, playlists, audio files, listening history, saved lyrics, covers and import links from this device. Your Telegram and Spotify sign-ins and your settings stay. You can then sync again from any Telegram chat.",
            onDismiss = { showClearLibraryConfirm = false },
            actions = listOf(
                AlertAction("Cancel", bold = true) { showClearLibraryConfirm = false },
                AlertAction("Delete All", destructive = true) {
                    showClearLibraryConfirm = false
                    scope.launch {
                        app.musicRepository.clearAllLibrarySongs()
                        storageActionStatus = "Library reset. Ready for a fresh sync."
                    }
                }
            )
        )
    }

    if (showLogoutConfirm) {
        AppAlert(
            title = "Log Out?",
            message = "This clears your saved Telegram credentials from this device. You'll need to enter your API credentials again to sign back in.",
            onDismiss = { showLogoutConfirm = false },
            actions = listOf(
                AlertAction("Cancel", bold = true) { showLogoutConfirm = false },
                AlertAction("Log Out", destructive = true) {
                    showLogoutConfirm = false
                    scope.launch {
                        // A real logout (TdApi.LogOut + wiping the local session), not just a
                        // disconnect - otherwise the old session could be silently restored.
                        val result = app.tdlibManager.logOut()
                        app.credentialsStore.clear()
                        // Only a logout that didn't fully happen says anything.
                        val problem = when {
                            !result.sessionEnded -> "Logged out on this phone, but Telegram couldn't be reached to end the session. To be sure, remove it in Telegram > Settings > Devices."
                            !result.localDataRemoved -> "Logged out, but some Telegram files couldn't be deleted from this phone. Reset Library or reinstalling removes them."
                            else -> null
                        }
                        problem?.let { android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_LONG).show() }
                        onLoggedOut()
                    }
                }
            )
        )
    }

    availableUpdate?.let { update ->
        com.abn3li.telemusic.ui.update.UpdateDialog(
            update = update,
            currentVersion = versionName,
            onUpdate = { uriHandler.openUri(update.releaseUrl); availableUpdate = null },
            onLater = { availableUpdate = null }
        )
    }

    if (showImportSheet) {
        ImportLocalMusicSheet(
            files = localAudioFiles,
            alreadyImportedIds = alreadyImportedSongIds,
            isScanning = isScanningLocalFolder,
            onImport = { selected ->
                val count = selected.size
                // Runs on the app-scoped coroutine, not this screen's - a large import can outlast
                // this screen if the user switches tabs.
                storageActionStatus = "Importing $count song(s)…"
                app.importLocalSongsInBackground(selected) {
                    storageActionStatus = if (enrichEnabled) {
                        app.enrichLibraryInBackground()
                        "Imported $count song(s). Fetching artwork in the background…"
                    } else {
                        "Imported $count song(s)."
                    }
                }
                showImportSheet = false
            },
            onDismiss = {
                showImportSheet = false
                localAudioFiles = emptyList()
            }
        )
    }
}

/** A small, secondary note under a group: a muted info icon and one line of text. */
@Composable
internal fun SettingsNote(text: String) {
    Row(
        Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Outlined.Info, contentDescription = null, tint = GroupLabelColor.copy(alpha = 0.8f), modifier = Modifier.size(13.dp))
        Spacer(Modifier.width(4.dp))
        Text(text, color = GroupLabelColor, fontSize = 13.sp, lineHeight = 15.sp)
    }
}

/** The DNS Telegram started with in this process - see SettingsScreen's restart row. */

/** Telegram's row on Settings: signed in, waiting to be, or nothing while it's still connecting -
 * a saved sign-in reads "Connecting" for a moment as the app starts, which isn't worth showing. */
private fun telegramStatus(state: com.abn3li.telemusic.data.telegram.TelegramAuthState, hasCredentials: Boolean): String? {
    return when {
        state is com.abn3li.telemusic.data.telegram.TelegramAuthState.Ready -> "Connected"
        !hasCredentials -> "Set Up"
        state is com.abn3li.telemusic.data.telegram.TelegramAuthState.WaitingForPhoneNumber ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.WaitingForCode ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.WaitingForPassword ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.WaitingForQrScan ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.WaitingForEmail ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.WaitingForEmailCode ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.Unsupported ||
            state is com.abn3li.telemusic.data.telegram.TelegramAuthState.Error -> "Sign In"
        else -> null
    }
}

/** A row on the main Settings page that opens a section, with what it's set to when that says
 * something useful (the theme, the cache size). */
@Composable
private fun SectionRow(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tile: Color, value: String? = null, onClick: () -> Unit) {
    GroupRow(title = title, icon = { GroupIcon(icon, tile) }, onClick = onClick, trailing = { GroupValue(value) })
}

@Composable
private fun LinkRow(title: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, tile: Color, onClick: () -> Unit) {
    GroupRow(
        title = title,
        icon = { GroupIcon(icon, tile) },
        onClick = onClick,
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(value, color = ink.copy(alpha = 0.45f), fontSize = 15.sp, modifier = Modifier.padding(end = 8.dp))
                Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, tint = ink.copy(alpha = 0.3f), modifier = Modifier.size(15.dp))
            }
        }
    )
}

/** Pages opened over Settings, each its own large-title list. */
private enum class SettingsPage {
    // Sections, opened from Settings.
    SYNC, BACKUP, HOME, APPEARANCE, PLAYER, LYRICS, AUDIO, BIT_PERFECT, LIBRARY, STORAGE, CONNECTION, ABOUT, ADDONS,
    // Lists and accounts, opened from a section or from Settings.
    LYRICS_SOURCES, TRANSLATE_TO, CACHE_LIMIT, DNS, TELEGRAM, SPOTIFY
}

/** One choice out of [options] (key, label, detail), on its own page; picking one returns. */
@Composable
private fun OptionsPage(
    title: String,
    options: List<Triple<String, String, String?>>,
    selected: String,
    footer: String?,
    onPick: (String) -> Unit,
    onBack: () -> Unit
) {
    LargeTitleList(title = title, onBack = onBack, grouped = true) {
        item("options") {
            Spacer(Modifier.height(8.dp))
            GroupCard {
                options.forEachIndexed { index, (key, label, detail) ->
                    if (index > 0) GroupDivider()
                    GroupOption(label = label, detail = detail, selected = key == selected, startPadding = 15) { onPick(key) }
                }
            }
            footer?.let { GroupFooter(it) }
        }
    }
}

/** Every lyrics source with its own switch; at least one stays on - with none, lyrics could never be found. */
@Composable
private fun LyricsSourcesPage(off: Set<String>, onChange: (Set<String>) -> Unit, onBack: () -> Unit) {
    val on = LyricsProvider.entries.count { it.name !in off }
    LargeTitleList(title = "Lyrics Sources", onBack = onBack, grouped = true) {
        item("sources") {
            Spacer(Modifier.height(8.dp))
            GroupCard {
                LyricsProvider.entries.forEachIndexed { index, provider ->
                    if (index > 0) GroupDivider()
                    val enabled = provider.name !in off
                    GroupRow(
                        title = provider.label,
                        desc = provider.detail,
                        trailing = {
                            GroupSwitch(enabled, { turnOn ->
                                if (turnOn || on > 1) onChange(if (turnOn) off - provider.name else off + provider.name)
                            })
                        }
                    )
                }
            }
            GroupFooter("Lyrics are searched in the sources switched on, and only a song with the same name and artist is used. Word-by-word sources come first.")
        }
    }
}

/** The language the Translate button on the lyrics translates into. */
@Composable
private fun TranslateToPage(selected: String, onPick: (String) -> Unit, onBack: () -> Unit) {
    LargeTitleList(title = "Translate Lyrics To", onBack = onBack, grouped = true) {
        item("languages") {
            Spacer(Modifier.height(8.dp))
            GroupCard {
                LyricsTranslator.LANGUAGES.forEachIndexed { index, language ->
                    if (index > 0) GroupDivider()
                    GroupOption(label = language.name, selected = language.code == selected, startPadding = 15) { onPick(language.code) }
                }
            }
        }
    }
}

/** What the DNS setting does, said where it's picked. */
internal const val DNS_USE_NOTE = "Used for YouTube, song streams, lyrics, artwork and Spotify. It helps when your network " +
    "blocks or slows these. Applies at once. Telegram doesn't use DNS: if Telegram is blocked, use a proxy."
