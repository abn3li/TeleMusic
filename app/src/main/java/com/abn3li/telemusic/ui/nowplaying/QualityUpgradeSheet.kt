package com.abn3li.telemusic.ui.nowplaying

import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.togetherWith
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.drawWithContent

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.data.quality.*
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.InAppSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import com.abn3li.telemusic.ui.theme.MenuIcons

@Composable
private fun qualityStatus(song: SongEntity, active: Boolean): FlacUpgradeStatus {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val store = app.flacUpgradeStore
    val addonsEnabled by if (active) app.addons.upgradeEnabled.collectAsState()
        else remember(song.telegramMessageId) { mutableStateOf(app.addons.upgradeEnabled.value) }
    val installed by if (active) app.addons.addons.collectAsState()
        else remember(song.telegramMessageId) { mutableStateOf(app.addons.addons.value) }
    val addonsOn = installed.isNotEmpty() && addonsEnabled
    // The full player stays composed behind the mini player. Collect only while it is open.
    val status by if (active) store.upgradeStatus.collectAsState()
        else remember(store, song.telegramMessageId) { mutableStateOf(store.upgradeStatus.value) }
    val preferences by if (active) store.preferences.collectAsState()
        else remember(store, song.telegramMessageId) { mutableStateOf(store.preferences.value) }
    return flacStatusForSong(status, song.telegramMessageId.toString(), preferences.enabled || addonsOn,
        preferences.hasAccount, song.sourceMime?.contains("flac", ignoreCase = true) == true, addonsOnly = addonsOn && !preferences.enabled)
}

@Composable
internal fun QualityUpgradeButton(song: SongEntity, active: Boolean, onClick: () -> Unit) {
    val status = qualityStatus(song, active)
    val transfer = status.transfer
    val progress by if (active && status.stage == FlacUpgradeStage.BUFFERING && transfer != null)
        transfer.progress.collectAsState()
    else remember(transfer) { mutableStateOf(transfer?.progress?.value ?: FlacTransferProgress()) }
    // The highest percentage shown for this song, held through retries (see flacSteadyLabel).
    val held = remember(song.telegramMessageId) { IntArray(1) { -1 } }
    val (steady, nextHeld) = flacSteadyLabel(status.stage, progress.downloadedBytes, transfer?.sizeBytes ?: 0, held[0])
    held[0] = nextHeld
    // An addon's copy that isn't lossless is named by its addon instead.
    val label = status.addon?.takeIf { status.stage == FlacUpgradeStage.LOSSLESS && !it.lossless }?.name ?: steady
    // An addon's copy downloading has no percentage; it's an upgrade only when the copy is lossless.
    val addonCopying = status.addon != null &&
        (status.stage == FlacUpgradeStage.BUFFERING || status.stage == FlacUpgradeStage.PREPARING)
    val lossyCopy = addonCopying && status.addon?.lossless == false
    val upgrading = !lossyCopy && (label.startsWith("Upgrading") || addonCopying)
    val lossless = status.stage == FlacUpgradeStage.LOSSLESS && label == "Lossless"
    val shown = if (upgrading) "Upgrading Quality" else if (lossyCopy) "Switching\u2026" else label
    // Moves only while the player is open and a copy is on its way; still once it's lossless.
    val moving = active && upgrading
    // One glint when the switch lands while you watch, not when the player opens on it.
    val glint = remember(song.telegramMessageId) { androidx.compose.animation.core.Animatable(1f) }
    val wasUpgrading = remember(song.telegramMessageId) { booleanArrayOf(false) }
    LaunchedEffect(lossless, upgrading) {
        if (upgrading) wasUpgrading[0] = true
        if (lossless && wasUpgrading[0]) {
            wasUpgrading[0] = false
            kotlinx.coroutines.delay(350)
            glint.snapTo(0f)
            glint.animateTo(1f, androidx.compose.animation.core.tween(900, easing = androidx.compose.animation.core.FastOutSlowInEasing))
        }
    }
    val fill by androidx.compose.animation.core.animateFloatAsState(if (lossless) 0.08f else 0f,
        androidx.compose.animation.core.tween(500), label = "badge fill")
    Row(Modifier.height(32.dp).widthIn(max = 200.dp).clip(RoundedCornerShape(10.dp))
        .drawWithContent {
            if (fill > 0f) drawRect(Color.White.copy(alpha = fill))
            drawContent()
            val g = glint.value
            if (g < 1f) {
                val x = -size.width * 0.6f + g * size.width * 2.2f
                drawRect(Brush.linearGradient(
                    listOf(Color.Transparent, Color.White.copy(alpha = 0.35f), Color.Transparent),
                    start = Offset(x, 0f), end = Offset(x + size.width * 0.4f, size.height)))
            }
        }
        // Always opens the sheet: on "Original" it says why the song wasn't upgraded.
        .clickable(role = Role.Button, onClick = onClick)
        .semantics(mergeDescendants = true) { contentDescription = "$shown. Open quality upgrade status" }
        .padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        QualityBars(moving)
        androidx.compose.animation.AnimatedContent(shown, label = "badge text",
            transitionSpec = {
                (androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(450)) { it } +
                    androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(350))) togetherWith
                    (androidx.compose.animation.slideOutVertically(androidx.compose.animation.core.tween(450)) { -it } +
                        androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(250)))
            }) { text ->
            val style = if (text == "Upgrading Quality" && moving) {
                val sweep by androidx.compose.animation.core.rememberInfiniteTransition(label = "sweep").animateFloat(0f, 1f,
                    androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1600, easing = androidx.compose.animation.core.LinearEasing)),
                    label = "sweep")
                androidx.compose.ui.text.TextStyle(brush = object : androidx.compose.ui.graphics.ShaderBrush() {
                    override fun createShader(size: androidx.compose.ui.geometry.Size): androidx.compose.ui.graphics.Shader {
                        val x = size.width * (1.5f - sweep * 2f)
                        return androidx.compose.ui.graphics.LinearGradientShader(Offset(x, 0f), Offset(x + size.width, 0f),
                            listOf(Color.White.copy(alpha = 0.45f), Color.White, Color.White.copy(alpha = 0.45f)))
                    }
                })
            } else androidx.compose.ui.text.TextStyle(color = Color.White.copy(alpha = 0.75f))
            Text(text, style = style, fontSize = 11.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 4.dp))
        }
        Icon(PlayerIcons.ChevronSmall, null, tint = Color.White.copy(alpha = 0.4f), modifier = Modifier.size(11.dp))
    }
}

/** Four small level bars; they bob while a better copy downloads. */
@Composable
private fun QualityBars(moving: Boolean) {
    val rest = floatArrayOf(0.43f, 0.71f, 0.93f, 0.57f)
    val phase: androidx.compose.runtime.State<Float>? = if (moving)
        androidx.compose.animation.core.rememberInfiniteTransition(label = "bars").animateFloat(0f, 1f,
            androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1000, easing = androidx.compose.animation.core.LinearEasing)),
            label = "bars")
    else null
    androidx.compose.foundation.Canvas(Modifier.size(14.dp)) {
        val w = 2.dp.toPx(); val gap = 2.dp.toPx()
        val left = (size.width - (4 * w + 3 * gap)) / 2f
        val t = phase?.value
        for (i in 0 until 4) {
            val h = if (t == null) rest[i] else
                0.3f + 0.6f * (0.5f - 0.5f * kotlin.math.cos(((t - i * 0.15f) * 2f * Math.PI).toFloat()))
            val bh = size.height * h
            drawRoundRect(Color.White.copy(alpha = 0.75f), Offset(left + i * (w + gap), (size.height - bh) / 2f),
                androidx.compose.ui.geometry.Size(w, bh), androidx.compose.ui.geometry.CornerRadius(w / 2f))
        }
    }
}

/** Live transfer details belong to this song, without sending the listener away from playback. */
@Composable
internal fun QualityUpgradeSheet(song: SongEntity, onDismiss: () -> Unit) {
    val status = qualityStatus(song, active = true)
    val transfer = status.transfer
    val context = LocalContext.current
    val localQuality by produceState<Pair<String, String>?>(null, song.telegramMessageId, song.localFilePath, status.stage) {
        value = if (status.stage == FlacUpgradeStage.LOSSLESS && transfer == null && song.localFilePath != null)
            withContext(Dispatchers.IO) { detectAudioFormat(context, song.localFilePath, song.durationSeconds) }
        else null
    }
    val upgraded = status.stage == FlacUpgradeStage.LOSSLESS
    val addon = status.addon?.takeIf { upgraded }
    val subtitleLine = if (upgraded) {
        if (addon != null) (if (addon.lossless) "Quality upgraded successfully." else "Switched to ${addon.name}'s copy.")
        else if (transfer != null) "Quality upgraded successfully." else "Already playing FLAC."
    } else "Original audio remains selected."
    val title = if (addon != null && !addon.lossless) "Playing ${addon.name}'s copy" else when (status.stage) {
        FlacUpgradeStage.OFF -> "Automatic upgrade is off"
        FlacUpgradeStage.READY -> "Ready to upgrade"
        FlacUpgradeStage.SEARCHING -> "Finding a lossless match"
        FlacUpgradeStage.REQUESTING -> "Connecting to an uploader"
        FlacUpgradeStage.BUFFERING -> "Buffering lossless audio"
        FlacUpgradeStage.PREPARING -> "Switching to lossless audio"
        FlacUpgradeStage.LOSSLESS -> "Playing lossless audio"
        FlacUpgradeStage.UNAVAILABLE -> "Upgrade unavailable"
    }
    val originalSource = when {
        song.isExplicitDownload -> "Downloaded"
        song.isLocalImport && song.localFilePath != null -> "Imported from device"
        song.localFilePath != null -> "Cached audio"
        song.youtubeVideoId != null || song.isLocalImport -> "Original · YouTube"
        else -> "Original · Telegram"
    }

    InAppSheet(onDismissRequest = onDismiss, containerColor = SheetColor, contentColor = Color.White, dragHandle = { SheetGrabber() }) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp).padding(bottom = 16.dp)) {
            MenuPageTop("Quality Upgrade", null, onBack = null)
            QualityCard {
                when {
                    upgraded -> QualityState(if (addon != null && !addon.lossless) addon.name else "Lossless", subtitleLine, done = true)
                    transfer == null -> QualityState(title, subtitleLine, done = false)
                }
                if (transfer != null) key(transfer.progress) { QualityTransferProgress(transfer, title, upgraded) }
            }
            Spacer(Modifier.height(16.dp))
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f))) {
            QualityDetailRow("Playing", if (upgraded) {
                if (addon != null) "Addon · ${addon.name}"
                else if (transfer != null) "FLAC · Soulseek" else "FLAC · $originalSource"
            } else originalSource, first = true)
            val format = if (addon != null) addon.quality ?: if (addon.lossless) "Lossless" else "As the addon sends it"
            else if (transfer != null && transfer.sampleRate > 0) {
                "FLAC · ${transfer.bitDepth}-bit / ${qualitySampleRate(transfer.sampleRate)} kHz"
            } else if (upgraded) localQuality?.second?.takeIf { it.isNotBlank() } ?: "FLAC · Lossless"
            else "FLAC only"
            QualityDetailRow(if (upgraded) "Quality" else "Upgrade", format)
            if (transfer != null) key(transfer.progress) { QualityTransferSpeed(transfer) }
            }
            // Not when it only repeats what the card says.
            if (status.detail != subtitleLine) Text(status.detail, fontSize = 13.sp, lineHeight = 18.sp, color = Color.White.copy(alpha = 0.5f),
                maxLines = 4, overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 12.dp))
        }
    }
}

@Composable
private fun QualityCard(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(Color.White.copy(alpha = 0.07f))
            .padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 16.dp), content = content
    )
}

/** What the upgrade is at, large, and what it means for the sound under it; ticked once it's playing. */
@Composable
private fun QualityState(big: String, small: String, done: Boolean) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(big, fontSize = 22.sp, lineHeight = 28.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(small, fontSize = 13.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.5f))
        }
        if (done) Icon(MenuIcons.Check, null, tint = AppAccent, modifier = Modifier.padding(start = 12.dp).size(22.dp))
    }
}

/** How much of the better copy is here: large while the original still plays, then only a line
 * under "Lossless" until the rest has come ([playing]), and nothing once it all has. */
@Composable
private fun QualityTransferProgress(transfer: FlacTransferInfo, title: String, playing: Boolean) {
    val progress by transfer.progress.collectAsState()
    val fraction = (progress.downloadedBytes.toFloat() / transfer.sizeBytes.coerceAtLeast(1)).coerceIn(0f, 1f)
    if (playing && fraction >= 1f) return
    val figures = androidx.compose.ui.text.TextStyle(fontFeatureSettings = "tnum")
    if (playing) Spacer(Modifier.height(12.dp))
    else Text("${(fraction * 100).toInt()}%", fontSize = 34.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, style = figures)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(if (playing) "Downloaded" else title, fontSize = 13.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.5f),
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).padding(end = 12.dp))
        Text("${qualitySize(progress.downloadedBytes)} of ${qualitySize(transfer.sizeBytes)} MB",
            fontSize = 13.sp, lineHeight = 17.sp, color = Color.White.copy(alpha = 0.5f), style = figures)
    }
    Box(Modifier.padding(top = 12.dp).fillMaxWidth().height(4.dp)
        .clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.1f))
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(fraction, 0f..1f) }) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(RoundedCornerShape(2.dp)).background(AppAccent))
    }
}

@Composable
private fun QualityTransferSpeed(transfer: FlacTransferInfo) {
    val progress by transfer.progress.collectAsState()
    if (progress.downloadedBytes >= transfer.sizeBytes) return
    // This is a transfer average, updated by incoming bytes, with no UI timer while stalled or idle.
    QualityDetailRow("Average speed", if (progress.bytesPerSecond > 0) "${qualitySize(progress.bytesPerSecond)} MB/s" else "Measuring…")
}

@Composable
private fun QualityDetailRow(label: String, value: String, first: Boolean = false) {
    if (!first) HorizontalDivider(color = Color.White.copy(alpha = 0.12f), modifier = Modifier.padding(start = 16.dp))
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = 0.55f), fontSize = 15.sp, modifier = Modifier.padding(end = 16.dp))
        Text(value, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            textAlign = androidx.compose.ui.text.style.TextAlign.End, modifier = Modifier.weight(1f))
    }
}

private fun qualitySize(bytes: Long) = String.format(Locale.US, "%.1f", bytes / (1024.0 * 1024.0))
private fun qualitySampleRate(rate: Int) = String.format(Locale.US, if (rate % 1000 == 0) "%.0f" else "%.1f", rate / 1000.0)
