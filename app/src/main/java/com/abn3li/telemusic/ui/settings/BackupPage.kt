package com.abn3li.telemusic.ui.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.data.telegram.TelegramAuthState
import com.abn3li.telemusic.data.telegram.TelegramChatCategory
import com.abn3li.telemusic.data.telegram.TelegramChatInfo
import com.abn3li.telemusic.repository.LibraryBackup
import com.abn3li.telemusic.ui.library.AlertAction
import com.abn3li.telemusic.ui.library.AppAccent
import com.abn3li.telemusic.ui.library.AppAlert
import com.abn3li.telemusic.ui.library.CalmSpinner
import com.abn3li.telemusic.ui.library.DestructiveRed
import com.abn3li.telemusic.ui.library.GroupActionRow
import com.abn3li.telemusic.ui.library.GroupCard
import com.abn3li.telemusic.ui.library.GroupDivider
import com.abn3li.telemusic.ui.library.GroupFooter
import com.abn3li.telemusic.ui.library.GroupHeader
import com.abn3li.telemusic.ui.library.GroupIcon
import com.abn3li.telemusic.ui.library.GroupLabelColor
import com.abn3li.telemusic.ui.library.GroupOption
import com.abn3li.telemusic.ui.library.GroupRow
import com.abn3li.telemusic.ui.library.GroupSwitch
import com.abn3li.telemusic.ui.library.GroupValue
import com.abn3li.telemusic.ui.library.LargeTitleList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/** When a backup was made: "Today, 11:33 pm", "Yesterday, …", else the date (with the year only
 * when it isn't this year), in the phone's own time style. */
internal fun backupDate(millis: Long): String {
    val time = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(millis))
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val now = java.util.Calendar.getInstance()
    fun sameDay(a: java.util.Calendar, b: java.util.Calendar) =
        a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR)
    val yesterday = (now.clone() as java.util.Calendar).apply { add(java.util.Calendar.DAY_OF_YEAR, -1) }
    val day = when {
        sameDay(then, now) -> "Today"
        sameDay(then, yesterday) -> "Yesterday"
        then.get(java.util.Calendar.YEAR) == now.get(java.util.Calendar.YEAR) -> java.text.SimpleDateFormat("d MMM", java.util.Locale.getDefault()).format(Date(millis))
        else -> java.text.SimpleDateFormat("d MMM yyyy", java.util.Locale.getDefault()).format(Date(millis))
    }
    return "$day, $time"
}

/** Backing up the library to Telegram or a file, and restoring it. */
@Composable
internal fun BackupPage(app: TgMusicApp, onBack: () -> Unit) {
    val settings = app.settingsStore
    val backup = app.libraryBackup
    val status by backup.status.collectAsState()
    val auth by app.tdlibManager.authState.collectAsState()
    val telegramReady = auth == TelegramAuthState.Ready

    var destination by remember { mutableStateOf(settings.backupDestination) }
    var chatId by remember { mutableStateOf(settings.backupChatId) }
    var chatTitle by remember { mutableStateOf(settings.backupChatTitle) }
    var lyrics by remember { mutableStateOf(settings.backupIncludeLyrics) }
    var artwork by remember { mutableStateOf(settings.backupIncludeArtwork) }
    var channelsOpen by remember { mutableStateOf(false) }
    var channels by remember { mutableStateOf<List<TelegramChatInfo>?>(null) }
    var found by remember { mutableStateOf<List<LibraryBackup.TelegramBackup>?>(null) }
    var confirm by remember { mutableStateOf<(() -> Unit)?>(null) }
    val toTelegram = destination == "telegram"

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) app.workScope.launch { backup.backUpToFile(uri) }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) confirm = { app.workScope.launch { backup.restoreFromFile(uri) } }
    }

    // The backups already in the chosen chat, read again after each backup or restore.
    // Kept on screen while a backup or restore runs; read again once it's done.
    LaunchedEffect(toTelegram, chatId, telegramReady, status.working) {
        if (!toTelegram || !telegramReady) found = null
        if (toTelegram && telegramReady && !status.working) {
            found = withContext(Dispatchers.IO) { runCatching { backup.telegramBackups(chatId) }.getOrDefault(emptyList()) }
        }
    }
    LaunchedEffect(channelsOpen, telegramReady) {
        if (channelsOpen && telegramReady && channels == null) {
            channels = withContext(Dispatchers.IO) {
                runCatching { app.tdlibManager.listMyChats(resolvePublicStatus = false) }.getOrDefault(emptyList())
                    .filter { it.category == TelegramChatCategory.CHANNEL }
            }
        }
    }

    fun pick(newDestination: String, newChat: Long = chatId, newTitle: String? = chatTitle) {
        destination = newDestination; chatId = newChat; chatTitle = newTitle
        settings.backupDestination = newDestination
        settings.backupChatId = newChat
        settings.backupChatTitle = newTitle
    }

    LargeTitleList(title = "Backup", onBack = onBack, grouped = true) {
        item("destination") {
            GroupHeader("Back Up To")
            GroupCard {
                GroupOption("Saved Messages", selected = toTelegram && chatId == 0L, startPadding = 15) {
                    channelsOpen = false
                    pick("telegram", 0L, null)
                }
                GroupDivider()
                GroupOption(
                    label = if (chatId != 0L) "Channel: ${chatTitle ?: "Channel"}" else "Channel…",
                    selected = toTelegram && chatId != 0L,
                    startPadding = 15
                ) { channelsOpen = !channelsOpen }
                if (channelsOpen) {
                    val list = channels
                    when {
                        !telegramReady -> Unit
                        list == null -> { GroupDivider(); GroupRow(title = "Loading channels…", titleColor = GroupLabelColor) }
                        list.isEmpty() -> { GroupDivider(); GroupRow(title = "No channels", titleColor = GroupLabelColor) }
                        else -> list.forEach { channel ->
                            GroupDivider(start = 30.dp)
                            GroupOption(channel.title, selected = toTelegram && chatId == channel.id, startPadding = 30) {
                                channelsOpen = false
                                pick("telegram", channel.id, channel.title)
                            }
                        }
                    }
                }
                GroupDivider()
                GroupOption("File on This Phone", selected = !toTelegram, startPadding = 15) {
                    channelsOpen = false
                    pick("file")
                }
            }
            if (toTelegram && !telegramReady) GroupFooter("Sign in to Telegram to back up there.")
        }
        item("include") {
            GroupHeader("Include")
            GroupCard {
                GroupRow(
                    title = "Lyrics",
                    icon = { GroupIcon(Icons.Rounded.Lyrics, Color(0xFFFF9F0A)) },
                    trailing = { GroupSwitch(lyrics, { lyrics = it; settings.backupIncludeLyrics = it }) }
                )
                GroupDivider(start = 57.dp)
                GroupRow(
                    title = "Artwork You Picked",
                    icon = { GroupIcon(Icons.Rounded.Image, Color(0xFF0A84FF)) },
                    trailing = { GroupSwitch(artwork, { artwork = it; settings.backupIncludeArtwork = it }) }
                )
            }
        }
        item("backup") {
            Spacer(Modifier.height(12.dp))
            GroupCard {
                GroupActionRow(
                    "Back Up Now",
                    enabled = (!toTelegram || telegramReady) && !status.working,
                    loading = status.working && !status.restore
                ) {
                    if (toTelegram) app.workScope.launch { backup.backUpToTelegram(chatId) }
                    else saveFile.launch(backup.fileName())
                }
            }
            val last = settings.lastBackupAtMillis
            val saved = "Your songs with their info, playlists, likes and plays are saved, not the music files."
            when {
                status.message != null && !status.restore -> GroupFooter(status.message!!, color = if (status.failed) DestructiveRed else GroupLabelColor)
                last > 0 -> GroupFooter("Last backup: ${backupDate(last)}. $saved")
                else -> GroupFooter(saved)
            }
        }
        item("restore") {
            GroupHeader("Restore")
            GroupCard {
                found.orEmpty().forEach { b ->
                    val restoring = status.working && status.restore && status.source == b.messageId
                    GroupRow(
                        title = backupDate(b.dateSeconds * 1000L),
                        enabled = !status.working || restoring,
                        onClick = { if (!status.working) confirm = { app.workScope.launch { backup.restoreFromTelegram(b) } } },
                        trailing = {
                            if (restoring) CalmSpinner(color = AppAccent, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                            else GroupValue(null)
                        }
                    )
                    GroupDivider()
                }
                GroupActionRow(
                    "Restore from File…",
                    enabled = !status.working,
                    loading = status.working && status.restore && status.source == LibraryBackup.Source.FILE
                ) {
                    openFile.launch(arrayOf("application/zip", "application/octet-stream"))
                }
            }
            if (status.restore && status.message != null) {
                GroupFooter(status.message!!, color = if (status.failed) DestructiveRed else GroupLabelColor)
            }
            GroupFooter("Sign in to the Telegram account that made the backup first, so your Telegram songs play.")
        }
    }

    confirm?.let { restore ->
        AppAlert(
            title = "Restore This Backup?",
            message = if (telegramReady) "Its songs and playlists are added to your library. Songs already there get the backup's info."
                else "You're not signed in to Telegram, so your Telegram songs won't be added. Sign in and restore again to add them.",
            onDismiss = { confirm = null },
            actions = listOf(
                AlertAction("Cancel") { confirm = null },
                AlertAction("Restore", bold = true) { confirm = null; restore() }
            )
        )
    }
}
