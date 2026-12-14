package com.abn3li.telemusic.data.addons

import org.json.JSONArray
import org.json.JSONObject

/*
 * What an addon says, read from its JSON. An addon is a server someone else runs: every field is
 * read defensively (wrong types, missing fields, huge strings) and nothing in a reply is ever run.
 */

/** One field of an addon's own settings form, from its manifest. */
data class AddonSettingField(
    val key: String,
    val type: String, // select, toggle, text, number, password
    val label: String,
    val help: String?,
    val defaultValue: String?,
    val options: List<Pair<String, String>>, // value to label, for select
    val placeholder: String?,
    /** Set apart for Wi-Fi and for mobile data: the one for the network in use is sent. */
    val perNetwork: Boolean = false
) {
    /** A value that may be a key or a password: kept out of sight and out of logs. */
    val isSecret get() = type == "password" || SECRET_NAME.containsMatchIn(key) || SECRET_NAME.containsMatchIn(label)
}

data class AddonManifest(
    val id: String,
    val name: String,
    val version: String,
    val description: String?,
    val icon: String?,
    val resources: Set<String>,
    val types: Set<String>,
    val settings: List<AddonSettingField>,
    /** Its rows of picks (new releases, charts...), each read from /catalog/{id}. */
    val catalogs: List<AddonCatalogDef> = emptyList(),
    /** The manifest as the addon sent it, kept so it can be read again after a restart. */
    val raw: String
) {
    val canSearch get() = "search" in resources
    val canResolveIsrc get() = "isrc" in resources || "resolve-isrc" in resources
    val canResolve get() = "resolve" in resources
    val canFindCopies get() = canResolveIsrc || canResolve || canSearch
    val canStream get() = "stream" in resources
    val canCatalog get() = "catalog" in resources
    val canNotify get() = "notifications" in resources
    val canLyrics get() = "lyrics" in resources

    /** What it can do, in words, for the install sheet and its row. */
    fun abilities(): List<String> = buildList {
        if (canResolveIsrc || canResolve || canSearch) add("Better copies")
        if (canLyrics) add("Lyrics")
    }

    companion object {
        /** Null when a required field is missing: such an addon isn't installed. */
        fun parse(o: JSONObject): AddonManifest? {
            val id = o.text("id", 120) ?: return null
            val name = o.text("name", 60) ?: return null
            val version = o.text("version", 30) ?: "0"
            return AddonManifest(
                id = id, name = name, version = version,
                description = o.text("description", 300),
                icon = o.text("icon", 2000)?.takeIf(::isWebLink),
                resources = o.optJSONArray("resources").strings().map { it.lowercase() }.toSet(),
                types = o.optJSONArray("types").strings().map { it.lowercase() }.toSet().ifEmpty { setOf("track") },
                settings = o.optJSONArray("settings").objects().mapNotNull { f ->
                    val key = f.text("key", 60) ?: return@mapNotNull null
                    AddonSettingField(
                        key = key,
                        type = f.text("type", 20)?.lowercase() ?: "text",
                        label = f.text("label", 80) ?: key,
                        help = f.text("help", 200),
                        defaultValue = f.opt("default")?.takeIf { it != JSONObject.NULL }?.toString()?.take(500),
                        options = f.optJSONArray("options").objects().mapNotNull { opt ->
                            val value = opt.opt("value")?.takeIf { it != JSONObject.NULL }?.toString()?.take(200) ?: return@mapNotNull null
                            value to (opt.text("label", 80) ?: value)
                        },
                        placeholder = f.text("placeholder", 80),
                        perNetwork = f.optBoolean("perNetwork", false)
                    )
                }.take(30),
                catalogs = o.optJSONArray("catalogs").objects().mapNotNull { c ->
                    val cid = c.text("id", 200) ?: return@mapNotNull null
                    AddonCatalogDef(cid, c.text("type", 20)?.lowercase() ?: "track", c.text("name", 80) ?: cid)
                }.take(20),
                raw = o.toString()
            )
        }
    }
}

data class AddonTrack(
    val addonId: String,
    val id: String,
    val title: String,
    val artist: String,
    val album: String?,
    val durationSeconds: Int,
    val artworkUrl: String?,
    val isrc: String?,
    val streamUrl: String?,
    val format: String?,
    val infoText: String?,
    val hiRes: Boolean
) {
    companion object {
        fun parse(o: JSONObject, addonId: String): AddonTrack? {
            val id = (o.text("id", 500) ?: o.text("trackId", 500)) ?: return null
            val seconds = when (val d = o.opt("duration")) {
                is Number -> d.toDouble().toInt()
                is String -> d.toDoubleOrNull()?.toInt()
                else -> null
            } ?: (o.opt("durationMs") as? Number)?.let { (it.toDouble() / 1000).toInt() } ?: 0
            return AddonTrack(
                addonId = addonId, id = id,
                title = o.text("title", 300) ?: o.text("name", 300) ?: "Unknown title",
                artist = o.text("artist", 300) ?: o.text("artistName", 300) ?: "Unknown artist",
                album = o.text("album", 300) ?: o.text("albumTitle", 300),
                durationSeconds = seconds.coerceIn(0, 24 * 3600),
                artworkUrl = artwork(o),
                isrc = o.text("isrc", 20)?.uppercase(),
                streamUrl = (o.text("streamURL", 4000) ?: o.text("url", 4000))?.takeIf(::isWebLink),
                format = o.text("format", 20)?.lowercase(),
                infoText = (o.text("infoText", 24) ?: o.text("infotext", 24)),
                hiRes = o.optBoolean("hiRes", false)
            )
        }
    }
}

/** A row of picks an addon offers, from its manifest. [type]: what the row holds when its items don't say. */
data class AddonCatalogDef(val id: String, val type: String, val name: String)

/** One catalog row as the addon answered it. */
data class AddonCatalogRow(val name: String, val result: AddonSearchResult)

enum class AddonItemKind { ALBUM, ARTIST, PLAYLIST }

/** An album, artist or playlist in an addon's results. */
data class AddonItem(
    val addonId: String,
    val kind: AddonItemKind,
    val id: String,
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?
) {
    companion object {
        fun parse(o: JSONObject, addonId: String, kind: AddonItemKind): AddonItem? {
            val id = o.text("id", 500) ?: return null
            val title = (o.text("title", 300) ?: o.text("name", 300)) ?: return null
            val subtitle = when (kind) {
                AddonItemKind.ALBUM -> listOfNotNull(o.text("artist", 200) ?: o.text("artistName", 200), o.text("year", 10)).joinToString(" • ")
                AddonItemKind.PLAYLIST -> o.text("creator", 200)
                AddonItemKind.ARTIST -> null
            }?.takeIf { it.isNotBlank() }
            return AddonItem(addonId, kind, id, title, subtitle, artwork(o))
        }
    }
}

data class AddonSearchResult(
    val tracks: List<AddonTrack> = emptyList(),
    val albums: List<AddonItem> = emptyList(),
    val artists: List<AddonItem> = emptyList(),
    val playlists: List<AddonItem> = emptyList()
) {
    val isEmpty get() = tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && playlists.isEmpty()

    companion object {
        fun parse(o: JSONObject, addonId: String) = AddonSearchResult(
            tracks = o.optJSONArray("tracks").objects().mapNotNull { AddonTrack.parse(it, addonId) }.take(MAX_ITEMS),
            albums = o.optJSONArray("albums").objects().mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.ALBUM) }.take(MAX_ITEMS),
            artists = o.optJSONArray("artists").objects().mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.ARTIST) }.take(MAX_ITEMS),
            playlists = (o.optJSONArray("playlists").objects() + o.optJSONArray("podcasts").objects())
                .mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.PLAYLIST) }.take(MAX_ITEMS)
        )

        /** A catalog row's items: each says its own type, or is what the row is declared to hold. */
        fun parseCatalog(o: JSONObject, addonId: String, rowType: String): AddonSearchResult {
            val items = o.optJSONArray("items").objects()
            fun of(type: String) = items.filter { (it.text("type", 20)?.lowercase() ?: rowType) == type }
            return AddonSearchResult(
                tracks = items.filter { (it.text("type", 20)?.lowercase() ?: rowType) !in setOf("album", "artist", "playlist") }
                    .mapNotNull { AddonTrack.parse(it, addonId) }.take(MAX_ITEMS),
                albums = of("album").mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.ALBUM) }.take(MAX_ITEMS),
                artists = of("artist").mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.ARTIST) }.take(MAX_ITEMS),
                playlists = of("playlist").mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.PLAYLIST) }.take(MAX_ITEMS)
            )
        }
    }
}

/** An album, artist or playlist page: its own details, songs, and for an artist its albums. */
data class AddonCollection(
    val title: String,
    val subtitle: String?,
    val artworkUrl: String?,
    val tracks: List<AddonTrack>,
    val albums: List<AddonItem>
) {
    companion object {
        fun parse(o: JSONObject, addonId: String, kind: AddonItemKind, fallbackTitle: String): AddonCollection {
            val songs = when (kind) {
                AddonItemKind.ARTIST -> o.optJSONArray("topTracks") ?: o.optJSONArray("tracks") ?: o.optJSONArray("songList")
                else -> o.optJSONArray("tracks") ?: o.optJSONArray("songs") ?: o.optJSONArray("songList")
            }
            val artist = o.text("artist", 200) ?: o.text("artistName", 200)
            return AddonCollection(
                title = o.text("title", 300) ?: o.text("name", 300) ?: fallbackTitle,
                subtitle = when (kind) {
                    AddonItemKind.ALBUM -> listOfNotNull(artist, o.text("year", 10)).joinToString(" • ").ifBlank { null }
                    AddonItemKind.PLAYLIST -> o.text("creator", 200) ?: o.text("description", 200)
                    AddonItemKind.ARTIST -> null
                },
                artworkUrl = artwork(o),
                tracks = songs.objects().mapNotNull { t ->
                    AddonTrack.parse(t, addonId)?.let { track ->
                        // An album's songs often leave out what the album already says.
                        if (kind == AddonItemKind.ALBUM) track.copy(
                            artist = if (t.text("artist", 1) == null && t.text("artistName", 1) == null && artist != null) artist else track.artist,
                            album = track.album ?: o.text("title", 300) ?: o.text("name", 300),
                            artworkUrl = track.artworkUrl ?: artwork(o)
                        ) else track
                    }
                }.take(MAX_COLLECTION_TRACKS),
                albums = o.optJSONArray("albums").objects().mapNotNull { AddonItem.parse(it, addonId, AddonItemKind.ALBUM) }.take(MAX_ITEMS)
            )
        }
    }
}

/** A playable link from /stream. [hls]: an HLS playlist, [dash]: a DASH one (.mpd), not a plain audio file. */
data class AddonStream(
    val url: String,
    val format: String?,
    val quality: String?,
    val expiresAtMillis: Long?,
    val hls: Boolean,
    val sampleRate: Int?,
    val bitDepth: Int?,
    val dash: Boolean = false
) {
    val lossless get() = listOf("flac", "alac", "wav", "aiff").any { format?.contains(it) == true } ||
        quality?.let { it.contains("lossless", true) || it.contains("hi-res", true) || it.contains("hires", true) } == true

    companion object {
        /** Null for a link the app can't play: encrypted, or not a web link. */
        fun parse(o: JSONObject): AddonStream? {
            if (o.optBoolean("encrypted", false)) return null
            val manifest = o.text("manifest", 4000)
            val url = o.text("url", 4000) ?: o.text("streamURL", 4000)
            val format = o.text("format", 20)?.lowercase()
            val container = o.text("container", 20)?.lowercase()
            val hlsLink = listOfNotNull(manifest, url).firstOrNull { it.substringBefore('?').endsWith(".m3u8", true) }
            val dashLink = listOfNotNull(manifest, url).firstOrNull { it.substringBefore('?').endsWith(".mpd", true) }
            val isDash = hlsLink == null && (dashLink != null || format == "dash" || container == "dash")
            val chosen = when {
                hlsLink != null -> hlsLink
                isDash -> dashLink ?: url
                else -> url
            }?.takeIf(::isWebLink) ?: return null
            val expires = (o.opt("expiresAt") as? Number)?.toLong()?.let { if (it < 10_000_000_000L) it * 1000 else it }
            return AddonStream(chosen, format ?: o.text("codec", 20)?.lowercase(), o.text("quality", 40), expires,
                hls = hlsLink != null || format == "hls" || container == "hls",
                sampleRate = (o.opt("sampleRate") as? Number)?.toInt(), bitDepth = (o.opt("bitDepth") as? Number)?.toInt(),
                dash = isDash)
        }
    }
}

/** A short message an addon attaches to a reply, shown as a toast. */
data class AddonNotice(val id: String?, val title: String?, val message: String) {
    companion object {
        fun parse(o: JSONObject?): AddonNotice? {
            val n = o?.optJSONObject("notice") ?: return null
            val message = n.text("message", 120)?.replace(Regex("[\\r\\n]+"), " ") ?: return null
            return AddonNotice(n.text("id", 80), n.text("title", 40)?.replace(Regex("[\\r\\n]+"), " "), message)
        }
    }
}

// Names that mark a setting as a key, password or login (a Deezer ARL, a session cookie...).
// ARL on its own or as a part of a name ("deezerArl"), not inside a word like "Carl".
private val SECRET_NAME = Regex("(?i:key|token|secret|pass|pwd|cookie|session|auth(?!or)|credential|bearer|(^|[^a-z])arl($|[^a-z]))|Arl|ARL")

internal const val MAX_ITEMS = 50
internal const val MAX_COLLECTION_TRACKS = 500

/** A web link: https, or plain http (an addon run at home or on a local network). */
internal fun isWebLink(url: String) = url.startsWith("https://", ignoreCase = true) || url.startsWith("http://", ignoreCase = true)

/** A string field, trimmed, capped at [max] characters; null when missing or blank. */
internal fun JSONObject.text(name: String, max: Int): String? {
    val value = opt(name) ?: return null
    if (value == JSONObject.NULL || value is JSONObject || value is JSONArray) return null
    return value.toString().trim().takeIf { it.isNotEmpty() }?.take(max)
}

internal fun JSONArray?.strings(): List<String> =
    if (this == null) emptyList() else (0 until minOf(length(), 100)).mapNotNull { i -> optString(i).trim().takeIf { it.isNotEmpty() }?.take(40) }

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until minOf(length(), MAX_COLLECTION_TRACKS)).mapNotNull { optJSONObject(it) }

private val ARTWORK_KEYS = listOf("artworkURL", "artworkUrl", "albumCover", "coverUrl", "coverURL", "cover", "image", "thumbnail", "thumbnailUrl", "artworkUrl100")

internal fun artwork(o: JSONObject): String? =
    ARTWORK_KEYS.firstNotNullOfOrNull { o.text(it, 2000) }?.takeIf(::isWebLink)
