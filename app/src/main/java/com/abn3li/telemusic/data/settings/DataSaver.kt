package com.abn3li.telemusic.data.settings

import android.annotation.SuppressLint
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Data Saver: on mobile data, songs play from the smallest YouTube format - Telegram songs too,
 * when the same song is on YouTube - and no better copies or animated covers are fetched. On Wi-Fi
 * it changes nothing. Asked when a song starts, so a change applies from the next song.
 */
@SuppressLint("StaticFieldLeak") // The application context.
object DataSaver {
    private const val KEY = "enabled"
    @Volatile private var context: Context? = null
    private val state = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = state

    fun init(app: Context) {
        context = app.applicationContext
        state.value = prefs(app).getBoolean(KEY, false)
    }

    fun setEnabled(on: Boolean) {
        state.value = on
        context?.let { prefs(it).edit().putBoolean(KEY, on).apply() }
    }

    /** Whether data is to be saved right now: it's on, and the phone is on mobile data (or on a
     * network that counts it, like another phone's hotspot). */
    fun active(): Boolean {
        if (!state.value) return false
        val manager = context?.getSystemService(ConnectivityManager::class.java) ?: return false
        return runCatching {
            manager.isActiveNetworkMetered ||
                manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
        }.getOrDefault(false)
    }

    private fun prefs(context: Context) = context.getSharedPreferences("data_saver", Context.MODE_PRIVATE)
}
