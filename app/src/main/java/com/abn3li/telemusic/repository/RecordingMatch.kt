package com.abn3li.telemusic.repository

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

/**
 * Picks, from a catalogue's search results, the one recording that is the song playing - or none.
 * A wrong pick scrolls another version's words in time with this song, so every test must pass:
 * the same title (outside brackets and any " - " part), the same version words in those parts
 * (live, remix, acoustic...), one artist in common, and a length within [SLACK_SECONDS]. Of those
 * left, the closest in length wins; the catalogue's own order breaks a tie.
 */
internal object RecordingMatch {

    class Hit(val isrc: String, val title: String, val artist: String, val seconds: Double?)

    private const val SLACK_SECONDS = 3.0

    /** A code like "USUG11904206": two letters, three letters or digits, seven digits. */
    private val ISRC = Regex("""[A-Z]{2}[A-Z0-9]{3}\d{7}""")

    fun validIsrc(code: String?): String? = code?.trim()?.uppercase(Locale.ROOT)?.takeIf { ISRC.matches(it) }

    fun best(hits: List<Hit>, title: String, artist: String, seconds: Int?): Hit? {
        val core = core(title)
        val version = version(title)
        val artists = artists(artist)
        fun gap(hit: Hit) = if (seconds != null && seconds > 0 && hit.seconds != null) abs(hit.seconds - seconds) else 0.0
        return hits.filter { hit ->
            validIsrc(hit.isrc) != null &&
                core(hit.title) == core &&
                version(hit.title) == version &&
                (artists.isEmpty() || artists(hit.artist).any { it in artists }) &&
                gap(hit) <= SLACK_SECONDS
        }.minByOrNull(::gap)
    }

    /** The same song by name: same title and version words, one artist in common. */
    fun sameSong(title: String, artist: String, otherTitle: String, otherArtist: String): Boolean {
        val artists = artists(artist)
        return core(title) == core(otherTitle) && version(title) == version(otherTitle) &&
            (artists.isEmpty() || artists(otherArtist).any { it in artists })
    }

    private fun core(title: String): String =
        plain(title.replace(BRACKETS, " ").substringBefore(" - ")).ifEmpty { plain(title) }

    private fun version(title: String): Set<String> {
        val extra = BRACKETS.findAll(title).joinToString(" ") { it.value } + " " + title.substringAfter(" - ", "")
        return plain(extra).split(' ').filter { it in VERSION_WORDS }.toSet()
    }

    private fun artists(artist: String): Set<String> =
        artist.split(ARTIST_SPLIT).map(::plain).filter { it.isNotEmpty() }.toSet()

    /** Lower case, accents off, letters and digits only. */
    private fun plain(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)
            .map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")
            .replace(SPACES, " ").trim()

    private val BRACKETS = Regex("""[(\[][^)\]]*[)\]]""")
    private val MARKS = Regex("""\p{Mn}+""")
    private val SPACES = Regex("""\s+""")
    private val ARTIST_SPLIT = Regex("""\s*(?:,|&|;|/|\s+and\s+|\s+x\s+|\s+with\s+|\s+feat\.?\s+|\s+ft\.?\s+)\s*""", RegexOption.IGNORE_CASE)

    // Words that make it another recording, not another label.
    private val VERSION_WORDS = setOf(
        "live", "remix", "remixed", "mix", "acoustic", "unplugged", "instrumental", "karaoke", "cappella",
        "acapella", "demo", "edit", "version", "cover", "sped", "slowed", "reverb", "nightcore", "lofi",
        "orchestral", "extended"
    )
}
