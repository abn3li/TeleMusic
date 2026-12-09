package com.abn3li.telemusic.data.youtube.stream

import android.content.Context
import android.content.SharedPreferences
import com.metrolist.innertubex.cipher.PlayerConfigRepository

/**
 * Where the lookup library gets fixes for YouTube's player script (how to read a new script's
 * signature functions) when YouTube changes it: a small public registry file, fetched only when
 * the cached copy is stale or a link was refused, and kept here between launches.
 */
internal class RegistryPlayerConfigRepository(context: Context) : PlayerConfigRepository {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("player_config", Context.MODE_PRIVATE)

    // The library only accepts this registry as a source.
    override val enabled: Boolean = true
    override val sourceUrl: String get() = DEFAULT_URL
    override val defaultSourceUrl: String get() = DEFAULT_URL

    override var cachedJson: String
        get() = prefs.getString("json", "").orEmpty()
        set(value) = prefs.edit().putString("json", value).apply()

    override var cachedAtMs: Long
        get() = prefs.getLong("fetched_at", 0L)
        set(value) = prefs.edit().putLong("fetched_at", value).apply()

    override var cachedSourceUrl: String
        get() = prefs.getString("source", "").orEmpty()
        set(value) = prefs.edit().putString("source", value).apply()

    override var cachedEtag: String
        get() = prefs.getString("etag", "").orEmpty()
        set(value) = prefs.edit().putString("etag", value).apply()

    private companion object {
        const val DEFAULT_URL = "https://raw.githubusercontent.com/MetrolistGroup/faraday/master/registry/player_configs.json"
    }
}
