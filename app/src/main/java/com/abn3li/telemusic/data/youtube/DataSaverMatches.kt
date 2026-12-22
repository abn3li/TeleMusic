package com.abn3li.telemusic.data.youtube

import android.content.Context
import com.abn3li.telemusic.data.local.SongEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap

/**
 * The YouTube copy Data Saver plays for a Telegram song. Only a sure match counts: title, artist
 * and length must all agree (see [YouTubeSongMatcher]). Each song is looked up once and the answer
 * kept. Kept apart from the matches used for likes and playlists, which the user confirms.
 */
internal class DataSaverMatches(private val context: Context) {
    private val prefs by lazy { context.getSharedPreferences("data_saver_matches", Context.MODE_PRIVATE) }
    private val matcher by lazy { YouTubeSongMatcher() }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lookups = ConcurrentHashMap<Long, Deferred<String?>>()

    /** The match already known for [song], without looking anything up. */
    fun known(song: SongEntity): String? = SongTwins.confirmed(context, song) ?: saved(song)?.takeIf { it.isNotEmpty() }

    /** [song]'s video, looked up if needed for a few seconds at most. A slower lookup carries on
     * and is ready the next time the song plays. */
    suspend fun find(song: SongEntity): String? {
        SongTwins.confirmed(context, song)?.let { return it }
        saved(song)?.let { return it.takeIf(String::isNotEmpty) }
        val lookup = lookups.computeIfAbsent(song.telegramMessageId) { id ->
            scope.async(start = CoroutineStart.LAZY) {
                try {
                    val found = matcher.find(song.title, song.artist, song.durationSeconds)?.videoId
                    save(song, found)
                    found
                } catch (e: Exception) {
                    // YouTube couldn't be asked: nothing is kept, so the next play asks again.
                    android.util.Log.w("DataSaver", "lookup failed: ${e.message}")
                    null
                } finally {
                    lookups.remove(id)
                }
            }
        }
        return withTimeoutOrNull(LOOKUP_MS) { lookup.await() }
    }

    // The song's name is kept with the answer: renamed since, it is looked up again.
    private fun name(song: SongEntity) = song.title + "\n" + song.artist

    /** The kept answer: a video, "" for a song YouTube doesn't have, or null when not known. */
    private fun saved(song: SongEntity): String? {
        val parts = prefs.getString("${song.telegramMessageId}", null)?.split('\n', limit = 3) ?: return null
        if (parts.size < 3 || parts[2] != name(song)) return null
        if (parts[0].isEmpty() && System.currentTimeMillis() - (parts[1].toLongOrNull() ?: 0L) > MISS_KEPT_MS) return null
        return parts[0]
    }

    private fun save(song: SongEntity, videoId: String?) {
        prefs.edit().putString("${song.telegramMessageId}", "${videoId.orEmpty()}\n${System.currentTimeMillis()}\n${name(song)}").apply()
    }

    private companion object {
        const val LOOKUP_MS = 5_000L
        const val MISS_KEPT_MS = 14L * 24 * 60 * 60 * 1000
    }
}
