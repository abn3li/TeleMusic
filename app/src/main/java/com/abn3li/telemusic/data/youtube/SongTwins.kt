package com.abn3li.telemusic.data.youtube

import android.content.Context
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.ui.library.YouTubeLikes

/**
 * The YouTube copy of a Telegram (or phone) song, when it's known: Liked Songs shows the two as
 * one, and playback falls back to it when the Telegram copy can't play.
 *
 * Known two ways: the match saved when the song's like was sent to YouTube (exact), or the same
 * title and artist as a song in the account's Liked Music, once small extras like "(Remastered)"
 * are left out. Versions that really differ ("(Live)", "(Acoustic)", "feat.", a remix) never match.
 */
object SongTwins {
    // Bracketed extras that don't make a different recording.
    private val noise = Regex(
        """\s*[(\[][^)\]]*\b(remaster(ed)?|official|audio|lyrics?|lyric video|music video|video|visuali[sz]er|hd|hq|4k|explicit|clean)\b[^)\]]*[)\]]""",
        RegexOption.IGNORE_CASE
    )
    // " - Remastered 2011" and the like at the end of a title.
    private val dashNoise = Regex("""\s+-\s+[^-]*\bremaster(ed)?\b.*$""", RegexOption.IGNORE_CASE)
    // Where a credit's first artist ends.
    private val moreArtists = Regex("""\s*(,|&|\bfeat\.?\b|\bft\.?\b|\bfeaturing\b|\bx\b|\bwith\b).*$""", RegexOption.IGNORE_CASE)
    private val notWord = Regex("""[^\p{L}\p{N}]+""")

    /** Title and first artist, lowercased, extras and punctuation left out. Empty when either is blank. */
    fun key(title: String, artist: String): String {
        val t = title.replace(noise, "").replace(dashNoise, "").lowercase().replace(notWord, " ").trim()
        val a = artist.replace(moreArtists, "").lowercase().replace(notWord, " ").trim()
        return if (t.isEmpty() || a.isEmpty()) "" else "$t|$a"
    }

    fun key(song: SongEntity) = key(song.title, song.artist)

    /** The video id of [song]'s YouTube copy, or null. Null for a song that is already YouTube's. */
    fun youtubeTwin(context: Context, song: SongEntity): String? {
        if (song.youtubeVideoId != null) return null
        savedMatch(context, song)?.let { return it }
        val k = key(song).takeIf { it.isNotEmpty() } ?: return null
        return likedIndex(context)[k]
    }

    /** The match the user's like or playlist confirmed for [song], or null. */
    internal fun confirmed(context: Context, song: SongEntity): String? = savedMatch(context, song)

    /** The match kept when this song's like went to YouTube - only while its name is unchanged. */
    private fun savedMatch(context: Context, song: SongEntity): String? {
        val saved = context.applicationContext.getSharedPreferences("youtube_matches", Context.MODE_PRIVATE)
            .getString("match:${song.telegramMessageId}", null) ?: return null
        return saved.substringBefore('\n').takeIf { it.isNotBlank() && saved.substringAfter('\n') == song.title + "\n" + song.artist }
    }

    // The account's liked songs by key, rebuilt only when that list changes.
    private var indexedFrom: List<BrowseTrack>? = null
    private var index: Map<String, String> = emptyMap()

    @Synchronized
    private fun likedIndex(context: Context): Map<String, String> {
        val tracks = YouTubeLikes.tracks(context).value
        if (tracks !== indexedFrom) {
            index = HashMap<String, String>().apply {
                tracks.forEach { t -> key(t.title, t.artist).takeIf { it.isNotEmpty() }?.let { putIfAbsent(it, t.videoId) } }
            }
            indexedFrom = tracks
        }
        return index
    }
}
