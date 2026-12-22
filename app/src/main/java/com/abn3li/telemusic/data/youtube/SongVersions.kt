package com.abn3li.telemusic.data.youtube

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject

/**
 * YouTube keeps a song twice: the song itself (the album's audio) and its music video, which
 * often runs longer - a spoken intro, an ending. Lyrics are timed to the album's audio, so a video
 * plays them early or late. Here a video is paired with its song version, which plays in its
 * place; a video can be kept on purpose ([keepVideo]), and then its lyrics are moved onto the
 * video's time with the map YouTube gives with the pair. A song's own lyrics nudge, set by hand,
 * is kept here too.
 *
 * Kept on the phone, so a video is looked up once.
 */
object SongVersions {

    /** A stretch both cuts share: where it starts in the video, in the song, and how long it runs. */
    class Segment(val videoMs: Long, val songMs: Long, val lengthMs: Long)

    /** A video's song version and, when YouTube gave one, how their times line up. */
    class Pair(val songId: String, val segments: List<Segment>)

    private const val PREFS = "song_versions"
    // A looked-up id that has no song version (or is one already).
    private const val NONE = "-"

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Whether [videoId] was looked up before (paired or not). */
    fun known(context: Context, videoId: String): Boolean = prefs(context).contains("v:$videoId")

    /** [videoId]'s song version, when it's a video that has one. */
    fun pairOf(context: Context, videoId: String?): Pair? {
        val saved = videoId?.let { prefs(context).getString("v:$it", null) } ?: return null
        if (saved == NONE) return null
        return runCatching {
            val json = JSONObject(saved)
            val map = json.optJSONArray("map") ?: JSONArray()
            Pair(json.getString("song"), (0 until map.length()).mapNotNull { i ->
                val s = map.optJSONArray(i) ?: return@mapNotNull null
                Segment(s.getLong(0), s.getLong(1), s.getLong(2))
            })
        }.getOrNull()
    }

    fun savePair(context: Context, videoId: String, pair: Pair?) {
        val value = pair?.let {
            JSONObject().put("song", it.songId)
                .put("map", JSONArray().apply { it.segments.forEach { s -> put(JSONArray().put(s.videoMs).put(s.songMs).put(s.lengthMs)) } })
                .toString()
        } ?: NONE
        prefs(context).edit().putString("v:$videoId", value).apply()
    }

    /** The video itself plays, not its song version. */
    fun keepsVideo(context: Context, videoId: String?): Boolean =
        videoId != null && prefs(context).getBoolean("keep:$videoId", false)

    fun keepVideo(context: Context, videoId: String, keep: Boolean) {
        prefs(context).edit().apply { if (keep) putBoolean("keep:$videoId", true) else remove("keep:$videoId") }.apply()
    }

    /** What plays for [videoId]: its song version, unless the video is kept or it has none. */
    fun playbackId(context: Context, videoId: String): String =
        if (keepsVideo(context, videoId)) videoId else pairOf(context, videoId)?.songId ?: videoId

    /** The lyrics nudge for a song, in ms: positive shows them later. */
    fun lyricsOffset(context: Context, songId: Long): Long = prefs(context).getLong("offset:$songId", 0L)

    fun setLyricsOffset(context: Context, songId: Long, offsetMs: Long) {
        prefs(context).edit().apply { if (offsetMs == 0L) remove("offset:$songId") else putLong("offset:$songId", offsetMs) }.apply()
    }

    /** Forgets what was chosen for each song: a video kept as it is, and lyrics moved in time.
     * What YouTube says about the videos stays. */
    fun forgetChoices(context: Context) {
        val prefs = prefs(context)
        prefs.edit().apply { prefs.all.keys.filter { it.startsWith("keep:") || it.startsWith("offset:") }.forEach { remove(it) } }.apply()
    }

    /** A time in the song version as a time in the video: inside a shared stretch exactly; in a
     * stretch only the song has, where the video picks up again. */
    fun songToVideo(segments: List<Segment>, songMs: Long): Long {
        if (segments.isEmpty()) return songMs
        val sorted = segments.sortedBy { it.songMs }
        for (s in sorted) {
            if (songMs < s.songMs) return s.videoMs
            if (songMs < s.songMs + s.lengthMs) return s.videoMs + (songMs - s.songMs)
        }
        val last = sorted.last()
        return last.videoMs + last.lengthMs + (songMs - last.songMs - last.lengthMs)
    }

    /** The other way: a time in the video as a time in the song version. */
    fun videoToSong(segments: List<Segment>, videoMs: Long): Long =
        songToVideo(segments.map { Segment(it.songMs, it.videoMs, it.lengthMs) }, videoMs)

    /**
     * From a YouTube Music `next` answer for [videoId]: its kind, and the song paired with it.
     * [Lookup.isVideo] false means it's a song already (nothing to swap). The pair (and its time
     * map) only comes with a signed-in account; signed out, [Lookup.pair] is null. Null when the
     * answer doesn't list [videoId] at all.
     */
    class Lookup(val isVideo: Boolean, val pair: Pair?)

    fun parseNext(next: JSONObject, videoId: String): Lookup? {
        var ownRow = false
        var isVideo = false
        var pair: Pair? = null
        walk(next) { node ->
            node.optJSONObject("playlistPanelVideoWrapperRenderer")?.let { wrapper ->
                val primary = wrapper.optJSONObject("primaryRenderer")?.optJSONObject("playlistPanelVideoRenderer")
                val counterparts = wrapper.optJSONArray("counterpart") ?: JSONArray()
                for (i in 0 until counterparts.length()) {
                    val counterpart = counterparts.optJSONObject(i) ?: continue
                    val other = counterpart.optJSONObject("counterpartRenderer")?.optJSONObject("playlistPanelVideoRenderer") ?: continue
                    val segments = segmentsOf(counterpart)
                    if (primary?.optString("videoId") == videoId && typeOf(other) == ATV) {
                        // Primary is the video, the counterpart the song: map is video -> song.
                        pair = Pair(other.optString("videoId"), segments.map { Segment(it.first, it.second, it.third) })
                    } else if (other.optString("videoId") == videoId && primary != null && typeOf(primary) == ATV) {
                        pair = Pair(primary.optString("videoId"), segments.map { Segment(it.second, it.first, it.third) })
                    }
                }
            }
            node.optJSONObject("playlistPanelVideoRenderer")?.takeIf { it.optString("videoId") == videoId }?.let { own ->
                ownRow = true
                val type = typeOf(own)
                if (type != null && type != ATV) isVideo = true
            }
        }
        if (!ownRow && pair == null) return null
        return Lookup(isVideo || pair != null, pair?.takeIf { it.songId.isNotBlank() && it.songId != videoId })
    }

    private const val ATV = "MUSIC_VIDEO_TYPE_ATV"

    private fun typeOf(renderer: JSONObject): String? =
        renderer.optJSONObject("navigationEndpoint")?.optJSONObject("watchEndpoint")
            ?.optJSONObject("watchEndpointMusicSupportedConfigs")?.optJSONObject("watchEndpointMusicConfig")
            ?.optString("musicVideoType")?.takeIf { it.isNotBlank() }

    // (primary start, counterpart start, length); int64s may come as strings.
    private fun segmentsOf(counterpart: JSONObject): List<Triple<Long, Long, Long>> {
        val list = counterpart.optJSONObject("segmentMap")?.optJSONArray("segment") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val s = list.optJSONObject(i) ?: return@mapNotNull null
            val from = s.optString("primaryVideoStartTimeMilliseconds").toLongOrNull() ?: return@mapNotNull null
            val to = s.optString("counterpartVideoStartTimeMilliseconds").toLongOrNull() ?: return@mapNotNull null
            val length = s.optString("durationMilliseconds").toLongOrNull()?.takeIf { it > 0 } ?: return@mapNotNull null
            Triple(from, to, length)
        }
    }

    private fun walk(node: Any?, visit: (JSONObject) -> Unit) {
        when (node) {
            is JSONObject -> { visit(node); node.keys().forEach { walk(node.opt(it), visit) } }
            is JSONArray -> for (i in 0 until node.length()) walk(node.opt(i), visit)
        }
    }
}
