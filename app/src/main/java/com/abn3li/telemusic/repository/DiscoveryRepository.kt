package com.abn3li.telemusic.repository

import com.abn3li.telemusic.data.browse.BrowseKind
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import com.abn3li.telemusic.data.browse.BrowseCollection
import com.abn3li.telemusic.data.browse.BrowseContent
import com.abn3li.telemusic.data.browse.BrowseParser
import com.abn3li.telemusic.data.browse.BrowseTrack
import com.abn3li.telemusic.data.browse.SearchFilter
import com.abn3li.telemusic.data.browse.HomeSection
import com.abn3li.telemusic.data.browse.InnertubeBrowseClient
import com.abn3li.telemusic.data.local.ImportedPlaylistDao
import com.abn3li.telemusic.data.local.ImportedPlaylistEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext

/** Coroutine-friendly front for [InnertubeBrowseClient] - every call in there blocks on a real
 * network request, so this is the only place that's ever touched from a ViewModel. This class
 * itself is a single app-wide instance (constructed once in TgMusicApp), which is what makes
 * the discovery caches app-wide rather than per-screen. Also owns the imported-playlists
 * table (a user-pinned Discovery entry stays until they remove it - see
 * DiscoveryViewModel.importPlaylist's own doc), since it's the same "things shown in
 * Discovery" concern as the home feed above. */
class DiscoveryRepository(
    private val importedPlaylistDao: ImportedPlaylistDao,
    // Where the Search tab's categories are kept between runs (see [genres]).
    private val genresFile: File,
    private val client: InnertubeBrowseClient = InnertubeBrowseClient()
) {
    @Volatile private var cachedNewReleases: HomeSection? = null
    @Volatile private var cachedGenres: List<BrowseCollection>? = null
    @Volatile private var cachedMoods: List<BrowseCollection>? = null
    private val moodsFile get() = File(genresFile.parentFile, "moods.json")
    private val accountPlaylistsFile get() = File(genresFile.parentFile, "account_playlists.json")
    @Volatile private var cachedCommunity: HomeSection? = null
    private val accountGeneration = java.util.concurrent.atomic.AtomicLong()
    private val accountCacheLock = Any()
    private val personalCache = HomeFeedCache<List<com.abn3li.telemusic.data.browse.HomeShelf>>(android.os.SystemClock::elapsedRealtime)
    private val accountPlaylistsCache = HomeFeedCache<List<BrowseCollection>>(android.os.SystemClock::elapsedRealtime)
    private val cachedPersonal get() = personalCache.value

    fun personalHomeIsStale(): Boolean = personalCache.isStale()
    fun personalHomeIfLoaded(): List<com.abn3li.telemusic.data.browse.HomeShelf>? = cachedPersonal

    /** The signed-in account's own Home feed - Quick picks, your mixes, Listen again, albums and
     * playlists recommended for you - as YouTube Music lays it out: its first page and up to
     * [PERSONAL_FEED_PAGES] - 1 more. Refreshes on demand or after 30 minutes when visited;
     * failed refreshes keep the last successful feed and its original age. */
    suspend fun personalHome(force: Boolean = false): List<com.abn3li.telemusic.data.browse.HomeShelf>? =
        personalCache.getOrLoad(force) {
        withContext(Dispatchers.IO) {
            runCatching {
                val shelves = LinkedHashMap<String, com.abn3li.telemusic.data.browse.HomeShelf>()
                var page = client.browse(InnertubeBrowseClient.HOME_BROWSE_ID)
                var pages = 1
                while (true) {
                    BrowseParser.parseHomeShelves(page).forEach { shelves.putIfAbsent(it.title, it) }
                    if (pages >= PERSONAL_FEED_PAGES) break
                    val token = BrowseParser.findContinuationToken(page) ?: break
                    page = client.browseContinuation(token)
                    pages++
                }
                withNewReleases(shelves.values.toList())
            }.onFailure { e -> android.util.Log.e("DiscoveryRepo", "personalHome(): fetch/parse failed", e) }
                .getOrNull()
                ?.takeIf { it.isNotEmpty() }
        }
    }

    /** Like YouTube Music's app, the feed carries a New releases shelf; the website's feed often
     * leaves it out, so it's read from the New releases page itself (as this account) and put
     * after the first few shelves. One request per Home load; a failure just leaves it out. */
    private fun withNewReleases(shelves: List<com.abn3li.telemusic.data.browse.HomeShelf>): List<com.abn3li.telemusic.data.browse.HomeShelf> {
        if (shelves.any { it.title.contains("new release", ignoreCase = true) }) return shelves
        val releases = runCatching {
            BrowseParser.parseNewReleasesShelf(client.browse(NEW_RELEASES_PAGE_ID), NEW_RELEASES_TITLE)
        }.onFailure { e -> android.util.Log.w("DiscoveryRepo", "New releases not read: ${e.message}") }
            .getOrNull() ?: return shelves
        return shelves.toMutableList().apply { add(minOf(NEW_RELEASES_POSITION, size), releases) }
    }

    private val _hiddenFromHome = kotlinx.coroutines.flow.MutableStateFlow<Set<String>>(emptySet())
    /** Songs (by video id) and cards (by browse id) said to be not interesting since the app started:
     * the feed already on the phone still lists them; YouTube leaves them out of the next one. */
    val hiddenFromHome: kotlinx.coroutines.flow.StateFlow<Set<String>> = _hiddenFromHome

    /** Tells YouTube the account's [opinion] of the item [id]; one that hides it takes it off Home
     * at once, and puts it back if YouTube didn't take it. True once YouTube has. */
    suspend fun sendOpinion(id: String, opinion: com.abn3li.telemusic.data.browse.FeedOpinion): Boolean {
        if (opinion.hides) _hiddenFromHome.update { it + id }
        val sent = tellYouTube(opinion.token)
        if (!sent && opinion.hides) _hiddenFromHome.update { it - id }
        return sent
    }

    /** Takes [opinion] back, on YouTube and on Home. */
    suspend fun undoOpinion(id: String, opinion: com.abn3li.telemusic.data.browse.FeedOpinion): Boolean {
        val sent = tellYouTube(opinion.undoToken ?: return false)
        if (sent) _hiddenFromHome.update { it - id }
        return sent
    }

    private suspend fun tellYouTube(token: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { client.sendOpinion(token) }
            .onFailure { e -> android.util.Log.w("DiscoveryRepo", "Feedback not taken: ${e.message}") }.isSuccess
    }

    /** After signing in or out: what was read as the old account (or anonymously) goes. */
    fun forgetAccountContent() {
        synchronized(accountCacheLock) {
            accountGeneration.incrementAndGet()
            personalCache.clear()
            _hiddenFromHome.value = emptySet()
            accountPlaylistsCache.clear()
            cachedNewReleases = null
            cachedCommunity = null
            relatedCache.clear()
        }
    }

    /** The account playlists already in memory (even if due a refresh), for showing at once. */
    fun accountPlaylistsIfLoaded(): List<BrowseCollection>? = accountPlaylistsCache.value

    private val _accountPlaylistsChanged = kotlinx.coroutines.flow.MutableStateFlow(0)
    /** Goes up when a playlist is made here, so open pages read the list again. */
    val accountPlaylistsChanged: kotlinx.coroutines.flow.StateFlow<Int> = _accountPlaylistsChanged

    /** A playlist just made here: listed at once, under Liked Songs, without waiting for YouTube. */
    fun accountPlaylistAdded(sessionId: String, playlist: BrowseCollection) {
        accountPlaylistsCache.update { list ->
            val (liked, others) = list.partition { it.browseId == "VLLM" }
            (liked + playlist + others).distinctBy { it.browseId }
        }
        accountPlaylistsCache.value?.let { saveAccountPlaylists(sessionId, it) }
        _accountPlaylistsChanged.value++
    }

    /** A playlist taken out of the account here (deleted, or no longer saved). */
    fun accountPlaylistRemoved(sessionId: String, browseId: String) = changeAccountPlaylists(sessionId) { list -> list.filterNot { it.browseId == browseId } }

    /** A playlist renamed here. */
    fun accountPlaylistRenamed(sessionId: String, browseId: String, title: String) =
        changeAccountPlaylists(sessionId) { list -> list.map { if (it.browseId == browseId) it.copy(title = title) else it } }

    private fun changeAccountPlaylists(sessionId: String, change: (List<BrowseCollection>) -> List<BrowseCollection>) {
        accountPlaylistsCache.update(change)
        accountPlaylistsCache.value?.let { saveAccountPlaylists(sessionId, it) }
        _accountPlaylistsChanged.value++
    }

    /** The account playlists saved on the phone by the last load for this [sessionId]: Library
     * shows them at once after the app starts, while the fresh list loads. A list saved for
     * another session (signed out, or another account) is never shown, and is deleted. */
    suspend fun savedAccountPlaylists(sessionId: String?): List<BrowseCollection>? = withContext(Dispatchers.IO) {
        if (sessionId == null || !accountPlaylistsFile.exists()) return@withContext null
        runCatching {
            val saved = JSONObject(accountPlaylistsFile.readText())
            if (saved.optString("session") != sessionId) {
                accountPlaylistsFile.delete()
                return@runCatching null
            }
            val array = saved.getJSONArray("playlists")
            (0 until array.length()).mapNotNull { i ->
                val o = array.optJSONObject(i) ?: return@mapNotNull null
                val browseId = o.optString("browseId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
                BrowseCollection(browseId, o.optString("params").ifBlank { null }, o.optString("title"),
                    o.optString("subtitle").ifBlank { null }, o.optString("thumbnail").ifBlank { null }, BrowseKind.PLAYLIST)
            }.takeIf { it.isNotEmpty() }
        }.getOrNull()
    }

    private fun saveAccountPlaylists(sessionId: String, playlists: List<BrowseCollection>) {
        runCatching {
            val array = JSONArray()
            playlists.forEach {
                array.put(JSONObject().put("browseId", it.browseId).put("params", it.params ?: "").put("title", it.title)
                    .put("subtitle", it.subtitle ?: "").put("thumbnail", it.thumbnailUrl ?: ""))
            }
            accountPlaylistsFile.writeText(JSONObject().put("session", sessionId).put("playlists", array).toString())
        }.onFailure { e -> android.util.Log.w("DiscoveryRepo", "account playlists not saved", e) }
    }

    /** Saved/followed playlists from the signed-in YouTube Music library, not URL imports.
     * A fresh list is also saved on the phone for [sessionId] (see [savedAccountPlaylists]). */
    suspend fun accountPlaylists(sessionId: String? = null): List<BrowseCollection>? = accountPlaylistsCache.getOrLoad(false) {
        withContext(Dispatchers.IO) {
            try {
                val playlists = LinkedHashMap<String, BrowseCollection>()
                val seenTokens = HashSet<String>()
                var page = client.browse("FEmusic_liked_playlists")
                while (true) {
                    BrowseParser.parseBrowseContent(page).collections
                        .filter { it.browseId.startsWith("VL") && it.browseId != "VLSE" && !it.isPodcast }
                        .forEach { playlists.putIfAbsent(it.browseId, it) }
                    val token = BrowseParser.findContinuationToken(page) ?: break
                    if (!seenTokens.add(token)) break
                    page = client.browseContinuation(token)
                }
                // YouTube sometimes omits its built-in Liked Songs tile from this grid.
                val liked = playlists.remove("VLLM") ?: BrowseCollection(
                    "VLLM", null, "Liked Songs", "YouTube Music", null, BrowseKind.PLAYLIST)
                (listOf(liked) + playlists.values).also { list -> sessionId?.let { saveAccountPlaylists(it, list) } }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                android.util.Log.w("DiscoveryRepo", "Account playlists could not be loaded", error)
                null
            }
        }
    }

    /** Every page of [browseId] in the account's library (saved albums, subscribed artists), or
     * null when it couldn't be read. */
    suspend fun accountLibrary(browseId: String, kind: BrowseKind): List<BrowseCollection>? = withContext(Dispatchers.IO) {
        try {
            val found = LinkedHashMap<String, BrowseCollection>()
            val seenTokens = HashSet<String>()
            var page = client.browse(browseId)
            while (true) {
                BrowseParser.parseBrowseContent(page).collections.filter { it.kind == kind }.forEach { found.putIfAbsent(it.browseId, it) }
                val token = BrowseParser.findContinuationToken(page) ?: break
                if (!seenTokens.add(token)) break
                page = client.browseContinuation(token)
            }
            found.values.toList()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            android.util.Log.w("DiscoveryRepo", "Account library $browseId could not be loaded", error)
            null
        }
    }

    /** Saves an album in the account's library, or takes it out, by its own playlist. */
    suspend fun setAlbumSaved(albumPlaylistId: String, saved: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching { client.setPlaylistSaved(albumPlaylistId, saved) }.isSuccess
    }

    /** An album page's own playlist id, read from the page (for albums added before it was known). */
    suspend fun albumPlaylistId(albumBrowseId: String): String? = withContext(Dispatchers.IO) {
        runCatching { Regex("OLAK5uy_[A-Za-z0-9_-]+").find(client.browse(albumBrowseId).toString())?.value }.getOrNull()
    }

    suspend fun setArtistSubscribed(channelId: String, subscribed: Boolean): Boolean = withContext(Dispatchers.IO) {
        runCatching { client.setSubscribed(channelId, subscribed) }.isSuccess
    }

    /** The signed-in account's name and picture, or nulls when they couldn't be read. */
    suspend fun accountProfile(): Pair<String?, String?> = withContext(Dispatchers.IO) {
        runCatching { BrowseParser.parseAccountProfile(client.accountMenu()) }
            .onFailure { e -> android.util.Log.w("DiscoveryRepo", "account profile not read: ${e.message}") }
            .getOrDefault(null to null)
    }

    private val relatedMutex = kotlinx.coroutines.sync.Mutex()
    private val relatedCache = LinkedHashMap<String, List<BrowseTrack>>()

    /** Asked only when the queue's You Might Like tab opens; a small session cache avoids repeated requests. */
    suspend fun relatedSongs(videoId: String, force: Boolean = false): List<BrowseTrack> {
        relatedMutex.lock()
        try {
            val generation = synchronized(accountCacheLock) {
                if (!force) relatedCache[videoId]?.let { return it }
                accountGeneration.get()
            }
            val tracks = withContext(Dispatchers.IO) {
                val browseId = BrowseParser.relatedBrowseId(client.next(videoId))
                    ?: return@withContext emptyList<BrowseTrack>()
                BrowseParser.parseRelatedSongs(client.browse(browseId)).filter { it.videoId != videoId }
            }
            return synchronized(accountCacheLock) {
                if (generation != accountGeneration.get()) return@synchronized emptyList()
                relatedCache[videoId] = tracks
                if (relatedCache.size > 20) relatedCache.remove(relatedCache.keys.first())
                tracks
            }
        } finally {
            relatedMutex.unlock()
        }
    }

    /** YouTube Music's new releases, for Home. Of the anonymous home feed itself only the
     * community playlists are used (see [communityPlaylists]); its other shelves aren't shown. */
    suspend fun newReleases(force: Boolean = false): HomeSection? {
        val generation = synchronized(accountCacheLock) {
            if (!force) cachedNewReleases?.let { return it }
            accountGeneration.get()
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                BrowseParser.parseGridAsSection(
                    client.browse(InnertubeBrowseClient.NEW_RELEASES_BROWSE_ID),
                    "New releases"
                )
            }.onFailure { e -> android.util.Log.e("DiscoveryRepo", "newReleases(): fetch/parse failed", e) }
                .getOrNull()
                ?.let { section -> synchronized(accountCacheLock) {
                    if (generation != accountGeneration.get()) null
                    else section.also { if (it.items.isNotEmpty()) cachedNewReleases = it }
                } }
        }
    }

    /** Listener-made playlists YouTube Music is showing for this region, for Home. They sit in
     * the home feed - on its first page or one of the next few - so this reads at most
     * [COMMUNITY_FEED_PAGES] pages, once; the result (even an empty one, where a region has no
     * such shelf) is kept for the rest of the run. Null only when the feed couldn't be read, so
     * the next visit to Home tries again. */
    suspend fun communityPlaylists(force: Boolean = false): HomeSection? {
        val generation = synchronized(accountCacheLock) {
            if (!force) cachedCommunity?.let { return it }
            accountGeneration.get()
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val found = LinkedHashMap<String, BrowseCollection>()
                var page = client.browse(InnertubeBrowseClient.HOME_BROWSE_ID)
                var pages = 1
                while (true) {
                    BrowseParser.parseCommunityPlaylists(page).forEach { found.putIfAbsent(it.browseId, it) }
                    if (found.isNotEmpty() || pages >= COMMUNITY_FEED_PAGES) break
                    val token = BrowseParser.findContinuationToken(page) ?: break
                    page = client.browseContinuation(token)
                    pages++
                }
                HomeSection(COMMUNITY_TITLE, found.values.toList())
            }.onFailure { e -> android.util.Log.e("DiscoveryRepo", "communityPlaylists(): fetch/parse failed", e) }
                .getOrNull()
                ?.let { section -> synchronized(accountCacheLock) {
                    if (generation != accountGeneration.get()) null
                    else section.also { cachedCommunity = it }
                } }
        }
    }

    /** The Search tab's categories if they're already in memory - lets the page start with them
     * instead of a spinner. */
    fun genresIfLoaded(): List<BrowseCollection>? = cachedGenres

    /** The real Genres chips (see BrowseParser.parseGenreChips) - each one opens a real page of
     * playlists for that genre through [browse] like any other card. Kept in memory, and saved
     * on the phone: after the first time they show at once, offline too. Only a phone that has
     * never loaded them waits for the network here. */
    suspend fun genres(): List<BrowseCollection> {
        cachedGenres?.let { return it }
        return withContext(Dispatchers.IO) {
            readSavedGenres()?.also { cachedGenres = it } ?: fetchGenres()
        }
    }

    /** Called once when the app starts, in the background: puts the saved categories in memory
     * right away, then refreshes them from YouTube Music for next time. One request per run. */
    suspend fun preloadGenres() = withContext(Dispatchers.IO) {
        if (cachedGenres == null) readSavedGenres()?.let { cachedGenres = it }
        if (cachedMoods == null) readSavedChips(moodsFile)?.let { cachedMoods = it }
        if (genresRefreshed) return@withContext
        genresRefreshed = true
        fetchGenres()
    }

    @Volatile private var genresRefreshed = false

    /** From the network; a good answer replaces what's in memory and on the phone, a failed one
     * (offline) leaves both as they were. */
    private fun fetchGenres(): List<BrowseCollection> =
        runCatching {
            // One request holds both grids: the Search categories and Home's mood buttons.
            val page = client.browse(InnertubeBrowseClient.GENRES_BROWSE_ID)
            BrowseParser.parseMoodChips(page).takeIf { it.isNotEmpty() }?.let { cachedMoods = it; saveChips(moodsFile, it) }
            BrowseParser.parseGenreChips(page)
        }
            .onFailure { e -> android.util.Log.e("DiscoveryRepo", "genres(): fetch/parse failed", e) }
            .getOrElse { emptyList() }
            .also { if (it.isNotEmpty()) { cachedGenres = it; saveGenres(it) } }
            .ifEmpty { cachedGenres.orEmpty() }

    /** Home's mood buttons (Relax, Sleep, Sad...) if in memory or saved on the phone - a small
     * file, read right away so the buttons are there with the page's first frame at launch. */
    fun moodsIfLoaded(): List<BrowseCollection>? = cachedMoods ?: readSavedChips(moodsFile)?.also { cachedMoods = it }

    /** Home's mood buttons: from memory, else saved on the phone, else the same one request the
     * Search categories use. */
    suspend fun moods(): List<BrowseCollection> {
        cachedMoods?.let { return it }
        return withContext(Dispatchers.IO) {
            readSavedChips(moodsFile)?.also { cachedMoods = it } ?: run { fetchGenres(); cachedMoods.orEmpty() }
        }
    }

    private fun readSavedGenres(): List<BrowseCollection>? = readSavedChips(genresFile)

    private fun readSavedChips(file: File): List<BrowseCollection>? = runCatching {
        if (!file.exists()) return null
        val array = JSONArray(file.readText())
        (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val browseId = o.optString("browseId").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            val title = o.optString("title").takeIf { it.isNotBlank() } ?: return@mapNotNull null
            BrowseCollection(browseId, o.optString("params").takeIf { it.isNotBlank() }, title, null, null, BrowseKind.OTHER)
        }.takeIf { it.isNotEmpty() }
    }.getOrNull()

    private fun saveGenres(genres: List<BrowseCollection>) = saveChips(genresFile, genres)

    private fun saveChips(file: File, chips: List<BrowseCollection>) {
        runCatching {
            val array = JSONArray()
            chips.forEach { array.put(JSONObject().put("browseId", it.browseId).put("params", it.params ?: "").put("title", it.title)) }
            file.writeText(array.toString())
        }.onFailure { e -> android.util.Log.w("DiscoveryRepo", "genres not saved", e) }
    }

    /** Songs for a search, from YouTube Music's own Songs tab - one request. */
    suspend fun searchSongs(query: String): List<BrowseTrack> = withContext(Dispatchers.IO) {
        runCatching { BrowseParser.parseSearchSongs(client.search(query, SearchFilter.SONGS)) }
            .onFailure { e -> android.util.Log.e("DiscoveryRepo", "searchSongs(\"$query\") failed", e) }
            .getOrElse { emptyList() }
    }

    /** Albums, artists or playlists for a search ([filter]). Logged with its count, so an
     * empty tab on some phone (YouTube shapes results by region) can be traced. */
    suspend fun searchCollections(query: String, filter: SearchFilter): List<BrowseCollection> = withContext(Dispatchers.IO) {
        runCatching { BrowseParser.parseSearchCollections(client.search(query, filter)) }
            .onFailure { e -> android.util.Log.e("DiscoveryRepo", "search(\"$query\", $filter) failed", e) }
            .getOrElse { emptyList() }
            .also { android.util.Log.d("DiscoveryRepo", "search(\"$query\", $filter): ${it.size} results") }
    }

    private val artistOfVideoCache = java.util.concurrent.ConcurrentHashMap<String, BrowseCollection>()

    /**
     * Whether [videoId] is a music video and, if so, its song version (see SongVersions): YouTube
     * Music's own pairing when the account is signed in (with the time map between the two), else
     * a song of the same name and artist, no longer than the video, from a Songs search. Null when
     * the answer couldn't be read (try again later); a [SongVersions.Lookup] otherwise.
     */
    suspend fun songVersion(videoId: String, title: String, artist: String, seconds: Int): com.abn3li.telemusic.data.youtube.SongVersions.Lookup? =
        withContext(Dispatchers.IO) {
            val next = runCatching { client.next(videoId) }.getOrNull() ?: return@withContext null
            // An answer without the video's own row (a refusal, an empty page) says nothing:
            // asked again next time rather than remembered as "no song version".
            val lookup = com.abn3li.telemusic.data.youtube.SongVersions.parseNext(next, videoId) ?: return@withContext null
            if (!lookup.isVideo || lookup.pair != null) return@withContext lookup
            val songs = runCatching { BrowseParser.parseSearchSongs(client.search("$title $artist".trim(), SearchFilter.SONGS)) }
                .getOrNull() ?: return@withContext null
            val match = songs.take(6).firstOrNull { song ->
                song.videoId != videoId &&
                    RecordingMatch.sameSong(title, artist, song.title, song.artist) &&
                    (seconds <= 0 || song.durationSeconds <= 0 || song.durationSeconds <= seconds + 5)
            } ?: return@withContext lookup
            com.abn3li.telemusic.data.youtube.SongVersions.Lookup(true,
                com.abn3li.telemusic.data.youtube.SongVersions.Pair(match.videoId, emptyList()))
        }

    /**
     * Who made [videoId], as a page to open: the artist in the song's own byline on YouTube Music
     * (or a podcast episode's show). Failing that, the closest artist found by [name]. Remembered
     * per song for the run.
     */
    suspend fun artistOfVideo(videoId: String, name: String): BrowseCollection? = withContext(Dispatchers.IO) {
        artistOfVideoCache[videoId]?.let { return@withContext it }
        val found = runCatching { BrowseParser.parseArtistOfVideo(client.next(videoId), videoId) }
            .onFailure { e -> android.util.Log.w("DiscoveryRepo", "artist of $videoId not read: ${e.message}") }
            .getOrNull()
            ?: name.takeIf { it.isNotBlank() }?.let { query ->
                runCatching {
                    val artists = BrowseParser.parseSearchCollections(client.search(query, SearchFilter.ARTISTS))
                        .filter { it.kind == BrowseKind.ARTIST }
                    val first = query.split(",", "&", " x ", " feat", " ft.").first().trim()
                    artists.firstOrNull { it.title.equals(first, ignoreCase = true) } ?: artists.firstOrNull()
                }.getOrNull()
            }
        found?.also { artistOfVideoCache[videoId] = it }
    }

    suspend fun browse(browseId: String, params: String?): BrowseContent = withContext(Dispatchers.IO) {
        // Home's "See All" for community playlists: the list already fetched, shown as a grid.
        if (browseId == COMMUNITY_BROWSE_ID) {
            return@withContext BrowseContent(collections = communityPlaylists()?.items.orEmpty())
        }
        // Now Playing's artist name: the page of who made the playing song, found first.
        if (browseId.startsWith(ARTIST_OF_PREFIX)) {
            val target = artistOfVideo(browseId.removePrefix(ARTIST_OF_PREFIX), params.orEmpty())
                ?: return@withContext BrowseContent()
            val content = browse(target.browseId, target.params)
            return@withContext content.copy(artist = content.artist?.copy(channelId = target.browseId))
        }
        // A signed-in Home shelf that has no page of its own: everything the shelf holds.
        if (browseId.startsWith(SHELF_BROWSE_PREFIX)) {
            val shelf = cachedPersonal?.firstOrNull { it.title == browseId.removePrefix(SHELF_BROWSE_PREFIX) }
            val hidden = _hiddenFromHome.value
            return@withContext BrowseContent(tracks = shelf?.tracks.orEmpty().filterNot { it.videoId in hidden },
                collections = shelf?.collections.orEmpty().filterNot { it.browseId in hidden })
        }
        runCatching {
            val raw = client.browse(browseId, params)
            // An artist's page is its own shape: top songs plus shelves, no track list to page.
            BrowseParser.parseArtistPage(raw)?.let { artist -> return@runCatching BrowseContent(artist = artist) }
            val isCategory = browseId.startsWith(InnertubeBrowseClient.GENRES_BROWSE_ID)
            val ownSongs = if (browseId.startsWith("VL")) BrowseParser.playlistSongs(raw) else null
            var content = BrowseParser.parseBrowseContent(raw, includeSongCards = isCategory, songs = ownSongs ?: raw)
            if (browseId.startsWith("VL")) content = content.copy(account = BrowseParser.parsePlaylistAccount(raw))
            if (browseId.startsWith("MPRE")) content = content.copy(
                albumPlaylistId = Regex("OLAK5uy_[A-Za-z0-9_-]+").find(raw.toString())?.value)
            if (content.tracks.isEmpty() && content.collections.isEmpty()) {
                // A real HTTP 200 with a page shape the parser doesn't recognize looks identical
                // to a genuinely empty page from the outside - this cheap summary (booleans only,
                // never the raw response body) is what turned "check your connection" reports
                // into actually diagnosable ones (see this repo's own investigation history).
                val rawText = raw.toString()
                android.util.Log.w(
                    "DiscoveryRepo",
                    "browse(browseId=$browseId, params=$params): parsed empty. " +
                        "topLevelKeys=${raw.keys().asSequence().toList()} " +
                        "hasMusicShelf=${rawText.contains("musicShelfRenderer")} " +
                        "hasResponsiveListItem=${rawText.contains("musicResponsiveListItemRenderer")} " +
                        "responseLength=${rawText.length}"
                )
            }

            // A track list longer than one page (a playlist/album past roughly its first 100
            // tracks) comes back with a continuation token instead of the rest inline - without
            // following it, a long playlist silently only ever showed its first page. Capped at
            // 25 extra pages (~2500+ tracks) as a sanity limit against a malformed response
            // looping forever, not a real-world playlist length concern.
            // A category's continuation can belong to just one carousel. Its other shelves
            // must stay alongside the songs; their own cards open the full playlists/pages.
            if (content.tracks.isNotEmpty() && !isCategory) {
                val allTracks = LinkedHashMap<String, com.abn3li.telemusic.data.browse.BrowseTrack>()
                content.tracks.forEach { allTracks[it.videoId] = it }
                var page = ownSongs ?: raw
                var pages = 0
                while (pages < 25) {
                    val token = BrowseParser.findContinuationToken(page) ?: break
                    val next = client.browseContinuation(token)
                    page = if (ownSongs != null) BrowseParser.playlistSongs(next) ?: next else next
                    val pageContent = BrowseParser.parseBrowseContent(page)
                    if (pageContent.tracks.isEmpty()) break
                    pageContent.tracks.forEach { allTracks[it.videoId] = it }
                    pages++
                }
                // An album's rows carry no artist or artwork of their own - both are the album's.
                val header = content.header
                content = content.copy(tracks = allTracks.values.map { t ->
                    t.copy(
                        artist = t.artist.ifBlank { header?.artist?.takeIf { it.isNotBlank() } ?: "Unknown artist" },
                        thumbnailUrl = t.thumbnailUrl ?: header?.thumbnailUrl
                    )
                })
            }
            content
        }
            .onFailure { e -> android.util.Log.e("DiscoveryRepo", "browse(browseId=$browseId, params=$params) failed", e) }
            .getOrElse { BrowseContent() }
            .also { android.util.Log.d("DiscoveryRepo", "browse(browseId=$browseId): ${it.tracks.size} tracks, ${it.collections.size} collections, artist=${it.artist != null}") }
    }

    fun observeImportedPlaylists(): Flow<List<ImportedPlaylistEntity>> = importedPlaylistDao.observeAll()

    suspend fun saveImportedPlaylist(playlist: ImportedPlaylistEntity) = withContext(Dispatchers.IO) {
        importedPlaylistDao.upsert(playlist)
    }

    suspend fun removeImportedPlaylist(browseId: String) = withContext(Dispatchers.IO) {
        importedPlaylistDao.delete(browseId)
    }

    companion object {
        const val COMMUNITY_TITLE = "Community Playlists"
        /** Not a YouTube id: opens the community playlists already loaded for Home (see [browse]). */
        const val COMMUNITY_BROWSE_ID = "telemusic_community_playlists"
        /** Not a YouTube id: "the artist of video <id>" (Now Playing's artist name), resolved
         * by [artistOfVideo] when the page loads; its params are the artist's name. */
        const val ARTIST_OF_PREFIX = "telemusic_artist_of:"
        /** Not a YouTube id either: "Show all" of a signed-in Home shelf with no page of its own. */
        const val SHELF_BROWSE_PREFIX = "telemusic_shelf:"
        private const val COMMUNITY_FEED_PAGES = 4
        // The website's feed is ~5 pages; YouTube Music's app shows all of them.
        private const val PERSONAL_FEED_PAGES = 6
        private const val NEW_RELEASES_PAGE_ID = "FEmusic_new_releases"
        private const val NEW_RELEASES_TITLE = "New releases"
        private const val NEW_RELEASES_POSITION = 3
    }
}
