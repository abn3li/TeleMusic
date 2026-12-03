package com.abn3li.telemusic.repository

import com.abn3li.telemusic.data.local.SongEntity
import java.text.Normalizer
import kotlin.math.abs

/** Finding a song from another source (Spotify, YouTube) among your Telegram songs. */
internal object TelegramMatch {

    // Built once: building a pattern costs far more than using it, and these run per song.
    private val MARKS = Regex("\\p{M}+")
    private val BRACKETS = Regex("""\s*[(\[].*?[)\]]""")
    private val EDITION = Regex("""\s+-\s+.*(remaster|version|edit|mix|live|mono|stereo).*$""")
    private val PUNCTUATION = Regex("""[^\p{L}\p{N} ]""")
    private val SPACES = Regex("""\s+""")
    private val PLAIN_BRACKETS = Regex("""\s*[(\[][^)\]]*[)\]]""")
    private val PLAIN_SUFFIX = Regex("""\s+-\s+.*$""")

    /** Lower-case, accents and "(feat. …)" / "- Remastered …" / punctuation stripped. */
    fun normalize(text: String): String {
        val noAccents = Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "")
        return noAccents.lowercase()
            .replace(BRACKETS, "")
            .replace(EDITION, "")
            .replace(PUNCTUATION, "")
            .replace(SPACES, " ")
            .trim()
    }

    /** The title without what Spotify adds and YouTube Music usually leaves off. */
    fun plainTitle(title: String): String = title
        .replace(PLAIN_BRACKETS, "")
        .replace(PLAIN_SUFFIX, "")
        .trim()
        .ifBlank { title }

    /** 1 - (edit distance / longer length): 1.0 identical, 0.8 = about one letter in five differs. */
    fun similarity(a: String, b: String): Double {
        if (a == b) return 1.0
        val longer = maxOf(a.length, b.length)
        if (longer == 0) return 0.0
        var previous = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val current = IntArray(b.length + 1)
            current[0] = i
            for (j in 1..b.length) {
                val cost = if (a[i - 1] == b[j - 1]) 0 else 1
                current[j] = minOf(current[j - 1] + 1, previous[j] + 1, previous[j - 1] + cost)
            }
            previous = current
        }
        return 1.0 - previous[b.length].toDouble() / longer
    }

    fun titleKey(title: String): String = matchTitle(title)

    private fun matchTitle(title: String): String = normalize(plainTitle(title)).ifBlank { normalize(title) }

    /** A Telegram song with its title and artist ready to compare. */
    class Candidate(val song: SongEntity, val title: String, val artist: String)

    fun candidates(songs: List<SongEntity>): List<Candidate> =
        songs.map { Candidate(it, matchTitle(it.title), normalize(it.artist)) }

    /**
     * The Telegram song for [title] by [artists] (comma-separated), if it's there: one of the
     * artists in its artist (or its artist in theirs), nearly the same title, and a length within
     * 5 seconds. A file without a usable artist needs the exact title and a length within 2 seconds.
     */
    fun find(title: String, artists: String, durationSeconds: Int, songs: List<Candidate>): SongEntity? {
        if (songs.isEmpty()) return null
        val wantTitle = matchTitle(title)
        if (wantTitle.isBlank()) return null
        val wantArtists = artists.split(",", "&", " x ", " feat. ", " ft. ").map { normalize(it) }.filter { it.isNotBlank() }
        var best: SongEntity? = null
        var bestRank = Int.MAX_VALUE
        for (c in songs) {
            if (c.title.isBlank()) continue
            val diff = if (c.song.durationSeconds > 0 && durationSeconds > 0) abs(c.song.durationSeconds - durationSeconds) else -1
            val artistOk = c.artist.isNotBlank() && c.artist != "unknown artist" &&
                wantArtists.any { c.artist.contains(it) || it.contains(c.artist) }
            val fits = if (artistOk) {
                diff in 0..5 && (c.title == wantTitle || similarity(c.title, wantTitle) >= 0.85) ||
                    diff == -1 && c.title == wantTitle
            } else diff in 0..2 && c.title == wantTitle
            if (!fits) continue
            val rank = if (diff < 0) 99 else diff
            if (rank < bestRank) { best = c.song; bestRank = rank }
        }
        return best
    }
}
