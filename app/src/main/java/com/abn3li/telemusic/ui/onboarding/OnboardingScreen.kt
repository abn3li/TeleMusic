package com.abn3li.telemusic.ui.onboarding

import com.abn3li.telemusic.ui.theme.DarkPlayerTheme
import com.abn3li.telemusic.ui.theme.SystemBarsState
import androidx.compose.runtime.DisposableEffect
import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.GroupCardColor
import com.abn3li.telemusic.ui.library.GroupLabelColor
import com.abn3li.telemusic.data.settings.releaseFolderAccess
import com.abn3li.telemusic.data.settings.takeFolderAccess
import com.abn3li.telemusic.ui.settings.readableFolderName
import com.abn3li.telemusic.ui.theme.SmallIcons
import com.abn3li.telemusic.ui.theme.MenuIcons
import com.abn3li.telemusic.ui.theme.TileIcons
import com.abn3li.telemusic.ui.nowplaying.PlayerIcons

private const val STEP_WELCOME = 0
private const val STEP_FEATURES = 1
private const val STEP_NOTIFICATIONS = 2
private const val STEP_DOWNLOADS = 3

private val OnGreen = Color(0xFF30D158)

/**
 * The hello screens shown once, on the very first start: Welcome, what the app does,
 * notifications (asked here with a reason, instead of a bare pop-up at launch) and where
 * downloads go. Telegram isn't set up here - that stays in Settings > Telegram for whoever uses it.
 */
@Composable
fun OnboardingScreen(onFinished: () -> Unit) {
    // Always dark, whatever the theme: shared parts (dialogs) and the system bars follow.
    DisposableEffect(Unit) {
        SystemBarsState.onboardingOpen = true
        onDispose { SystemBarsState.onboardingOpen = false }
    }
    DarkPlayerTheme { OnboardingContent(onFinished) }
}

@Composable
private fun OnboardingContent(onFinished: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TgMusicApp
    // Android 12 and older allow notifications without asking, and a granted one needs no page.
    // Saved, not re-checked: allowing them mid-way must not drop the page (and shift every page
    // after it) when the screen is recreated.
    val needsNotifications = rememberSaveable {
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
    }
    // The pages this phone shows, in order; back and next just move along this list.
    val steps = remember(needsNotifications) {
        listOfNotNull(STEP_WELCOME, STEP_FEATURES, STEP_NOTIFICATIONS.takeIf { needsNotifications }, STEP_DOWNLOADS)
    }
    var index by rememberSaveable { mutableIntStateOf(0) }
    val next = { index = (index + 1).coerceAtMost(steps.lastIndex) }
    val back = { index = (index - 1).coerceAtLeast(0) }

    fun finish() {
        app.settingsStore.onboardingDone = true
        // Notifications were offered here, so AppActivity's one-time ask for older users skips.
        app.settingsStore.permissionsRequested = true
        onFinished()
    }

    BackHandler(enabled = index > 0, onBack = back)

    // Each page keeps its own state while you go Back and forward again: the folder picked on
    // Downloads (and the access Android granted for it) and Notifications' "allowed" aren't lost
    // just because another page was showing.
    val pageStates = rememberSaveableStateHolder()
    val step = steps[index.coerceIn(0, steps.lastIndex)]
    val progress = Progress(index, steps.size)
    // Clear of the navigation bar: the app draws behind it, and its three buttons would cover ours.
    Box(Modifier.fillMaxSize().background(Color.Black).navigationBarsPadding()) {
        pageStates.SaveableStateProvider(step) {
            when (step) {
                STEP_WELCOME -> WelcomeStep(onNext = next)
                STEP_FEATURES -> FeaturesStep(progress, onBack = back, onNext = next)
                STEP_NOTIFICATIONS -> NotificationsStep(progress, onBack = back, onNext = next)
                else -> DownloadsStep(progress, onBack = back, onDone = ::finish)
            }
        }
    }
}

// ---- Steps ----

@Composable
private fun WelcomeStep(onNext: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(bottom = 24.dp)) {
        WelcomeBoard(Modifier.weight(1f).fillMaxWidth())
        Column(Modifier.padding(horizontal = 24.dp)) {
            StepTitle("Welcome to\nTeleMusic", "Telegram, YouTube, Spotify and your own files, in one player.")
            Spacer(Modifier.height(26.dp))
            PrimaryButton("Get Started", onNext)
        }
    }
}

@Composable
private fun FeaturesStep(progress: Progress, onBack: () -> Unit, onNext: () -> Unit) {
    StepLayout(
        progress = progress,
        onBack = onBack,
        lower = {
            FeatureLine(TileIcons.Download, "Play without internet")
            FeatureLine(TileIcons.Sparkle, "Mixes made for you")
            FeatureLine(TileIcons.Car, "Android Auto and widgets")
        },
        buttons = { PrimaryButton("Continue", onNext) }
    ) {
        Spacer(Modifier.height(24.dp))
        // Looks like the player's lyrics: the line being sung is lit, up to the word it's on.
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            LyricLine(buildAnnotatedString { append("Press play,") }, 0.24f)
            LyricLine(
                buildAnnotatedString {
                    append("Sing along,\nword ")
                    withStyle(SpanStyle(color = Color.White.copy(alpha = 0.36f))) { append("by word") }
                },
                1f
            )
            LyricLine(buildAnnotatedString { append("Turn it up,") }, 0.24f)
            LyricLine(buildAnnotatedString { append("and play it again") }, 0.14f)
        }
    }
}

@Composable
private fun NotificationsStep(progress: Progress, onBack: () -> Unit, onNext: () -> Unit) {
    var allowed by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        // A "Don't allow" just moves on - asking again here would only nag.
        if (granted) allowed = true else onNext()
    }
    StepLayout(
        progress = progress,
        onBack = onBack,
        lower = { StepTitle("Music on your lock screen", "Turn on notifications to control it there.") },
        buttons = {
            if (allowed) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 16.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(MenuIcons.Check, contentDescription = null, tint = OnGreen, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Notifications are on", color = OnGreen, fontSize = 15.sp)
                }
                PrimaryButton("Continue", onNext)
            } else {
                // Only shown on Android 13+, where notifications need asking (see needsNotifications).
                PrimaryButton("Allow Notifications") { permission.launch(Manifest.permission.POST_NOTIFICATIONS) }
                LinkButton("Not Now", onNext)
            }
        }
    ) {
        LockScreenPreview()
    }
}

@Composable
private fun DownloadsStep(progress: Progress, onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as TgMusicApp
    val settings = app.settingsStore
    // Starts on what's already chosen, if anything; else on a folder.
    var useFolder by rememberSaveable { mutableStateOf(!(settings.downloadLocationChosen && settings.downloadFolderUri == null)) }
    var folder by rememberSaveable { mutableStateOf(settings.downloadFolderUri) }

    // A folder picked here but not kept gives back the access Android granted for it.
    fun releaseIfUnsaved(uri: String?) {
        if (uri == null || uri == settings.downloadFolderUri) return
        releaseFolderAccess(context.contentResolver, Uri.parse(uri))
    }

    fun save() {
        if (useFolder) {
            app.downloadGate.chooseFolder(folder ?: return)
        } else {
            releaseIfUnsaved(folder)
            app.downloadGate.chooseAppStorage()
        }
        onDone()
    }

    fun decideLater() {
        releaseIfUnsaved(folder)
        onDone()
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            // Access is kept now; it's only saved as the download folder on Start Listening.
            takeFolderAccess(context.contentResolver, treeUri)
            if (treeUri.toString() != folder) releaseIfUnsaved(folder)
            folder = treeUri.toString()
        }
    }

    StepLayout(
        progress = progress,
        onBack = onBack,
        buttons = {
            if (useFolder && folder == null) {
                PrimaryButton("Choose Folder") { folderPicker.launch(null) }
            } else {
                PrimaryButton("Start Listening", ::save)
            }
            // Leaves the choice open: the first download asks, like before.
            LinkButton("Decide Later", ::decideLater)
        }
    ) {
        StepTitle("Where should downloads go?", "You can change it later in Settings.")
        Spacer(Modifier.height(26.dp))
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ChoiceCard(
                icon = TileIcons.Folder,
                title = "A folder on your phone",
                desc = "Other apps see the songs.",
                selected = useFolder,
                onClick = {
                    useFolder = true
                    if (folder == null) folderPicker.launch(null)
                },
                extra = folder?.let { picked -> { PickedFolder(picked) { folderPicker.launch(null) } } }
            )
            ChoiceCard(
                icon = TileIcons.Lock,
                title = "Inside TeleMusic",
                desc = "Only this app sees them.",
                selected = !useFolder,
                onClick = { useFolder = false }
            )
        }
    }
}

/** The folder picked on Downloads, with a way to pick another. */
@Composable
private fun PickedFolder(uri: String, onChange: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 14.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .clickable(onClick = onChange)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            readableFolderName(Uri.parse(uri)),
            color = Color.White,
            fontSize = 15.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(12.dp))
        Text("Change", color = AppAccent, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

// ---- Building blocks ----

/** Which of the welcome pages is showing, for the dots at the top. */
private data class Progress(val page: Int, val pages: Int)

/** A step's page: back arrow and progress dots, the page itself, and [buttons] pinned under
 * it. [lower] sits just above the buttons, and scrolls with the rest when the screen is too short. */
@Composable
private fun StepLayout(
    progress: Progress,
    onBack: () -> Unit,
    buttons: @Composable ColumnScope.() -> Unit,
    lower: @Composable ColumnScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp).padding(top = 12.dp, bottom = 24.dp)) {
        Box(Modifier.fillMaxWidth().height(44.dp)) {
            Box(
                Modifier.offset(x = (-10).dp).size(44.dp).clip(CircleShape).clickable(onClick = onBack),
                contentAlignment = Alignment.Center
            ) {
                Icon(TileIcons.Back, contentDescription = "Back", tint = AppAccent, modifier = Modifier.size(22.dp))
            }
            ProgressDots(progress, Modifier.align(Alignment.Center))
        }
        // Each page fits on one screen and stays still; it only scrolls on a phone too short for it.
        val scroll = rememberScrollState()
        BoxWithConstraints(Modifier.weight(1f)) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .verticalScroll(scroll, enabled = scroll.maxValue > 0)
                    .heightIn(min = maxHeight)
                    .padding(top = 20.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Column(Modifier.padding(bottom = 16.dp), content = content)
                Column(content = lower)
            }
        }
        buttons()
    }
}

@Composable
private fun ProgressDots(progress: Progress, modifier: Modifier) {
    Row(
        modifier.clearAndSetSemantics { contentDescription = "Page ${progress.page + 1} of ${progress.pages}" },
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        repeat(progress.pages) { page ->
            val current = page == progress.page
            Box(
                Modifier
                    .size(width = if (current) 20.dp else 6.dp, height = 6.dp)
                    .background(Color.White.copy(alpha = if (current) 1f else 0.22f), CircleShape)
            )
        }
    }
}

@Composable
private fun StepTitle(title: String, subtitle: String) {
    Text(title, color = Color.White, fontSize = 32.sp, lineHeight = 38.sp, letterSpacing = (-0.5).sp, fontWeight = FontWeight.Bold)
    Spacer(Modifier.height(10.dp))
    Text(subtitle, color = GroupLabelColor, fontSize = 16.sp, lineHeight = 23.sp)
}

@Composable
private fun PrimaryButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(CircleShape)
            .background(AppAccent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun LinkButton(label: String, onClick: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().padding(top = 4.dp).height(48.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = GroupLabelColor, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LyricLine(text: AnnotatedString, alpha: Float) {
    Text(
        text,
        color = Color.White.copy(alpha = alpha),
        fontSize = 34.sp,
        lineHeight = 42.sp,
        letterSpacing = (-0.5).sp,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun FeatureLine(icon: ImageVector, text: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, contentDescription = null, tint = AppAccent, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Text(text, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ChoiceCard(
    icon: ImageVector,
    title: String,
    desc: String,
    selected: Boolean,
    onClick: () -> Unit,
    extra: (@Composable () -> Unit)? = null
) {
    val shape = RoundedCornerShape(22.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(GroupCardColor)
            .border(BorderStroke(2.dp, if (selected) AppAccent else Color.Transparent), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 18.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(24.dp))
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(3.dp))
                Text(desc, color = GroupLabelColor, fontSize = 14.sp, lineHeight = 19.sp)
            }
            Spacer(Modifier.width(12.dp))
            if (selected) {
                Box(Modifier.size(24.dp).clip(CircleShape).background(AppAccent), contentAlignment = Alignment.Center) {
                    Icon(SmallIcons.Check, contentDescription = "Selected", tint = Color.White, modifier = Modifier.size(16.dp))
                }
            } else {
                Box(Modifier.size(24.dp).border(2.dp, Color(0xFF48484A), CircleShape))
            }
        }
        if (selected && extra != null) extra()
    }
}

/** The lock screen with a song on it - a picture, nothing in it is tappable. */
@Composable
private fun LockScreenPreview() {
    Column(Modifier.fillMaxWidth().clearAndSetSemantics {}, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "9:41",
            color = Color.White.copy(alpha = 0.88f),
            fontSize = 76.sp,
            lineHeight = 80.sp,
            letterSpacing = (-3).sp,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(24.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(GroupCardColor).padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ScenePicture(Scene.Dusk, Modifier.size(54.dp).clip(RoundedCornerShape(10.dp)))
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Evening Light", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text("North Harbour", color = GroupLabelColor, fontSize = 14.sp)
                }
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(alpha = 0.18f), CircleShape)) {
                Box(Modifier.fillMaxWidth(0.38f).height(4.dp).background(Color.White, CircleShape))
            }
            Spacer(Modifier.height(14.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(34.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(PlayerIcons.Previous, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                Icon(PlayerIcons.Pause, contentDescription = null, tint = Color.White, modifier = Modifier.size(28.dp))
                Icon(PlayerIcons.Next, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
        }
    }
}
