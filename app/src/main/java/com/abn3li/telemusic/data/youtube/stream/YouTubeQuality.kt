package com.abn3li.telemusic.data.youtube.stream

/** YouTube audio quality for Premium accounts; free accounts always get their best. */
enum class YouTubeQuality(val title: String, val detail: String) {
    LOW("Low", "48 kbps · saves data"),
    MEDIUM("Medium", "160 kbps"),
    HIGH("High", "256 kbps"),
}
