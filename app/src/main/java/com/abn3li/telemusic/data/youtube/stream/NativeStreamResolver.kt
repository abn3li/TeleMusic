package com.abn3li.telemusic.data.youtube.stream

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.abn3li.telemusic.data.download.YtDlpStreamResult
import com.abn3li.telemusic.data.network.AppHttp
import com.abn3li.telemusic.playback.SabrSessions
import com.abn3li.telemusic.playback.StreamRequests
import com.metrolist.innertubex.InnerTube
import com.metrolist.innertubex.cipher.RemotePlayerConfigStore
import com.metrolist.innertubex.cipher.YouTubeCipherService
import com.metrolist.innertubex.extraction.AudioQuality
import com.metrolist.innertubex.extraction.ContentHints
import com.metrolist.innertubex.extraction.ExtractedStream
import com.metrolist.innertubex.extraction.InnerTubeExtractor
import com.metrolist.innertubex.extraction.StreamResolveException
import com.metrolist.innertubex.extraction.YtConfigParserImpl
import com.metrolist.innertubex.extraction.strategy.ClientFailureKind
import com.metrolist.innertubex.extraction.strategy.ClientHealthScope
import com.metrolist.innertubex.extraction.strategy.ContentAwareFallbackStrategy
import com.metrolist.innertubex.extraction.strategy.PlaybackClientCatalog
import com.metrolist.innertubex.extraction.strategy.PlaybackTransport
import com.metrolist.innertubex.models.YouTubeClient
import io.ktor.client.HttpClient
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.compression.ContentEncoding
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.statement.bodyAsText
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * Looks a song's audio link up straight from YouTube's player API, in Kotlin: the client order,
 * player script, signature and token handling of [InnerTubeExtractor], with a WebView-minted token
 * ([WebTokenProvider]) for the clients that need one. A song served only over SABR comes back as a
 * SabrSessions link; a song with no file link at all, as an HLS playlist.
 *
 * Remembers what went wrong: a client whose link was refused is skipped for that song for a
 * while, clients that keep failing on this network drop down the order ([ClientHealthTracker]),
 * a refused token makes the tokenless client go first ([WebPoTokenHealth]), and YouTube asking
 * to slow down pauses lookups ([ExtractionCooldown]).
 *
 * Nothing here runs until the first lookup, and the token's WebView process closes itself when
 * idle. Returns null when no client gave a stream, so the caller falls back to yt-dlp.
 */
object NativeStreamResolver {
    private const val TAG = "NativeStream"
    private const val RESOLVE_TIMEOUT_MS = 55_000L
    private const val DIRECT_AUDIO_TIMEOUT_MS = 10_000L
    private const val PREFERRED_CLIENT_TIMEOUT_MS = 20_000L
    private const val TOKENLESS_AUDIO_TIMEOUT_MS = 8_000L
    private const val HLS_MANIFEST_TIMEOUT_MS = 4_000L
    private const val FAILED_PROFILE_TTL_MS = 120_000L
    private const val MAX_PLAYED_LINKS = 32
    private const val PREMIUM_ITAG = 774
    private const val PREMIUM_PROBES = 3
    private const val PREMIUM_YES = "yes"
    private const val PREMIUM_NO = "no"
    private const val QUALITY_KEY = "quality"

    // Tried last: they give a link without a token, but YouTube cuts it off partway.
    private val CUTOFF_PROFILES = setOf("VISIONOS_0_1__nopo", "VISIONOS_SABR__nopo")

    @Volatile private var appContext: Context? = null

    fun init(context: Context) {
        appContext = context.applicationContext
        PlaybackNetwork.init(context)
        SabrSessions.onAttestationPending = { link -> scope.launch { reportSabrAttestationPending(link) } }
        qualityState.value = qualityPrefs.getString(QUALITY_KEY, null)
            ?.let { saved -> YouTubeQuality.entries.firstOrNull { it.name == saved } } ?: YouTubeQuality.HIGH
        publishPremium()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val httpClient: HttpClient by lazy {
        HttpClient(OkHttp) {
            // Through the DNS picked in Settings, like the rest of the app.
            engine { preconfigured = AppHttp.client.newBuilder().addInterceptor(SmallestAudio).build() }
            install(ExtractionHttpCooldown)
            install(ContentNegotiation) {
                json(Json { ignoreUnknownKeys = true; explicitNulls = false })
            }
            install(ContentEncoding) {
                gzip(0.9F)
                deflate(0.8F)
            }
            install(HttpTimeout) {
                requestTimeoutMillis = 30_000
                connectTimeoutMillis = 15_000
                socketTimeoutMillis = 30_000
            }
            expectSuccess = false
        }
    }

    private val tokenProvider: WebTokenProvider? by lazy { appContext?.let { WebTokenProvider(it) } }

    private val innerTubeLazy = lazy { InnerTube(httpClient).also(::applyAccount) }
    private val innerTube: InnerTube by innerTubeLazy

    /** The signed-in YouTube account, if any (see YouTubeAccount.playbackAccount). */
    private class Account(val cookie: String, val authUser: String, val sessionId: String)

    @Volatile private var account: Account? = null

    /** Look songs up as this account from now on; null to go back to anonymous. */
    fun setAccount(session: Triple<String, String, String>?) {
        account = session?.let { (cookie, authUser, sessionId) -> Account(cookie, authUser, sessionId) }
        if (innerTubeLazy.isInitialized()) applyAccount(innerTubeLazy.value)
        publishPremium()
    }

    private fun applyAccount(target: InnerTube) {
        val current = account
        target.cookie = current?.cookie
        target.authUser = current?.authUser ?: "0"
    }

    private val premiumPrefs by lazy { appContext!!.getSharedPreferences("youtube_premium", Context.MODE_PRIVATE) }
    @Volatile private var premiumProbe: kotlinx.coroutines.Job? = null

    /**
     * Whether this account gets Premium's audio, learned from YouTube itself: once per sign-in, a
     * signed-in player response is checked for the Premium-only format ([PREMIUM_ITAG]).
     */
    private fun isPremium(): Boolean {
        val current = account ?: return false
        return premiumPrefs.getString(current.sessionId, null) == PREMIUM_YES
    }

    private val premiumState = MutableStateFlow(false)

    /** True once the signed-in account is known to get Premium's audio; the quality setting shows it. */
    val premium: StateFlow<Boolean> = premiumState.asStateFlow()

    private fun publishPremium() {
        if (appContext != null) premiumState.value = isPremium()
    }

    private val qualityPrefs by lazy { appContext!!.getSharedPreferences("youtube_quality", Context.MODE_PRIVATE) }
    private val qualityState = MutableStateFlow(YouTubeQuality.HIGH)

    /** The chosen YouTube quality; it only applies with Premium, free accounts always get their best. */
    val quality: StateFlow<YouTubeQuality> = qualityState.asStateFlow()

    fun setQuality(value: YouTubeQuality) {
        qualityState.value = value
        qualityPrefs.edit().putString(QUALITY_KEY, value.name).apply()
    }

    private fun premiumUnknown(current: Account): Boolean =
        premiumPrefs.getString(current.sessionId, null).let { it != PREMIUM_YES && it != PREMIUM_NO }

    private fun markPremium(current: Account, premium: Boolean) {
        premiumPrefs.edit().clear().putString(current.sessionId, if (premium) PREMIUM_YES else PREMIUM_NO).apply()
        publishPremium()
        Log.d(TAG, "YouTube Premium audio: $premium")
    }

    private fun probePremium(videoId: String) {
        val current = account ?: return
        if (!premiumUnknown(current) || premiumProbe?.isActive == true) return
        premiumProbe = scope.launch {
            try {
                val text = innerTube.player(YouTubeClient.WEB_REMIX, videoId).bodyAsText()
                if (account !== current) return@launch
                val compact = text.replace(" ", "")
                when {
                    "\"itag\":$PREMIUM_ITAG," in compact -> markPremium(current, true)
                    // Formats were listed and none is Premium's: count it; a few songs in a row decide.
                    "\"adaptiveFormats\"" in compact -> {
                        val misses = premiumPrefs.getInt("${current.sessionId}.misses", 0) + 1
                        if (misses >= PREMIUM_PROBES) markPremium(current, false)
                        else premiumPrefs.edit().putInt("${current.sessionId}.misses", misses).apply()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.d(TAG, "premium check failed type=${e::class.simpleName}")
            }
        }
    }

    /** What every lookup asks for: Premium's path (no token, its higher quality) when the account has it. */
    private fun lookupHints(low: Boolean): ContentHints =
        if (!low && isPremium() && quality.value == YouTubeQuality.HIGH) audioHints.withPremium() else audioHints

    /** Low asks for the smallest format; Medium and High the best the (free or Premium) path gives. */
    private fun lookupQuality(low: Boolean): AudioQuality =
        if (low || isPremium() && quality.value == YouTubeQuality.LOW) AudioQuality.LOW else AudioQuality.HIGH

    private val health: ClientHealthTracker by lazy { ClientHealthTracker(appContext!!) }

    private val configStore: RemotePlayerConfigStore by lazy {
        RemotePlayerConfigStore(httpClient, RegistryPlayerConfigRepository(appContext!!))
    }

    private val cipher: YouTubeCipherService by lazy { YouTubeCipherService(httpClient, configStore) }

    private val extractor: InnerTubeExtractor by lazy {
        InnerTubeExtractor(
            configParser = YtConfigParserImpl(httpClient, innerTube, configStore, cipherService = cipher),
            cipherService = cipher,
            innerTube = innerTube,
            fallbackStrategy = ContentAwareFallbackStrategy(health),
            tokenProvider = tokenProvider,
            clientHealthMonitor = health,
        )
    }

    // Plain links (read through the audio cache in ranges) or SABR (see SabrSessions); HLS only as
    // the last resort below.
    private val audioHints = ContentHints(wantVideo = false)
        .withStreamCapabilities(allowHls = false, allowSabr = true, allowBoundedRange = true)

    private val stateMutex = Mutex()

    private data class FailureKey(val videoId: String, val network: String)

    // Clients whose link for a song was refused, skipped for that song until the time given.
    private val failedProfiles = mutableMapOf<FailureKey, MutableMap<String, Long>>()

    private var extractionCooldown = ExtractionCooldown()
    private var cooldownNetwork: String? = null

    /** Which client gave a link, so a failure or success while it plays is put down to that client. */
    private class Played(val videoId: String, val clientName: String, val profileId: String, var succeeded: Boolean = false)

    private val playedLinks = object : LinkedHashMap<String, Played>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Played>?): Boolean = size > MAX_PLAYED_LINKS
    }

    private enum class FailureCategory { TOKEN, CDN_FORBIDDEN, URL_EXPIRED, TIMEOUT, NETWORK, RATE_LIMIT, SABR_ATTESTATION, UNKNOWN }

    private fun categoryOf(status: Int?): FailureCategory = when (status) {
        null -> FailureCategory.UNKNOWN
        401, 407 -> FailureCategory.TOKEN
        403 -> FailureCategory.CDN_FORBIDDEN
        404, 410 -> FailureCategory.URL_EXPIRED
        408 -> FailureCategory.TIMEOUT
        425 -> FailureCategory.NETWORK
        429 -> FailureCategory.RATE_LIMIT
        else -> if (status in 500..599) FailureCategory.NETWORK else FailureCategory.UNKNOWN
    }

    private suspend fun currentExtractionCooldown(network: PlaybackNetworkState): ExtractionCooldown =
        stateMutex.withLock {
            val scope = network.cacheScope()
            if (cooldownNetwork != scope) {
                cooldownNetwork = scope
                extractionCooldown = ExtractionCooldown()
            }
            extractionCooldown
        }

    /**
     * Fetches what every lookup needs first (visitor id, YouTube's player script), once, so the
     * first song played doesn't wait for it. A few network requests; no WebView, no Python.
     */
    suspend fun prewarm() {
        if (appContext == null || com.abn3li.telemusic.data.settings.OfflineMode.on) return
        val startedAt = SystemClock.elapsedRealtime()
        try {
            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                currentExtractionCooldown(PlaybackNetwork.current()).run(resetOnSuccess = false) { extractor.prewarm() }
            }
            Log.d(TAG, "prewarmed in ${SystemClock.elapsedRealtime() - startedAt}ms")
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "prewarm failed type=${e::class.simpleName}")
        }
    }

    /** [low]: the smallest format, whatever quality is chosen (Data Saver). */
    suspend fun resolve(videoId: String, low: Boolean = false): YtDlpStreamResult? {
        if (appContext == null || com.abn3li.telemusic.data.settings.OfflineMode.on) return null
        val startedAt = SystemClock.elapsedRealtime()
        val network = PlaybackNetwork.current()
        val found = try {
            withTimeoutOrNull(RESOLVE_TIMEOUT_MS) {
                currentExtractionCooldown(network).run { resolveUncached(videoId, network, low) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "lookup failed type=${e::class.simpleName} ${(e as? StreamResolveException)?.reason ?: ""}")
            null
        }
        val elapsed = SystemClock.elapsedRealtime() - startedAt
        return when (found) {
            null -> {
                Log.d(TAG, "[timing] no link ($videoId): ${elapsed}ms")
                null
            }
            is Found.Hls -> {
                Log.d(TAG, "[timing] resolve($videoId) HLS: ${elapsed}ms")
                found.result
            }
            is Found.Stream -> {
                val stream = found.stream
                val bootstrap = stream.sabrBootstrap
                val link = if (bootstrap != null) {
                    Log.d(TAG, "[timing] resolve($videoId) client=${stream.clientName} SABR: ${elapsed}ms")
                    SabrSessions.register(
                        SabrSessions.Resource(
                            videoId = videoId,
                            bootstrap = bootstrap,
                            tokenSupplier = sabrStreamingTokenSupplier(bootstrap, stream.profileId, innerTube, tokenProvider),
                            httpClient = httpClient,
                        )
                    )
                } else {
                    Log.d(TAG, "[timing] resolve($videoId) client=${stream.clientName} itag=${stream.itag}: ${elapsed}ms")
                    StreamRequests.remember(
                        stream.audioUrl,
                        headers = stream.headers,
                        chunkBytes = if (stream.requireBoundedRange || stream.useRangeChunks) stream.rangeChunkSizeBytes else null,
                    )
                    stream.audioUrl
                }
                synchronized(playedLinks) { playedLinks[link] = Played(videoId, stream.clientName, stream.profileId) }
                account?.let { current ->
                    if (stream.itag == PREMIUM_ITAG) {
                        if (premiumUnknown(current)) markPremium(current, true)
                    } else if (!low) {
                        // Data Saver's answers leave Premium's format out.
                        probePremium(videoId)
                    }
                }
                stream.toResult(link)
            }
        }
    }

    private sealed interface Found {
        class Stream(val stream: ExtractedStream) : Found
        class Hls(val result: YtDlpStreamResult) : Found
    }

    private suspend fun resolveUncached(videoId: String, network: PlaybackNetworkState, low: Boolean): Found? {
        val startTime = System.currentTimeMillis()
        val failureKey = FailureKey(videoId, network.cacheScope())
        val excludedClients = stateMutex.withLock {
            val active = failedProfiles[failureKey].orEmpty().filterValues { it > startTime }
            if (active.isEmpty()) failedProfiles.remove(failureKey) else failedProfiles[failureKey] = active.toMutableMap()
            active.keys
        }
        val hints = lookupHints(low)
        val coolingClients = health.clientsInCooldown(ClientHealthScope.from(hints, innerTube.hasSapCookieAuth())) - excludedClients
        val deferredProfiles = CUTOFF_PROFILES
        var lastSelectionFailure: StreamResolveException? = null

        suspend fun extract(exclusions: Set<String>, retryHints: ContentHints = hints): ExtractedStream? =
            try {
                extractor.extract(videoId, retryHints, exclusions, lookupQuality(low))
            } catch (error: StreamResolveException) {
                if (error.reason == StreamResolveException.Reason.NETWORK) throw error
                lastSelectionFailure = error
                null
            }

        // Clients cooling down go last, not never: when everything else fails they still get a turn.
        suspend fun extractPreferred(retryHints: ContentHints = hints): ExtractedStream? =
            extract(excludedClients + coolingClients + deferredProfiles, retryHints)
                ?: if (coolingClients.isNotEmpty()) {
                    extract(
                        excludedClients + deferredProfiles +
                            PlaybackClientCatalog.manifests
                                .filterNot { it.id in coolingClients || it.client.clientName in coolingClients }
                                .flatMap { listOf("${it.id}__po", "${it.id}__nopo") },
                        retryHints,
                    )
                } else {
                    null
                }

        // Plain-link clients first; if they haven't answered in DIRECT_AUDIO_TIMEOUT_MS, SABR-first
        // clients start alongside and whichever gives a stream first wins.
        suspend fun extractAutomaticAudio(): ExtractedStream? = coroutineScope {
            suspend fun attempt(retryHints: ContentHints): Result<ExtractedStream?> =
                try {
                    Result.success(extractPreferred(retryHints))
                } catch (deferred: ExtractionDeferred) {
                    currentCoroutineContext().ensureActive()
                    Result.failure(deferred)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    Result.failure(error)
                }

            val direct = async { attempt(hints) }
            var sabr: Deferred<Result<ExtractedStream?>>? = null
            try {
                withTimeoutOrNull(DIRECT_AUDIO_TIMEOUT_MS) { direct.await() }?.let { return@coroutineScope it.getOrThrow() }
                Log.d(TAG, "plain-link clients still pending; trying SABR alongside")
                sabr = async { attempt(hints.copy(sabrFirst = true)) }
                val pending = mutableListOf(direct, sabr)
                var failure: Throwable? = null
                while (pending.isNotEmpty()) {
                    val (completed, result) = select {
                        pending.forEach { candidate -> candidate.onAwait { candidate to it } }
                    }
                    pending.remove(completed)
                    result.getOrNull()?.let { return@coroutineScope it }
                    result.exceptionOrNull()?.let { failure = it }
                }
                failure?.let { throw it }
                null
            } finally {
                direct.cancel()
                sabr?.cancel()
            }
        }

        var preferredTimedOut = true
        // After a refused token, the tokenless client goes first.
        val tokenlessStream =
            if (WebPoTokenHealth.tokensRejected() && WebPoTokenHealth.TOKENLESS_AUDIO_PROFILE !in excludedClients) {
                try {
                    withTimeoutOrNull(TOKENLESS_AUDIO_TIMEOUT_MS) {
                        extract(excludedClients, hints.copy(playbackClientOverrideId = WebPoTokenHealth.TOKENLESS_AUDIO_CLIENT))
                    }
                } catch (error: StreamResolveException) {
                    Log.w(TAG, "tokenless audio preference failed; trying the remaining clients")
                    null
                }.also { if (it == null) lastSelectionFailure = null }
            } else {
                null
            }
        if (tokenlessStream != null) preferredTimedOut = false
        val preferredStream = tokenlessStream
            ?: withTimeoutOrNull(PREFERRED_CLIENT_TIMEOUT_MS) {
                extractAutomaticAudio().also { preferredTimedOut = false }
            }
        val preferredFailure = lastSelectionFailure
        val stream = preferredStream
            ?: extract(
                excludedClients +
                    PlaybackClientCatalog.manifests
                        .flatMap { listOf("${it.id}__po", "${it.id}__nopo") }
                        .filterNot { it in deferredProfiles },
            )
            ?: run {
                resolveHlsStream(videoId)?.let { return Found.Hls(it) }
                val last = lastSelectionFailure ?: return null
                // Every client saying "unavailable" is about the song, not the clients.
                if (finalReason(last, preferredFailure, preferredTimedOut) == StreamResolveException.Reason.UNAVAILABLE) {
                    health.forgivePlayabilityFailuresSince(startTime)
                }
                throw last
            }
        if (isLiveStreamUrl(stream.audioUrl)) {
            resolveHlsStream(videoId)?.let { return Found.Hls(it) }
        }
        // A dubbed or AI-voiced track instead of the song's own audio: no.
        if (!usesOriginalAudioTrack(stream.audioUrl, stream.sabrBootstrap?.audioFormat?.xtags)) {
            Log.w(TAG, "only a non-original audio track for $videoId")
            return null
        }
        return Found.Stream(stream)
    }

    private fun finalReason(
        last: StreamResolveException,
        preferred: StreamResolveException?,
        preferredTimedOut: Boolean,
    ): StreamResolveException.Reason {
        if (preferred === last || (preferred == null && !preferredTimedOut)) return last.reason
        if (preferred == null && last.reason == StreamResolveException.Reason.UNAVAILABLE) {
            return StreamResolveException.Reason.NO_PLAYABLE_STREAM
        }
        return (preferred ?: last).reason
    }

    /** The song as an HLS playlist from the Android client: for songs with no file link at all. */
    private suspend fun resolveHlsStream(videoId: String): YtDlpStreamResult? =
        try {
            val text = innerTube.player(YouTubeClient.ANDROID, videoId).bodyAsText()
            val response = Json.parseToJsonElement(text).jsonObject
            val hlsUrl = (response["streamingData"] as? JsonObject)?.get("hlsManifestUrl")
                ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
            if (hlsUrl == null) {
                null
            } else {
                var resolvedAudioUrl = hlsUrl
                try {
                    val manifestText = withTimeoutOrNull(HLS_MANIFEST_TIMEOUT_MS) {
                        httpClient.get(hlsUrl) { header("User-Agent", YouTubeClient.ANDROID.userAgent) }.bodyAsText()
                    }
                    if (!manifestText.isNullOrBlank()) {
                        val variants = parseHlsMasterPlaylist(hlsUrl, manifestText)
                        if (variants.isNotEmpty()) {
                            val sorted = variants.sortedWith(
                                compareByDescending<HlsStreamVariant> { it.height }.thenByDescending { it.bandwidth }
                            )
                            val chosenVideo = sorted.firstOrNull { it.height <= 1080 } ?: sorted.first()
                            resolvedAudioUrl = (sorted.firstOrNull { it.height in 360..720 } ?: chosenVideo).url
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Failed to resolve HLS variant: ${e::class.simpleName}")
                }
                val details = response["videoDetails"] as? JsonObject
                StreamRequests.remember(resolvedAudioUrl, headers = mapOf("User-Agent" to YouTubeClient.ANDROID.userAgent), chunkBytes = null)
                YtDlpStreamResult(
                    title = details?.get("title")?.jsonPrimitive?.contentOrNull.orEmpty(),
                    artist = details?.get("author")?.jsonPrimitive?.contentOrNull.orEmpty(),
                    durationSeconds = details?.get("lengthSeconds")?.jsonPrimitive?.contentOrNull?.toIntOrNull() ?: 0,
                    thumbnailUrl = null,
                    streamUrl = resolvedAudioUrl,
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "HLS lookup failed type=${e::class.simpleName}")
            null
        }

    /**
     * The player refused [link] with HTTP [responseCode] (or a SABR stream needed a fresh token):
     * remember the client that gave it so the next lookup skips it, and refresh what may have
     * caused it - the token, or YouTube's player script when a signed link was refused.
     */
    suspend fun reportPlaybackFailure(link: String, responseCode: Int?) {
        reportFailure(link, responseCode, categoryOf(responseCode))
    }

    internal suspend fun reportSabrAttestationPending(link: String) {
        reportFailure(link, null, FailureCategory.SABR_ATTESTATION)
    }

    private suspend fun reportFailure(link: String, responseCode: Int?, category: FailureCategory) {
        val played = synchronized(playedLinks) { playedLinks[link] } ?: return
        val profileId = played.profileId
        val untokenizedProfile403 = responseCode == 403 && profileId.endsWith("_nopo")
        if (category == FailureCategory.SABR_ATTESTATION || (responseCode == 403 && profileId.endsWith("__po"))) {
            WebPoTokenHealth.recordRejection()
        }
        val manifestId = PlaybackClientCatalog.manifestIdFromProfileId(profileId)
        val directProfile = PlaybackClientCatalog.manifests
            .firstOrNull { it.id == manifestId }?.transports?.contains(PlaybackTransport.DIRECT) == true
        val failureKeys = buildSet {
            if (category == FailureCategory.URL_EXPIRED) return@buildSet
            profileId.takeIf { it.isNotBlank() }?.let(::add)
            if ((!untokenizedProfile403 && responseCode == 403 && !directProfile) || isEmpty()) {
                played.clientName.takeIf { it.isNotBlank() }?.let(::add)
            }
        }
        if (failureKeys.isNotEmpty()) {
            stateMutex.withLock {
                val expiresAt = System.currentTimeMillis() + FAILED_PROFILE_TTL_MS
                val failures = failedProfiles.getOrPut(FailureKey(played.videoId, PlaybackNetwork.current().cacheScope())) { mutableMapOf() }
                failureKeys.forEach { failures[it] = expiresAt }
            }
            Log.w(TAG, "playback failure recorded client=${played.clientName} excluded=${failureKeys.joinToString()} http=$responseCode")
        }
        when {
            category == FailureCategory.CDN_FORBIDDEN && !untokenizedProfile403 -> refreshPlayerConfigAfterStreamRejection()
            category == FailureCategory.TOKEN || category == FailureCategory.SABR_ATTESTATION -> invalidateAttestation()
        }
        if (category == FailureCategory.URL_EXPIRED) return
        manifestId?.let {
            health.recordFailure(
                it,
                when (category) {
                    FailureCategory.CDN_FORBIDDEN -> ClientFailureKind.MEDIA_FORBIDDEN
                    FailureCategory.TOKEN -> ClientFailureKind.TOKEN
                    else -> ClientFailureKind.MEDIA_FAILURE
                },
                ClientHealthScope.from(audioHints, innerTube.hasSapCookieAuth()),
            )
        }
    }

    /** [link] started playing: the client that gave it works on this network. Once per link. */
    fun reportPlaybackSuccess(link: String) {
        val played = synchronized(playedLinks) {
            playedLinks[link]?.takeUnless { it.succeeded }?.also { it.succeeded = true }
        } ?: return
        PlaybackClientCatalog.manifestIdFromProfileId(played.profileId)?.let {
            health.recordSuccess(it, ClientHealthScope.from(audioHints, innerTube.hasSapCookieAuth()))
        }
    }

    private suspend fun invalidateAttestation() {
        tokenProvider?.invalidateAttestation()
    }

    /** A signed link was refused: a new token, and the player script fetched again if it changed. */
    private suspend fun refreshPlayerConfigAfterStreamRejection() {
        try {
            invalidateAttestation()
            cipher.refreshAfterStreamRejection()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.d(TAG, "player config rejection refresh failed type=${e::class.simpleName}")
        }
    }

    private fun ExtractedStream.toResult(link: String): YtDlpStreamResult {
        val meta = mediaMetadata
        val seconds = meta?.durationSeconds?.takeIf { it > 0 } ?: sabrBootstrap?.durationMs?.div(1000L)
        return YtDlpStreamResult(
            title = meta?.title.orEmpty(),
            artist = meta?.author.orEmpty(),
            durationSeconds = seconds?.toInt() ?: 0,
            thumbnailUrl = null,
            streamUrl = link,
        )
    }
}
