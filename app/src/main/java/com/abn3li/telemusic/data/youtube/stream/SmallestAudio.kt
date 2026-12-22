package com.abn3li.telemusic.data.youtube.stream

import com.abn3li.telemusic.data.settings.DataSaver
import okhttp3.Interceptor
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.json.JSONArray
import org.json.JSONObject

/**
 * While Data Saver is saving, YouTube's answer about a song lists only its smallest audio. Asked for
 * low quality, the library takes the smallest MP4 file, which is often 128 kbps, though the song
 * also has an Opus file of about 50 kbps.
 */
internal object SmallestAudio : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        if (!request.url.encodedPath.endsWith("/youtubei/v1/player") || !DataSaver.active()) return chain.proceed(request)
        // Without its own Accept-Encoding, the web client unpacks the answer itself.
        val response = chain.proceed(request.newBuilder().removeHeader("Accept-Encoding").build())
        val body = response.body ?: return response
        if (!response.isSuccessful || body.contentType()?.subtype?.contains("json") != true) return response
        val type = body.contentType()
        val text = body.string()
        val smaller = runCatching { onlySmallest(text) }.getOrNull() ?: text
        return response.newBuilder().removeHeader("Content-Length").body(smaller.toResponseBody(type)).build()
    }

    /** [answer] with the smallest audio file of each audio track, and everything else as it was.
     * Null when there's nothing to leave out. */
    internal fun onlySmallest(answer: String): String? {
        val json = JSONObject(answer)
        val streaming = json.optJSONObject("streamingData") ?: return null
        val formats = streaming.optJSONArray("adaptiveFormats") ?: return null
        val all = (0 until formats.length()).map { formats.getJSONObject(it) }
        val (audio, rest) = all.partition { it.optString("mimeType").startsWith("audio/") }
        val smallest = audio.groupBy { it.optJSONObject("audioTrack")?.optString("id").orEmpty() }.values.map { track ->
            // The volume-levelled copy only when there's no other.
            track.filterNot { it.optBoolean("isDrc") }.ifEmpty { track }.minBy { it.optInt("bitrate", Int.MAX_VALUE) }
        }
        if (smallest.size == audio.size) return null
        streaming.put("adaptiveFormats", JSONArray(rest + smallest))
        return json.toString()
    }
}
