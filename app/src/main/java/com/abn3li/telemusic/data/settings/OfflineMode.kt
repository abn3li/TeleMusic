package com.abn3li.telemusic.data.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.IOException

/**
 * Offline Mode: TeleMusic doesn't use the internet at all, and only songs kept on the phone play.
 * Held at the few places everything goes out through: the shared web client, yt-dlp, Soulseek and
 * Telegram's own connection. Only a sign-in page the user opens is left alone.
 */
object OfflineMode {
    class OfflineException : IOException("Offline Mode is on")

    private const val KEY = "enabled"
    private var context: Context? = null
    private val state = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = state
    val on: Boolean get() = state.value

    /** Told after each change, for what holds a connection of its own (see TgMusicApp). */
    var onChange: (Boolean) -> Unit = {}

    fun init(app: Context) {
        context = app.applicationContext
        state.value = prefs(app).getBoolean(KEY, false)
    }

    fun setEnabled(on: Boolean) {
        if (state.value == on) return
        state.value = on
        context?.let { prefs(it).edit().putBoolean(KEY, on).apply() }
        onChange(on)
    }

    /** Called before anything goes out. */
    fun check() { if (on) throw OfflineException() }

    private fun prefs(context: Context) = context.getSharedPreferences("offline_mode", Context.MODE_PRIVATE)
}
