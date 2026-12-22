package com.abn3li.telemusic.data.addons

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.abn3li.telemusic.data.local.SongEntity
import com.abn3li.telemusic.repository.RecordingMatch
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import com.abn3li.telemusic.ui.message.AppMessages

/** An addon the user installed: where it lives, what it said it can do, and its settings. */
data class InstalledAddon(
    val baseUrl: String,
    val manifest: AddonManifest,
    val enabled: Boolean = true,
    val settings: Map<String, String> = emptyMap(),
    /** Whether its messages are shown (only when it says it sends any). */
    val notices: Boolean = true
) {
    val id get() = manifest.id

    /** The value of each setting it declares, sent with every request: what the user set, or
     * its default. A per-network one sends the value for the network in use. */
    fun query(cellular: Boolean): Map<String, String> = buildMap {
        manifest.settings.forEach { f ->
            val value = (if (f.perNetwork) settings[networkKey(f.key, cellular)] else null) ?: settings[f.key] ?: f.defaultValue
            if (value != null) put(f.key, value)
        }
    }

    companion object {
        fun networkKey(key: String, cellular: Boolean) = key + if (cellular) "_cellular" else "_wifi"
    }
    /** Where it lives, for showing: the host only, so a key in the link stays out of sight. */
    val host: String get() = runCatching { java.net.URI(baseUrl).host }.getOrNull() ?: ""

    /** Whether a link it sent may be opened: an addon on the internet can't point the phone at
     * a device at home (the router, a printer); one that runs at home can. */
    fun mayOpen(url: String): Boolean =
        isHomeAddress(host) || !isHomeAddress(runCatching { java.net.URI(url).host }.getOrNull() ?: return false)
}

/** A name or address that only means something on this network: localhost, a private IP, a
 * .local/.lan name. Judged from the text alone; no lookup is made. */
internal fun isHomeAddress(host: String): Boolean {
    val h = host.lowercase().trim('[', ']').removeSuffix(".")
    if (h.isEmpty()) return false
    if (h == "localhost" || h.endsWith(".localhost") || h.endsWith(".local") || h.endsWith(".lan") ||
        h.endsWith(".home") || h.endsWith(".internal") || h.endsWith(".home.arpa") || !h.contains('.') && !h.contains(':')) return true
    if (h.contains(':')) {
        // IPv6: loopback, link-local, unique-local, or an IPv4 address written as IPv6.
        return h == "::1" || h == "::" || h.startsWith("fe8") || h.startsWith("fe9") || h.startsWith("fea") || h.startsWith("feb") ||
            h.startsWith("fc") || h.startsWith("fd") || h.startsWith("::ffff:") && isHomeAddress(h.substringAfterLast(':'))
    }
    val p = h.split('.').map { it.toIntOrNull() ?: return false }
    if (p.size != 4) return false
    return p[0] == 10 || p[0] == 127 || p[0] == 0 || p[0] == 169 && p[1] == 254 || p[0] == 172 && p[1] in 16..31 ||
        p[0] == 192 && p[1] == 168 || p[0] == 100 && p[1] in 64..127
}

/** A copy of a song found on an addon, with the link to play it. */
data class AddonCopy(val addon: InstalledAddon, val track: AddonTrack, val stream: AddonStream)

/**
 * The installed addons and everything asked of them. The list, links and settings are kept in
 * encrypted storage (a link can carry a personal key), so they stay out of backups and logs.
 * Nothing here runs unless an addon is installed and something asks.
 */
class AddonRepository(context: Context) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val client = AddonClient(::showNotice, ::onMobileData)

    private fun onMobileData(): Boolean = runCatching {
        val cm = appContext.getSystemService(android.net.ConnectivityManager::class.java)
        cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR) == true
    }.getOrDefault(false)

    // Opened the first time addons are used, not at app start: setting it up costs CPU.
    private val prefs by lazy {
        runCatching { openPrefs() }.recoverCatching {
            // The phone's key store can be busy for a moment: asked once more before anything else.
            Thread.sleep(300)
            openPrefs()
        }.getOrElse {
            // Its key is gone (the file came from another phone, or the key was reset): what's in it
            // can't be read again, so it starts empty instead of failing every time.
            appContext.deleteSharedPreferences(PREFS)
            openPrefs()
        }
    }

    private fun openPrefs() = EncryptedSharedPreferences.create(
        appContext, PREFS,
        MasterKey.Builder(appContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
    )
    // Which addon copy each song played from last time (song id -> addon id + track id): not a
    // secret, so plain storage. Read once, written when a copy is found.
    private val matchPrefs by lazy { appContext.getSharedPreferences("addon_matches", Context.MODE_PRIVATE) }

    private val state = MutableStateFlow<List<InstalledAddon>>(emptyList())
    private val upgradeState = MutableStateFlow(false)
    private val upgradeYouTubeState = MutableStateFlow(true)
    private val upgradeTelegramState = MutableStateFlow(true)
    @Volatile private var loaded = false

    /** The installed addons, in the user's order. Read from storage on first use. */
    val addons: StateFlow<List<InstalledAddon>> get() { load(); return state }

    /** Whether YouTube and Telegram songs are swapped for an addon's copy while they play. */
    val upgradeEnabled: StateFlow<Boolean> get() { load(); return upgradeState }

    /** Cheap check for the player: true only when there's at least one addon, without opening storage
     * when the user never installed one. */
    val hasAddons: Boolean get() = appContext.getSharedPreferences("addon_flags", Context.MODE_PRIVATE).getBoolean("any", false)

    private fun current(): List<InstalledAddon> { load(); return state.value }

    @Synchronized private fun load() {
        if (loaded) return
        val list = runCatching {
            val array = JSONArray(prefs.getString("list", "[]"))
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val manifest = AddonManifest.parse(JSONObject(o.getString("manifest"))) ?: return@mapNotNull null
                val settings = o.optJSONObject("settings")?.let { s -> s.keys().asSequence().associateWith { s.optString(it) } }.orEmpty()
                InstalledAddon(o.getString("base"), manifest, o.optBoolean("enabled", true), settings, o.optBoolean("notices", true))
            }
        }.getOrElse { emptyList() }
        state.value = list
        upgradeState.value = runCatching { prefs.getBoolean("upgrade", false) }.getOrDefault(false)
        upgradeYouTubeState.value = runCatching { prefs.getBoolean("upgrade_youtube", true) }.getOrDefault(true)
        upgradeTelegramState.value = runCatching { prefs.getBoolean("upgrade_telegram", true) }.getOrDefault(true)
        loaded = true
    }

    @Synchronized private fun save(list: List<InstalledAddon>) {
        val array = JSONArray()
        list.forEach { a ->
            array.put(JSONObject().put("base", a.baseUrl).put("manifest", a.manifest.raw).put("enabled", a.enabled)
                .put("settings", JSONObject(a.settings)).put("notices", a.notices))
        }
        prefs.edit().putString("list", array.toString()).apply()
        appContext.getSharedPreferences("addon_flags", Context.MODE_PRIVATE).edit().putBoolean("any", list.isNotEmpty()).apply()
        state.value = list
        streams.clear()
        misses.clear()
    }

    fun setUpgradeEnabled(on: Boolean) {
        load()
        prefs.edit().putBoolean("upgrade", on).apply()
        upgradeState.value = on
    }

    /** Which songs the addons look for better copies of: YouTube songs, Telegram songs. */
    val upgradeYouTube: StateFlow<Boolean> get() { load(); return upgradeYouTubeState }
    val upgradeTelegram: StateFlow<Boolean> get() { load(); return upgradeTelegramState }

    fun setUpgradeYouTube(on: Boolean) {
        load()
        prefs.edit().putBoolean("upgrade_youtube", on).apply()
        upgradeYouTubeState.value = on
    }

    fun setUpgradeTelegram(on: Boolean) {
        load()
        prefs.edit().putBoolean("upgrade_telegram", on).apply()
        upgradeTelegramState.value = on
    }

    // ---- Installing and managing ----

    /** Reads the addon at [link], for the confirm sheet. Doesn't install it. */
    suspend fun preview(link: String): InstalledAddon {
        val (base, manifest) = client.fetchManifest(link)
        if (current().any { it.id == manifest.id }) throw AddonException("\"${manifest.name}\" is already installed.")
        return InstalledAddon(base, manifest, settings = defaults(manifest))
    }

    fun install(addon: InstalledAddon) {
        val list = current()
        if (list.any { it.id == addon.id }) return
        save(list + addon)
    }

    fun remove(id: String) {
        save(current().filter { it.id != id })
        // Songs it was matched to look again next time.
        withMatches { edit -> all.filterValues { (it as? String)?.startsWith("$id\n") == true }.keys.forEach { edit.remove(it) } }
    }

    fun setEnabled(id: String, on: Boolean) = save(current().map { if (it.id == id) it.copy(enabled = on) else it })

    fun setNotices(id: String, on: Boolean) = save(current().map { if (it.id == id) it.copy(notices = on) else it })

    fun move(id: String, by: Int) {
        val list = current().toMutableList()
        val from = list.indexOfFirst { it.id == id }.takeIf { it >= 0 } ?: return
        val to = (from + by).coerceIn(0, list.lastIndex)
        if (to == from) return
        list.add(to, list.removeAt(from))
        save(list)
    }

    fun setSetting(id: String, key: String, value: String?) = save(current().map { a ->
        if (a.id != id) a else a.copy(settings = if (value == null) a.settings - key else a.settings + (key to value))
    })

    /** Reads the manifest again (a new version may do more); settings stay. */
    suspend fun reload(id: String) {
        val old = current().firstOrNull { it.id == id } ?: return
        val (base, manifest) = client.fetchManifest(old.baseUrl)
        if (manifest.id != id) throw AddonException("That link now serves a different addon.")
        failures.remove(id)
        save(current().map { if (it.id == id) it.copy(baseUrl = base, manifest = manifest, settings = defaults(manifest) + it.settings) else it })
    }

    private fun defaults(manifest: AddonManifest) =
        manifest.settings.mapNotNull { f -> f.defaultValue?.let { f.key to it } }.toMap()

    // ---- Asking addons ----

    fun enabled(): List<InstalledAddon> = if (!hasAddons) emptyList() else current().filter { it.enabled }
    fun searchable(): List<InstalledAddon> = enabled().filter { it.manifest.canSearch }
    fun find(id: String): InstalledAddon? = if (!hasAddons) null else current().firstOrNull { it.id == id }

    /** Words for a song from the addons that offer them, in the user's order: synced ones first. */
    suspend fun lyrics(artist: String, title: String): String? {
        var plain: String? = null
        for (addon in enabled().filter { it.manifest.canLyrics }) {
            if (paused(addon.id)) continue
            val text = runCatching { guarded(addon) { client.lyrics(addon, artist, title) } }
                .getOrElse { e -> if (e is CancellationException) throw e; null } ?: continue
            if (SYNCED_LINE.containsMatchIn(text)) return text
            if (plain == null) plain = text
        }
        return plain
    }

    /**
     * Another addon's copy of an addon song whose own addon can't play it now: the same steps as
     * for any song (ISRC, then name). Null when none has it.
     */
    suspend fun copyElsewhere(song: SongEntity, isrc: String?): AddonCopy? = withTimeoutOrNull(PLAY_BUDGET_MS) {
        for (addon in enabled().filter { it.id != song.addonId && it.manifest.canFindCopies && it.manifest.canStream }) {
            if (paused(addon.id)) continue
            val track = runCatching { copyOn(addon, song, isrc, booleanArrayOf(false)) }.getOrElse { e -> if (e is CancellationException) throw e; null } ?: continue
            val stream = directStream(addon, track) ?: stream(addon.id, track.id) ?: continue
            return@withTimeoutOrNull AddonCopy(addon, track, stream)
        }
        null
    }

    private class CachedStream(val stream: AddonStream, val until: Long)
    private val streams = ConcurrentHashMap<String, CachedStream>()

    private fun rememberStream(addonId: String, trackId: String, stream: AddonStream) {
        if (streams.size > 500) streams.clear()
        val until = stream.expiresAtMillis?.minus(60_000) ?: (System.currentTimeMillis() + DEFAULT_LINK_LIFE_MS)
        if (until > System.currentTimeMillis()) streams["$addonId\n$trackId"] = CachedStream(stream, until)
    }

    fun forgetStream(addonId: String, trackId: String) { streams.remove("$addonId\n$trackId") }

    /** A link to play [trackId] on [addonId]: the one it gave earlier while still good, else a new one. */
    suspend fun stream(addonId: String, trackId: String): AddonStream? {
        streams["$addonId\n$trackId"]?.takeIf { it.until > System.currentTimeMillis() }?.let { return it.stream }
        val addon = find(addonId) ?: return null
        val stream = guarded(addon) { client.stream(addon, trackId) }?.takeIf { addon.mayOpen(it.url) } ?: return null
        rememberStream(addonId, trackId, stream)
        return stream
    }

    /** [stream] for a song waiting to start: an addon still preparing its file isn't waited on
     * for minutes; after [PLAY_BUDGET_MS] the other addons are asked instead. */
    suspend fun streamToPlay(addonId: String, trackId: String): AddonStream? =
        withTimeoutOrNull(PLAY_BUDGET_MS) { stream(addonId, trackId) }

    /** A link straight in a track: kept only when [mayOpen] allows it. */
    private fun directStream(addon: InstalledAddon, track: AddonTrack): AddonStream? =
        track.streamUrl?.takeIf { addon.mayOpen(it) }?.let { url -> AddonStream(url, track.format, null, null, url.substringBefore('?').endsWith(".m3u8", true), null, null,
            dash = url.substringBefore('?').endsWith(".mpd", true)) }

    /**
     * The first enabled addon (in the user's order) with a copy of [song], and a link to play it:
     * by ISRC first, then by name. A copy found before is asked first. Null when none has it, or
     * when it took longer than [budgetMs].
     */
    suspend fun findCopy(song: SongEntity, isrc: String?, budgetMs: Long = FIND_BUDGET_MS): AddonCopy? = withTimeoutOrNull(budgetMs) {
        val candidates = enabled().filter { it.manifest.canFindCopies }
        if (candidates.isEmpty()) return@withTimeoutOrNull null
        // None had it a moment ago: not asked again on every replay.
        val missKey = song.telegramMessageId
        misses[missKey]?.let { if (System.currentTimeMillis() - it < MISS_MEMORY_MS) return@withTimeoutOrNull null }
        known(song.telegramMessageId)?.let { (addonId, trackId) ->
            val addon = candidates.firstOrNull { it.id == addonId }
            if (addon != null) {
                val stream = stream(addonId, trackId)
                if (stream != null) return@withTimeoutOrNull AddonCopy(addon, placeholderTrack(song, addonId, trackId, isrc), stream)
            }
        }
        // An addon that was skipped or didn't answer leaves the song unknown, not missing.
        val trouble = booleanArrayOf(false)
        for (addon in candidates) {
            if (paused(addon.id)) { trouble[0] = true; continue }
            val track = runCatching { copyOn(addon, song, isrc, trouble) }.getOrElse { e -> if (e is CancellationException) throw e; trouble[0] = true; null } ?: continue
            val stream = directStream(addon, track) ?: stream(addon.id, track.id) ?: continue
            withMatches { it.putString(song.telegramMessageId.toString(), "${addon.id}\n${track.id}") }
            misses.remove(missKey)
            return@withTimeoutOrNull AddonCopy(addon, track, stream)
        }
        if (!trouble[0]) markMiss(song.telegramMessageId)
        null
    }

    /** No addon has a usable copy of [songId]: not asked again for a while. */
    fun markMiss(songId: Long) {
        if (misses.size > 500) misses.clear()
        misses[songId] = System.currentTimeMillis()
    }

    private val misses = ConcurrentHashMap<Long, Long>()

    /** Whether any enabled addon can use a song's ISRC, so it's only looked up when it helps. */
    fun wantsIsrc(): Boolean = enabled().any { it.manifest.canResolveIsrc || it.manifest.canResolve }

    private suspend fun copyOn(addon: InstalledAddon, song: SongEntity, isrc: String?, trouble: BooleanArray): AddonTrack? {
        val m = addon.manifest
        val failed = { trouble[0] = true }
        if (isrc != null && m.canResolveIsrc) guarded(addon, failed) { client.resolveIsrc(addon, isrc) }?.let { return it }
        if (m.canResolve) {
            val hit = guarded(addon, failed) { client.resolve(addon, song.title, song.artist, isrc, song.durationSeconds) }
            // It answered: its word stands, with or without a song.
            if (hit != null && hit.handled) return hit.track?.takeIf { sameRecording(song, it, isrc) }
        }
        if (!m.canSearch) return null
        // The main artist with the plain title first ("feat." and "(Remastered)" left out), then the
        // names as they are.
        val queries = listOf(
            "${song.artist.split(',', '&', ';').first().trim()} ${plainTitle(song.title)}".trim(),
            "${song.artist} ${song.title}".trim()
        ).distinctBy { it.lowercase() }
        for (q in queries) {
            val result = guarded(addon, failed) { client.search(addon, q, MATCH_LIMIT) } ?: continue
            result.tracks.firstOrNull { sameRecording(song, it, isrc) }?.let { return it }
        }
        return null
    }

    private fun plainTitle(title: String) = title
        .replace(Regex("\\s*[(\\[][^)\\]]*(feat|ft\\.|with |remaster|version|edit|mix)[^)\\]]*[)\\]]", RegexOption.IGNORE_CASE), "")
        .replace(Regex("\\s+(feat\\.?|ft\\.)\\s.*$", RegexOption.IGNORE_CASE), "")
        .trim().ifEmpty { title }

    /** Only the same recording replaces a song: same ISRC, or same name, artist and length. */
    private fun sameRecording(song: SongEntity, hit: AddonTrack, isrc: String?): Boolean {
        val hitIsrc = RecordingMatch.validIsrc(hit.isrc)
        if (isrc != null && hitIsrc != null) return hitIsrc == isrc
        if (!RecordingMatch.sameSong(song.title, song.artist, hit.title, hit.artist)) return false
        return song.durationSeconds <= 0 || hit.durationSeconds <= 0 || abs(song.durationSeconds - hit.durationSeconds) <= 3
    }

    private fun placeholderTrack(song: SongEntity, addonId: String, trackId: String, isrc: String?) =
        AddonTrack(addonId, trackId, song.title, song.artist, song.album, song.durationSeconds, null, isrc, null, null, null, false)

    private fun known(songId: Long): Pair<String, String>? =
        matchPrefs.getString(songId.toString(), null)?.split('\n')?.takeIf { it.size == 2 }?.let { it[0] to it[1] }

    /** Forget the copy [songId] played from, so the next play looks again. */
    fun forgetMatch(songId: Long) = withMatches { it.remove(songId.toString()) }

    /** Addon copies downloaded for library songs (see FlacUpgradeController.tryAddons). */
    val copies by lazy { AddonCopyCache(java.io.File(appContext.cacheDir, "addon_copies")) }

    private inline fun withMatches(block: android.content.SharedPreferences.(android.content.SharedPreferences.Editor) -> Unit) {
        val edit = matchPrefs.edit(); matchPrefs.block(edit); edit.apply()
    }

    // ---- Failures stay contained ----

    private class Failures(var count: Int, var pausedUntil: Long, var slow: Int = 0)
    private val failures = ConcurrentHashMap<String, Failures>()

    /** An addon that couldn't be reached several times in a row is left alone for a while. */
    fun paused(id: String) = (failures[id]?.pausedUntil ?: 0) > System.currentTimeMillis()

    private suspend fun <T> guarded(addon: InstalledAddon, onFail: () -> Unit = {}, block: suspend () -> T?): T? {
        if (paused(addon.id)) { onFail(); return null }
        return try {
            block().also { failures.remove(addon.id) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            onFail()
            // A server that can't be reached is paused soon; one that's slow or busy only after
            // many misses in a row, so a single slow song doesn't stop the rest.
            val f = failures.getOrPut(addon.id) { Failures(0, 0) }
            if ((e as? AddonException)?.unreachable == true) f.count++ else f.slow++
            if (f.count >= PAUSE_AFTER_FAILURES || f.slow >= PAUSE_AFTER_SLOW) {
                f.pausedUntil = System.currentTimeMillis() + PAUSE_MS; f.count = 0; f.slow = 0
            }
            null
        }
    }

    // ---- Notices ----

    private val shownNotices = ConcurrentHashMap<String, Long>()

    private fun showNotice(manifest: AddonManifest, notice: AddonNotice) {
        // Only from an addon that says it sends messages, and while the user lets it.
        if (!manifest.canNotify || current().firstOrNull { it.id == manifest.id }?.notices == false) return
        val key = notice.id ?: (manifest.id + "\n" + notice.message)
        val now = System.currentTimeMillis()
        val last = shownNotices[key]
        if (last != null && (notice.id != null || now - last < 60_000)) return
        // One message at a time from each addon, however many different ones it sends.
        val lastFromAddon = shownNotices[ADDON_PREFIX + manifest.id]
        if (lastFromAddon != null && now - lastFromAddon < NOTICE_GAP_MS) return
        if (shownNotices.size > 500) shownNotices.clear()
        shownNotices[key] = now
        shownNotices[ADDON_PREFIX + manifest.id] = now
        // Always led by the addon's own name, so a message can't pass for the app's or Telegram's.
        val text = listOfNotNull(manifest.name, notice.title?.takeIf { !it.equals(manifest.name, true) }, notice.message).joinToString(": ")
        main.post { AppMessages.show(appContext, text, long = true) }
    }

    companion object {
        // The encrypted storage's name (left out of backups: see backup_rules.xml).
        private const val PREFS = "addons"
        private const val ADDON_PREFIX = "\u0000addon:"
        private const val NOTICE_GAP_MS = 30_000L
        // Looking for one song's copy: the right one comes first, and fewer results answer faster.
        private const val MATCH_LIMIT = 3
        private const val DEFAULT_LINK_LIFE_MS = 30 * 60 * 1000L
        private const val FIND_BUDGET_MS = 60_000L
        // A song waiting to start can't wait as long as one already playing.
        private const val PLAY_BUDGET_MS = 25_000L
        private const val PAUSE_AFTER_FAILURES = 4
        private const val PAUSE_AFTER_SLOW = 8
        private const val PAUSE_MS = 3 * 60 * 1000L
        private const val MISS_MEMORY_MS = 60 * 60 * 1000L
        private val SYNCED_LINE = Regex("\\[\\d+:\\d+(\\.\\d+)?]")

        /** The song id of an addon track: a negative 64-bit hash, kept clear of YouTube's 32-bit ids. */
        fun songId(addonId: String, trackId: String): Long {
            var h = -0x340d631b7bdddcdbL // FNV-1a offset basis
            for (b in "addon:$addonId:$trackId".toByteArray()) { h = h xor (b.toLong() and 0xff); h *= 0x100000001b3L }
            return -((h and Long.MAX_VALUE) or (1L shl 40))
        }

        fun songFor(track: AddonTrack) = SongEntity(
            telegramMessageId = songId(track.addonId, track.id),
            telegramFileId = 0,
            title = track.title,
            artist = track.artist,
            album = track.album,
            durationSeconds = track.durationSeconds,
            albumArtUrl = track.artworkUrl,
            metadataEnriched = true,
            addonId = track.addonId,
            addonTrackId = track.id,
            isrc = RecordingMatch.validIsrc(track.isrc)
        )
    }
}
