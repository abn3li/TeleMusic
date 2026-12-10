package com.abn3li.telemusic.playback

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.metrolist.innertubex.sabr.ExperimentalSabrApi
import com.metrolist.innertubex.sabr.SabrAudioStream
import com.metrolist.innertubex.sabr.SabrBootstrap
import com.metrolist.innertubex.sabr.SabrFailureKind
import com.metrolist.innertubex.sabr.SabrProtocolException
import io.ktor.client.HttpClient
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Songs YouTube only serves over SABR, its own streaming protocol, rather than as a plain file
 * link. The lookup registers each one here and hands the player a [SCHEME] link naming it; the
 * player reads it through [SabrDataSource], which fetches the audio as playback asks for it.
 *
 * At most [MAX_LIVE] streams are open at once (the song playing and the one before it); a paused
 * song's stream stops fetching until it plays again, so nothing runs while idle. A song fetched
 * whole goes into the audio cache when playback leaves it (see [release]), like a plain link's.
 */
object SabrSessions {
    const val SCHEME = "ytsabr"
    private const val MAX_LIVE = 2
    private const val MAX_RESOURCES = 32

    class Resource(
        val videoId: String,
        val bootstrap: SabrBootstrap,
        val tokenSupplier: (suspend () -> ByteArray?)?,
        val httpClient: HttpClient,
    )

    @Volatile var tempDirectory: File? = null

    /** A stream needed a fresh token (YouTube asked for attestation while one was in use). */
    @Volatile var onAttestationPending: ((link: String) -> Unit)? = null

    /** Keeps a song fetched whole: its video, format (itag) and the bytes. */
    @Volatile var store: (suspend (videoId: String, itag: Int, capture: SabrInputStream.CompleteCapture) -> Unit)? = null

    private val storeScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val attestationReported = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    /** Where playback was at the last player event, so the position can be worked out between events. */
    private class Clock(val key: String, val positionMs: Long, val atMs: Long, val playing: Boolean, val speed: Float)

    @Volatile private var clock: Clock? = null

    private fun livePosition(key: String): Long? {
        val last = clock?.takeIf { it.key == key } ?: return null
        if (!last.playing) return last.positionMs
        return last.positionMs + ((android.os.SystemClock.elapsedRealtime() - last.atMs) * last.speed).toLong()
    }

    private val sessionCounter = AtomicLong()
    private val resources = ConcurrentHashMap<String, Resource>()
    private val live = LinkedHashMap<String, SabrInputStream>()

    /** A link for [resource], new for every lookup: a fresh lookup never reuses an old stream. */
    fun register(resource: Resource): String {
        if (resources.size >= MAX_RESOURCES) {
            resources.clear()
            kept.clear()
            attestationReported.clear()
        }
        val key = "${resource.videoId}.${sessionCounter.incrementAndGet()}"
        resources[key] = resource
        return Uri.Builder().scheme(SCHEME).authority("audio")
            .appendQueryParameter("v", resource.videoId)
            .appendQueryParameter("k", key)
            .build().toString()
    }

    fun handles(uri: Uri?): Boolean = uri?.scheme == SCHEME

    private fun keyOf(uri: Uri?): String? = uri?.takeIf { handles(it) }?.getQueryParameter("k")

    /** The stream behind [uri], opened on first use; null when its lookup is gone (app restarted). */
    @OptIn(ExperimentalSabrApi::class)
    @Synchronized
    fun streamFor(uri: Uri): SabrInputStream? {
        val key = keyOf(uri) ?: return null
        live[key]?.let { stream ->
            // Most recently used last.
            live.remove(key)
            live[key] = stream
            // Played again after playback had left it: fetch again.
            if (left.remove(key)) stream.resumeProducer(livePosition(key) ?: 0L)
            return stream
        }
        val resource = resources[key] ?: return null
        val directory = tempDirectory ?: return null
        val bootstrap = resource.bootstrap
        val link = uri.toString()
        // Only a refusal while a token was in hand says the token is the problem.
        val tokenAvailable = java.util.concurrent.atomic.AtomicBoolean(bootstrap.poToken?.isNotEmpty() == true)
        val trackedSupplier = resource.tokenSupplier?.let { supplier ->
            suspend { supplier()?.also { if (it.isNotEmpty() && it.size <= 16 * 1024) tokenAvailable.set(true) } }
        }
        val stream = SabrInputStream(
            mediaSize = bootstrap.contentLengthBytes,
            expectedDurationMs = bootstrap.durationMs,
            streamFactory = { initial, position ->
                SabrAudioStream(
                    httpClient = resource.httpClient,
                    bootstrap = bootstrap,
                    // The first response can ask for a backoff before it sends audio.
                    maxRequestsWithoutProgress = 2,
                    // Live from the player's clock; the stream's own copy until the first event.
                    playbackPositionMs = { livePosition(key) ?: position() },
                    initialPlayerTimeMs = initial,
                    tokenSupplier = trackedSupplier,
                ).chunks().catch { error ->
                    if (tokenAvailable.get() && error is SabrProtocolException && error.kind == SabrFailureKind.ATTESTATION_REQUIRED &&
                        attestationReported.add(key)
                    ) {
                        onAttestationPending?.invoke(link)
                    }
                    throw error
                }
            },
            tempDirectory = directory,
        )
        live[key] = stream
        while (live.size > MAX_LIVE) {
            val oldest = live.keys.first()
            left.remove(oldest)
            live.remove(oldest)?.let { keep(oldest, it); it.closeAsync() }
        }
        return stream
    }

    // Streams playback moved away from: they fetch nothing until they're played again.
    private val left = HashSet<String>()

    /** Playback moved from [uri] to something else (another song, or this one's FLAC copy): keep
     * it if it was fetched whole, else stop fetching the rest. */
    @Synchronized
    fun leave(uri: Uri?) {
        val key = keyOf(uri) ?: return
        val stream = live[key] ?: return
        keep(key, stream)
        if (clock?.key == key) clock = null
        left.add(key)
        if (stream.isFetching) stream.suspendProducer()
    }

    /** Playback came to [uri], maybe again: a stream it had left fetches from [positionMs]. */
    @Synchronized
    fun enter(uri: Uri?, positionMs: Long) {
        val key = keyOf(uri) ?: return
        if (left.remove(key)) live[key]?.resumeProducer(positionMs.coerceAtLeast(0L))
    }

    /** [uri] played to its end: keep it if it was fetched whole. */
    @Synchronized
    fun release(uri: Uri?) {
        val key = keyOf(uri) ?: return
        live[key]?.let { keep(key, it) }
    }

    private val kept = java.util.Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    private fun keep(key: String, stream: SabrInputStream) {
        val store = store ?: return
        val resource = resources[key] ?: return
        if (key in kept) return
        val capture = stream.retainCompleteCapture() ?: return
        kept.add(key)
        storeScope.launch {
            try {
                store(resource.videoId, resource.bootstrap.audioFormat.itag, capture)
            } finally {
                capture.close()
            }
        }
    }

    @Synchronized
    private fun liveStream(uri: Uri?): SabrInputStream? = keyOf(uri)?.let { live[it] }

    /** Playback is at [positionMs] in [uri], [playing] at [speed] (a seek, a song change, play, pause, a stall). */
    fun onPosition(uri: Uri?, positionMs: Long, playing: Boolean, speed: Float) {
        val key = keyOf(uri) ?: return
        val position = positionMs.coerceAtLeast(0L)
        clock = Clock(key, position, android.os.SystemClock.elapsedRealtime(), playing, speed)
        liveStream(uri)?.updatePlaybackPosition(position)
    }

    /** Paused by the user: stop fetching until [onResume]. */
    fun onPause(uri: Uri?) {
        liveStream(uri)?.suspendProducer()
    }

    fun onResume(uri: Uri?, positionMs: Long) {
        enter(uri, positionMs)
        liveStream(uri)?.resumeProducer(positionMs.coerceAtLeast(0L))
    }
}

/**
 * Reads a [SabrSessions.SCHEME] link for the player. A link whose lookup is gone, or a stream that
 * failed, ends like an expired link (HTTP 410), so the player looks the song up again (see
 * MusicService.refreshExpiredStreamLink).
 */
@OptIn(UnstableApi::class)
internal class SabrDataSource : BaseDataSource(true) {
    private var source: SabrInputStream? = null
    private var spec: DataSpec? = null
    private var uri: Uri? = null
    private var readPosition = 0L
    private var bytesRemaining = C.LENGTH_UNSET.toLong()
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        uri = dataSpec.uri
        spec = dataSpec
        transferInitializing(dataSpec)
        val stream = SabrSessions.streamFor(dataSpec.uri) ?: throw gone(dataSpec, "No SABR session")
        source = stream
        try {
            stream.seekToMediaPosition(dataSpec.position)
        } catch (e: IllegalStateException) {
            throw gone(dataSpec, "SABR session closed")
        }
        readPosition = dataSpec.position
        val available = stream.mediaSize?.minus(dataSpec.position)?.coerceAtLeast(0L)
        bytesRemaining = when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> available?.let { minOf(it, dataSpec.length) } ?: dataSpec.length
            available != null -> available
            else -> C.LENGTH_UNSET.toLong()
        }
        opened = true
        transferStarted(dataSpec)
        return bytesRemaining
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT
        val stream = source ?: return C.RESULT_END_OF_INPUT
        val requested = if (bytesRemaining == C.LENGTH_UNSET.toLong()) length else minOf(length.toLong(), bytesRemaining).toInt()
        val count = try {
            stream.readAtMediaPosition(readPosition, buffer, offset, requested)
        } catch (e: java.io.InterruptedIOException) {
            throw e
        } catch (e: IOException) {
            // The stream broke (expired session, rejected token, network gone for too long).
            throw gone(spec ?: DataSpec(uri ?: Uri.EMPTY), e.message ?: "SABR stream failed")
        }
        if (count <= 0) return C.RESULT_END_OF_INPUT
        readPosition += count
        if (bytesRemaining != C.LENGTH_UNSET.toLong()) bytesRemaining -= count
        bytesTransferred(count)
        return count
    }

    override fun getUri(): Uri? = uri

    override fun close() {
        source = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun gone(dataSpec: DataSpec, message: String) =
        HttpDataSource.InvalidResponseCodeException(410, message, null, emptyMap(), dataSpec, ByteArray(0))
}
