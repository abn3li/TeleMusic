package com.abn3li.telemusic.data.youtube.stream

import io.ktor.http.Url
import kotlin.io.encoding.Base64

// Checks on a looked-up link: dubbed or AI-voiced tracks, live links, HLS playlists.

private val hlsBandwidthPattern = Regex("""(?:#EXT-X-STREAM-INF:|,)BANDWIDTH=(\d+)""")
private val hlsResolutionPattern = Regex("""RESOLUTION=(\d+)x(\d+)""")
private val hlsCodecsPattern = Regex("""CODECS="([^"]+)"""")
private val hlsOriginPattern = Regex("^(https?://[^/]+)(/.*)?$")
private val hlsRepeatedSlashPattern = Regex("(?<!:)//+")

internal fun isLiveStreamUrl(url: String): Boolean =
    url.contains("yt_live_broadcast", ignoreCase = true) ||
        url.contains("/live/1", ignoreCase = true) ||
        url.contains("live=1", ignoreCase = true) ||
        url.contains("/hls_playlist/", ignoreCase = true) ||
        url.contains("/hls_variant/", ignoreCase = true)

internal fun usesOriginalAudioTrack(
    url: String,
    formatTags: String? = null,
): Boolean {
    val tags = runCatching { Url(url).parameters.getAll("xtags").orEmpty() }.getOrDefault(emptyList()) + listOfNotNull(formatTags)
    val audioContent = tags.mapNotNull(::audioContentTag)
    return audioContent.isEmpty() || audioContent.all { it == "original" }
}

private fun audioContentTag(tags: String): String? {
    tags
        .split(':', '&')
        .firstOrNull { it.startsWith("acont=") }
        ?.let { return it.substringAfter('=') }
    if (tags.length > 2048) return null

    val encoded = tags.replace('-', '+').replace('_', '/').let { it + "=".repeat((4 - it.length % 4) % 4) }
    val bytes = runCatching { Base64.decode(encoded) }.getOrNull() ?: return null
    var offset = 0
    while (offset < bytes.size) {
        val outerTag = readProtoVarint(bytes, offset, bytes.size) ?: return null
        val outerLength = readProtoVarint(bytes, outerTag.second, bytes.size) ?: return null
        if (outerTag.first != 10 || outerLength.first < 0) return null
        val entryEnd = outerLength.second + outerLength.first
        if (entryEnd > bytes.size) return null

        var entryOffset = outerLength.second
        var key: String? = null
        var value: String? = null
        while (entryOffset < entryEnd) {
            val entryTag = readProtoVarint(bytes, entryOffset, entryEnd) ?: return null
            val length = readProtoVarint(bytes, entryTag.second, entryEnd) ?: return null
            if (entryTag.first and 7 != 2 || length.first < 0) return null
            val fieldEnd = length.second + length.first
            if (fieldEnd > entryEnd) return null
            val text = bytes.decodeToString(length.second, fieldEnd)
            when (entryTag.first ushr 3) {
                1 -> key = text
                2 -> value = text
            }
            entryOffset = fieldEnd
        }
        if (key == "acont") return value
        offset = entryEnd
    }
    return null
}

private fun readProtoVarint(
    bytes: ByteArray,
    start: Int,
    limit: Int,
): Pair<Int, Int>? {
    var value = 0
    var offset = start
    var shift = 0
    while (offset < limit && shift < 32) {
        val byte = bytes[offset++].toInt() and 0xff
        value = value or ((byte and 0x7f) shl shift)
        if (byte and 0x80 == 0) return value to offset
        shift += 7
    }
    return null
}

internal data class HlsStreamVariant(
    val url: String,
    val bandwidth: Long,
    val width: Int,
    val height: Int,
    val codecs: String = "",
)

internal fun parseHlsMasterPlaylist(
    masterUrl: String,
    content: String,
): List<HlsStreamVariant> {
    val lines = content.lines()
    val variants = mutableListOf<HlsStreamVariant>()
    var currentInfo: String? = null

    for (line in lines) {
        val trimmed = line.trim()
        if (trimmed.startsWith("#EXT-X-STREAM-INF:")) {
            currentInfo = trimmed
        } else if (!trimmed.startsWith("#") && trimmed.isNotBlank() && currentInfo != null) {
            val variantUrl =
                if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                    trimmed
                } else {
                    resolveHlsVariantUrl(masterUrl, trimmed) ?: trimmed
                }
            val bandwidth =
                hlsBandwidthPattern
                    .find(currentInfo)
                    ?.groupValues
                    ?.get(1)
                    ?.toLongOrNull() ?: 0L
            val resMatch = hlsResolutionPattern.find(currentInfo)
            val width = resMatch?.groupValues?.get(1)?.toIntOrNull() ?: 0
            val height = resMatch?.groupValues?.get(2)?.toIntOrNull() ?: 0
            val codecs =
                hlsCodecsPattern
                    .find(currentInfo)
                    ?.groupValues
                    ?.get(1)
                    .orEmpty()

            variants.add(HlsStreamVariant(variantUrl, bandwidth, width, height, codecs))
            currentInfo = null
        }
    }
    return variants
}

private fun resolveHlsVariantUrl(
    masterUrl: String,
    variant: String,
): String? {
    if (variant.startsWith("https://") || variant.startsWith("http://")) return variant
    val match = hlsOriginPattern.find(masterUrl) ?: return null
    val origin = match.groupValues[1]
    if (variant.startsWith("/")) return origin + variant
    val path =
        match.groupValues
            .getOrNull(2)
            .orEmpty()
            .substringBeforeLast('/', "")
    return "$origin/$path/$variant".replace(hlsRepeatedSlashPattern, "/")
}
