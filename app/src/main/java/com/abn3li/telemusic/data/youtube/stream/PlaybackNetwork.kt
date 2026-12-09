package com.abn3li.telemusic.data.youtube.stream

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import java.security.MessageDigest

/**
 * Which network the phone is on, as a short id: failures and cached streams belong to the network
 * they happened on (a client blocked on one Wi-Fi may work on mobile data). Read when a lookup
 * starts; nothing listens in the background.
 */
internal data class PlaybackNetworkState(val scope: String, val connected: Boolean = true) {
    fun cacheScope(): String = "$scope:${if (connected) "validated" else "offline"}"
}

internal object PlaybackNetwork {
    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
    }

    // Client ranking asks for this once per client per lookup; the network doesn't change that fast.
    @Volatile private var memo: Pair<PlaybackNetworkState, Long>? = null

    fun current(): PlaybackNetworkState {
        val now = android.os.SystemClock.elapsedRealtime()
        memo?.let { (state, at) -> if (now - at < MEMO_MS) return state }
        return read().also { memo = it to now }
    }

    private const val MEMO_MS = 2_000L

    private fun read(): PlaybackNetworkState {
        val manager = appContext?.getSystemService(ConnectivityManager::class.java)
            ?: return PlaybackNetworkState(scope = "")
        return runCatching {
            val network = manager.activeNetwork ?: return PlaybackNetworkState(scope = "offline", connected = false)
            val capabilities = manager.getNetworkCapabilities(network)
            val connected = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) != false
            val proxy = manager.getLinkProperties(network)?.httpProxy?.toString()
            val digest = MessageDigest.getInstance("SHA-256")
                .digest("${network.networkHandle}|$proxy".encodeToByteArray())
                .take(8).joinToString("") { "%02x".format(it) }
            PlaybackNetworkState(scope = "network-$digest", connected = connected)
        }.getOrDefault(PlaybackNetworkState(scope = ""))
    }
}
