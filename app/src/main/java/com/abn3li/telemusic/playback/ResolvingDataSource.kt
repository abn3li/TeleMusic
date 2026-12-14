package com.abn3li.telemusic.playback

import android.net.Uri
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import com.abn3li.telemusic.data.telegram.TdlibManager

/**
 * Routes each DataSpec to the right underlying DataSource by URI scheme: tdlib:// and local
 * file:// go to [TdlibDataSource] (this app's own Telegram-streaming source), and plain
 * http(s):// - a resolved YouTube stream URL (see
 * MusicRepository.resolveDirectPlaybackUri) - goes to a real [DefaultHttpDataSource].
 *
 * DefaultDataSource.Factory only ever takes ONE "base" factory for every scheme it doesn't
 * already special-case itself (file/asset/content/rawresource) - tdlib:// and http(s):// both
 * fell into that same "base" bucket, so setting TdlibDataSource as the base (needed for
 * tdlib://) silently broke http(s) streams too: TdlibDataSource.open() takes its "local file"
 * branch for any URI it can't parse an int fileId out of (a googlevideo.com URL never has one),
 * then tries to open a local file literally named after the URL's own path segment, which never
 * exists - so the stream failed on open() every time and the player just sat there retrying
 * (see PlaybackController's onPlayerError auto-retry) instead of ever actually playing.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class ResolvingDataSource(
    private val tdlibDataSource: TdlibDataSource,
    httpDataSourceFactory: DataSource.Factory,
    private val youtubeAudioCache: YouTubeAudioCache
) : DataSource {
    private val httpDataSource: DataSource by lazy { httpDataSourceFactory.createDataSource() }
    // YouTube streams go through the audio cache (see YouTubeAudioCache).
    private val youtubeDataSource: DataSource by lazy { youtubeAudioCache.dataSourceFactory.createDataSource() }
    // Songs YouTube serves only over SABR (see SabrSessions).
    private val sabrDataSource: DataSource by lazy { SabrDataSource() }
    // Addon links: a plain source of their own (see AddonStreams).
    private val addonDataSource: DataSource by lazy { ADDON_HTTP.createDataSource() }
    private var active: DataSource = tdlibDataSource

    override fun open(dataSpec: DataSpec): Long {
        val scheme = dataSpec.uri.scheme
        active = when {
            AddonStreams.handles(dataSpec.uri) -> addonDataSource
            SabrSessions.handles(dataSpec.uri) -> sabrDataSource
            youtubeAudioCache.handles(dataSpec.uri) -> youtubeDataSource
            scheme == "http" || scheme == "https" -> httpDataSource
            else -> tdlibDataSource
        }
        return active.open(if (active === httpDataSource) StreamRequests.apply(dataSpec) else dataSpec)
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int = active.read(buffer, offset, length)
    override fun getUri(): Uri? = active.uri
    override fun getResponseHeaders(): Map<String, List<String>> = active.responseHeaders

    override fun addTransferListener(transferListener: TransferListener) {
        // Registered on BOTH, not just whichever is active right now - a MediaSource can call
        // addTransferListener() before the first open() ever picks which one becomes active.
        tdlibDataSource.addTransferListener(transferListener)
        httpDataSource.addTransferListener(transferListener)
        youtubeDataSource.addTransferListener(transferListener)
        sabrDataSource.addTransferListener(transferListener)
        addonDataSource.addTransferListener(transferListener)
    }

    override fun close() = active.close()

    private companion object {
        // The app's own name, nothing borrowed from YouTube's requests. An http link may move on to
        // https (a home server that forwards to its secure address), but https never drops to http.
        val ADDON_HTTP: DataSource.Factory = androidx.media3.datasource.okhttp.OkHttpDataSource.Factory(
            com.abn3li.telemusic.data.network.AppHttp.client.newBuilder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(20, java.util.concurrent.TimeUnit.SECONDS)
                .followRedirects(true).followSslRedirects(true)
                .addNetworkInterceptor(com.abn3li.telemusic.data.addons.NoHttpsDowngrade)
                .build()
        ).setUserAgent("TeleMusic")
    }

    class Factory(private val tdlibManager: TdlibManager, private val youtubeAudioCache: YouTubeAudioCache) : DataSource.Factory {
        // A real browser User-Agent, not ExoPlayer's own default identifier - a resolved
        // googlevideo.com URL is signed for the client that generated it (yt-dlp, impersonating
        // a browser), and YouTube's CDN can reject or throttle requests from an unrecognized
        // player User-Agent even though the URL's signature itself is still valid.
        private val httpDataSourceFactory = YouTubeAudioCache.streamDataSourceFactory()

        override fun createDataSource(): DataSource =
            ResolvingDataSource(TdlibDataSource(tdlibManager), httpDataSourceFactory, youtubeAudioCache)
    }
}
