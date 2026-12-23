package com.abn3li.telemusic.ui.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.abn3li.telemusic.TgMusicApp
import com.abn3li.telemusic.ui.library.AlertAction
import com.abn3li.telemusic.ui.library.AppAlert
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** Logging out of Telegram, with its question about the Telegram songs: for Settings and Sync. */
internal class TelegramLogOut(private val app: TgMusicApp, private val scope: CoroutineScope, private val onDone: () -> Unit) {
    // Log Out was tapped: how many Telegram songs the library has.
    private var songCount by mutableStateOf<Int?>(null)

    fun ask() { scope.launch { songCount = app.musicRepository.telegramSongCount() } }

    private fun logOut(removeSongs: Boolean) {
        songCount = null
        val job = app.logOutOfTelegram(removeSongs) ?: return
        scope.launch {
            job.join()
            if (!app.credentialsStore.hasCredentials()) onDone()
        }
    }

    @Composable
    fun Alert() {
        val count = songCount ?: return
        val dismiss = { songCount = null }
        val cancel = AlertAction("Cancel", bold = count == 0, onClick = dismiss)
        AppAlert(
            title = "Log Out of Telegram?",
            message = when (count) { 0 -> null; 1 -> "You have 1 Telegram song."; else -> "You have $count Telegram songs." },
            width = if (count == 0) 290.dp else 310.dp,
            onDismiss = dismiss,
            actions = if (count == 0) listOf(cancel, AlertAction("Log Out", destructive = true) { logOut(false) })
            else listOf(
                AlertAction("Keep in Library", detail = "Songs stay in your lists.\nSongs won't play until you sign in again.") { logOut(false) },
                AlertAction("Remove from Library", destructive = true, detail = "Songs leave your library and playlists.\nDownloaded songs stay.") { logOut(true) },
                cancel
            )
        )
    }
}

/** [onDone] once it's logged out, if the page is still open. */
@Composable
internal fun rememberTelegramLogOut(onDone: () -> Unit): TelegramLogOut {
    val app = LocalContext.current.applicationContext as TgMusicApp
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onDone)
    return remember { TelegramLogOut(app, scope) { latest() } }
}
