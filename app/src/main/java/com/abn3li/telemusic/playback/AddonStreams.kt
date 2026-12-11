package com.abn3li.telemusic.playback

import android.net.Uri
import java.util.Collections

/**
 * Links that came from an addon, so the player fetches them with its own plain HTTP source:
 * never with the headers or cookies YouTube's links need. An HLS link's pieces live on the same
 * host, so for those the host is remembered too.
 */
object AddonStreams {
    private val links = Collections.synchronizedSet(LinkedHashSet<String>())
    private val hlsLinks = Collections.synchronizedSet(LinkedHashSet<String>())
    private val hlsHosts = Collections.synchronizedSet(HashSet<String>())

    fun register(url: String, hls: Boolean) {
        trim(links); links.add(url)
        if (hls) {
            trim(hlsLinks); hlsLinks.add(url)
            Uri.parse(url).host?.let(hlsHosts::add)
        }
    }

    fun handles(uri: Uri): Boolean {
        if (links.isEmpty()) return false
        return uri.toString() in links || uri.host?.let { it in hlsHosts } == true
    }

    /** An HLS playlist: the player needs telling, as its link may not end in .m3u8. */
    fun isHls(uri: Uri): Boolean = hlsLinks.isNotEmpty() && uri.toString() in hlsLinks

    private fun trim(set: MutableSet<String>) {
        if (set.size < MAX) return
        synchronized(set) { val items = set.iterator(); repeat(set.size - MAX / 2) { if (items.hasNext()) { items.next(); items.remove() } } }
    }

    private const val MAX = 400
}
