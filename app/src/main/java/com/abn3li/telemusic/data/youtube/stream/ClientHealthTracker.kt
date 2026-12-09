package com.abn3li.telemusic.data.youtube.stream

import android.content.Context
import android.content.SharedPreferences
import com.metrolist.innertubex.extraction.strategy.ClientFailureKind
import com.metrolist.innertubex.extraction.strategy.ClientHealthContent
import com.metrolist.innertubex.extraction.strategy.ClientHealthMonitor
import com.metrolist.innertubex.extraction.strategy.ClientHealthScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.min

internal data class ClientHealth(
    val successes: Int = 0,
    val failures: Int = 0,
    val consecutiveFailures: Int = 0,
    val lastFailure: ClientFailureKind? = null,
    val lastFailureAtMs: Long? = null,
    val cooldownUntilMs: Long? = null,
)

/**
 * How each YouTube client has been doing on this network: successes raise its place in the order,
 * failures in a row lower it, and repeated or forbidden failures cool it down for a while. Kept on
 * disk (small JSON in its own preferences file, written off the main thread), so a client that
 * fails today isn't tried first again after a restart.
 */
internal class ClientHealthTracker(
    context: Context,
    private val nowMs: () -> Long = System::currentTimeMillis,
    private val networkState: () -> PlaybackNetworkState = PlaybackNetwork::current,
) : ClientHealthMonitor {
    private data class HealthKey(
        val clientId: String,
        val scope: ClientHealthScope?,
        val network: String,
    )

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("playback_client_health", Context.MODE_PRIVATE)
    private val lock = Any()
    @Volatile private var state: Map<HealthKey, ClientHealth> = load()
    private val writer = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun key(clientId: String, scope: ClientHealthScope?): HealthKey =
        HealthKey(clientId, scope, networkState().cacheScope())

    fun health(clientId: String, scope: ClientHealthScope? = null): ClientHealth =
        state[key(clientId, scope)] ?: ClientHealth()

    override fun scoreAdjustment(clientId: String, scope: ClientHealthScope?): Int =
        healthAdjustment(health(clientId)) + (scope?.let { healthAdjustment(health(clientId, it)) } ?: 0)

    private fun healthAdjustment(health: ClientHealth): Int {
        val successBonus = min(health.successes, MAX_SUCCESS_BONUS_COUNT) * SUCCESS_BONUS
        val failurePenalty = min(health.consecutiveFailures, MAX_CONSECUTIVE_FAILURES) * FAILURE_PENALTY
        val cooldownPenalty = if ((health.cooldownUntilMs ?: 0L) > nowMs()) COOLDOWN_PENALTY else 0
        return successBonus - failurePenalty - cooldownPenalty
    }

    fun clientsInCooldown(scope: ClientHealthScope): Set<String> {
        val network = networkState().cacheScope()
        val now = nowMs()
        return state.entries
            .filter { (key, health) ->
                key.network == network && (key.scope == null || key.scope == scope) &&
                    (health.cooldownUntilMs ?: 0L) > now &&
                    (health.lastFailure == ClientFailureKind.PLAYABILITY || health.lastFailure == ClientFailureKind.PLAYER_REQUEST)
            }.mapTo(mutableSetOf()) { it.key.clientId }
    }

    override fun recordSuccess(clientId: String, scope: ClientHealthScope?) {
        synchronized(lock) {
            val key = key(clientId, scope)
            val current = state[key] ?: ClientHealth()
            state = (state - key) + (key to current.copy(successes = current.successes + 1, consecutiveFailures = 0, cooldownUntilMs = null))
            persistLocked()
        }
    }

    override fun recordFailure(clientId: String, kind: ClientFailureKind, scope: ClientHealthScope?) {
        val timestamp = nowMs()
        synchronized(lock) {
            val key = key(clientId, scope)
            val current = state[key] ?: ClientHealth()
            val consecutive = current.consecutiveFailures + 1
            val cooldownMs = when {
                kind == ClientFailureKind.MEDIA_FORBIDDEN -> FORBIDDEN_COOLDOWN_MS
                consecutive >= FAILURES_BEFORE_COOLDOWN -> DEFAULT_COOLDOWN_MS
                else -> 0L
            }
            state = (state - key) + (
                key to current.copy(
                    failures = current.failures + 1,
                    consecutiveFailures = consecutive,
                    lastFailure = kind,
                    lastFailureAtMs = timestamp,
                    cooldownUntilMs = (timestamp + cooldownMs).takeIf { cooldownMs > 0L },
                )
                )
            persistLocked()
        }
    }

    /** A track that every client reports unavailable says nothing about the clients, so it must not cool them down. */
    fun forgivePlayabilityFailuresSince(sinceMs: Long) {
        synchronized(lock) {
            val network = networkState().cacheScope()
            state = state.mapValues { (key, health) ->
                if (key.network == network && health.lastFailure == ClientFailureKind.PLAYABILITY &&
                    (health.lastFailureAtMs ?: 0L) >= sinceMs
                ) {
                    health.copy(consecutiveFailures = 0, cooldownUntilMs = null)
                } else {
                    health
                }
            }
            persistLocked()
        }
    }

    private fun load(): Map<HealthKey, ClientHealth> = runCatching {
        val root = JSONObject(prefs.getString(KEY, null) ?: return emptyMap())
        if (root.optInt("schema") != SCHEMA) return emptyMap()
        val entries = root.optJSONArray("entries") ?: return emptyMap()
        buildMap {
            for (index in maxOf(0, entries.length() - MAX_PERSISTED_ENTRIES) until entries.length()) {
                val entry = entries.getJSONObject(index)
                val scope = entry.optJSONObject("scope")?.let {
                    ClientHealthScope(
                        content = ClientHealthContent.valueOf(it.getString("content")),
                        authenticated = it.getBoolean("authenticated"),
                        wantVideo = it.getBoolean("wantVideo"),
                    )
                }
                val health = entry.getJSONObject("health")
                put(
                    HealthKey(entry.getString("clientId"), scope, entry.getString("network")),
                    ClientHealth(
                        successes = health.optInt("successes"),
                        failures = health.optInt("failures"),
                        consecutiveFailures = health.optInt("consecutiveFailures"),
                        lastFailure = health.optString("lastFailure").takeIf { it.isNotEmpty() }
                            ?.let { runCatching { ClientFailureKind.valueOf(it) }.getOrNull() },
                        lastFailureAtMs = health.optLong("lastFailureAtMs", -1L).takeIf { it >= 0L },
                        cooldownUntilMs = health.optLong("cooldownUntilMs", -1L).takeIf { it >= 0L },
                    )
                )
            }
        }
    }.getOrDefault(emptyMap())

    private fun persistLocked() {
        val snapshot = state.entries.toList().takeLast(MAX_PERSISTED_ENTRIES)
        writer.launch {
            val entries = JSONArray()
            snapshot.forEach { (key, health) ->
                entries.put(
                    JSONObject()
                        .put("clientId", key.clientId)
                        .put("network", key.network)
                        .put("scope", key.scope?.let {
                            JSONObject().put("content", it.content.name).put("authenticated", it.authenticated).put("wantVideo", it.wantVideo)
                        } ?: JSONObject.NULL)
                        .put(
                            "health",
                            JSONObject()
                                .put("successes", health.successes)
                                .put("failures", health.failures)
                                .put("consecutiveFailures", health.consecutiveFailures)
                                .put("lastFailure", health.lastFailure?.name ?: "")
                                .put("lastFailureAtMs", health.lastFailureAtMs ?: -1L)
                                .put("cooldownUntilMs", health.cooldownUntilMs ?: -1L)
                        )
                )
            }
            prefs.edit().putString(KEY, JSONObject().put("schema", SCHEMA).put("entries", entries).toString()).apply()
        }
    }

    private companion object {
        const val KEY = "health"
        const val SCHEMA = 2
        const val MAX_SUCCESS_BONUS_COUNT = 5
        const val SUCCESS_BONUS = 2
        const val MAX_CONSECUTIVE_FAILURES = 5
        const val FAILURE_PENALTY = 18
        const val COOLDOWN_PENALTY = 1_000
        const val FAILURES_BEFORE_COOLDOWN = 2
        const val DEFAULT_COOLDOWN_MS = 2 * 60 * 1000L
        const val FORBIDDEN_COOLDOWN_MS = 10 * 60 * 1000L
        const val MAX_PERSISTED_ENTRIES = 128
    }
}
