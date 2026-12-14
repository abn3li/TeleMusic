package com.abn3li.telemusic.playback

import android.net.Uri
import java.util.Collections

/**
 * Links that came from an addon, so the player fetches them with its own plain HTTP source:
 * never with the headers or cookies YouTube's links need. An HLS or DASH link's pieces live on the
 * same host, so for those the host is remembered too.
 */
object AddonStreams {
    private val links = Collections.synchronizedSet(LinkedHashSet<String>())
    private val hlsLinks = Collections.synchronizedSet(LinkedHashSet<String>())
    private val pieceHosts = Collections.synchronizedSet(HashSet<String>())
    private val dashLinks = Collections.synchronizedSet(LinkedHashSet<String>())

    fun register(url: String, hls: Boolean, dash: Boolean = false) {
        trim(links); links.add(url)
        if (dash) { trim(dashLinks); dashLinks.add(url) }
        if (hls) { trim(hlsLinks); hlsLinks.add(url) }
        // YouTube's own hosts never become an addon's: its songs need YouTube's headers there.
        if (hls || dash) Uri.parse(url).host?.lowercase()?.takeIf { !isYouTubeHost(it) }?.let(pieceHosts::add)
    }

    private fun isYouTubeHost(host: String) = YOUTUBE_HOSTS.any { host == it || host.endsWith(".$it") }

    fun handles(uri: Uri): Boolean {
        if (links.isEmpty()) return false
        return uri.toString() in links || uri.host?.lowercase()?.let { it in pieceHosts } == true
    }

    /** An HLS playlist: the player needs telling, as its link may not end in .m3u8. */
    fun isHls(uri: Uri): Boolean = hlsLinks.isNotEmpty() && uri.toString() in hlsLinks

    /** A DASH manifest (.mpd): the player needs telling, as its link may not end in .mpd. */
    fun isDash(uri: Uri): Boolean = dashLinks.isNotEmpty() && uri.toString() in dashLinks

    private fun trim(set: MutableSet<String>) {
        if (set.size < MAX) return
        synchronized(set) { val items = set.iterator(); repeat(set.size - MAX / 2) { if (items.hasNext()) { items.next(); items.remove() } } }
    }

    private const val MAX = 400
    private val YOUTUBE_HOSTS = listOf("googlevideo.com", "youtube.com", "ytimg.com", "googleusercontent.com", "ggpht.com")
}
