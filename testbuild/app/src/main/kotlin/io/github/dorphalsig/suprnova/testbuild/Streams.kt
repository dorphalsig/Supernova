@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)

package io.github.dorphalsig.suprnova.testbuild

import android.content.Context
import android.os.SystemClock
import android.view.SurfaceView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.delay
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import probe.ServerLabels
import probe.errorCode
import timber.log.Timber

/** Everything that was measured while one stream played. */
class PlayResult {
    var error: String? = null
    var responseMs: Long? = null
    var redirects = 0
    var answeredBy: String? = null
    var firstFrameMs: Long? = null
    var soundMs: Long? = null
    var video = "no video track"
    val audio = LinkedHashSet<String>()
    var audioTracks = 0
    var decoder: String? = null
    var rebuffers = 0
    var stalledMs = 0L
    var dropped = 0
    var ended = false
    var bytes = 0L
    var playedMs = 0L

    val started get() = firstFrameMs != null || soundMs != null

    fun line(): String = buildString {
        append(if (started) "started" else "did not start")
        error?.let { append(", error $it") }
        responseMs?.let { append(", answer ${it}ms") }
        if (redirects > 0) append(", redirected $redirects times")
        answeredBy?.let { append(", answered by $it") }
        firstFrameMs?.let { append(", picture ${it}ms") }
        soundMs?.let { append(", sound ${it}ms") }
        append(", video $video, audio ${audio.ifEmpty { listOf("none") }.joinToString("+")} ($audioTracks tracks)")
        append(", audio decoder ${decoder ?: "none"}")
        append(", rebuffers $rebuffers (${stalledMs}ms), dropped frames $dropped")
        if (playedMs > 3000) append(", %.1f Mbit/s".format(java.util.Locale.ROOT, bytes * 8.0 / 1000 / playedMs))
        if (ended) append(", stream ended by itself")
    }
}

private fun describe(f: Format) =
    (f.sampleMimeType?.substringAfter('/') ?: "?") + (f.codecs?.let { "($it)" } ?: "")

private fun codeOf(e: PlaybackException): String {
    var cause: Throwable? = e.cause
    while (cause != null) {
        if (cause is HttpDataSource.InvalidResponseCodeException) return "HTTP ${cause.responseCode}"
        cause = cause.cause
    }
    return e.errorCodeName + (e.cause?.let { " " + errorCode(it) } ?: "")
}

private val log get() = Timber.tag("SuprnovaStream")

/** One player on one surface. All functions run on the main thread. One stream at a time. */
class Streams(
    private val context: Context, http: OkHttpClient, private val surface: SurfaceView, provider: HttpUrl,
) : AutoCloseable {
    private val providerUrl = provider
    private var servers = ServerLabels(provider)
    /** Counts the streams, so that log lines of one stream can be told apart. */
    private var number = 0
    private var player: ExoPlayer? = null
    private var result = PlayResult()
    private var startedAt = 0L
    private var bufferingSince = 0L

    private val client = http.newBuilder()
        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            val request = chain.request()
            val from = servers.label(request.url)
            log.d("stream %d: asking %s over %s", number, from, request.url.scheme)
            val response = chain.proceed(request)
            val to = response.header("Location")?.let { request.url.resolve(it) }
            log.d(
                "stream %d: %s sent headers %s", number, from,
                response.headers.filter { it.first.lowercase() != "location" && it.first.lowercase() != "set-cookie" }
                    .joinToString { "${it.first}=${servers.excerpt(it.second, request.url)}" },
            )
            if (!response.isSuccessful && !response.isRedirect) {
                log.d("stream %d: %s says: %s", number, from, servers.excerpt(response.peekBody(4096).string(), request.url))
            }
            when {
                response.isRedirect && to != null ->
                    log.i("stream %d: %s answered %d after %d ms and sends the player to %s", number, from, response.code, since(), servers.label(to))
                else -> log.i("stream %d: %s answered %d after %d ms", number, from, response.code, since())
            }
            if (!response.isSuccessful && !response.isRedirect) {
                log.i(
                    "stream %d: refused by %s; server software %s, proxy header %s, content type %s", number, from,
                    servers.software(response.header("Server")), servers.software(response.header("Via")),
                    response.header("Content-Type")?.substringBefore(';'),
                )
            }
            if (result.responseMs == null) {
                // Where the answer came from says whether the provider or its streaming server refused.
                if (response.isRedirect) {
                    result.redirects++
                } else {
                    result.responseMs = since()
                    result.answeredBy = from + (servers.software(response.header("Server"))?.let { " ($it)" } ?: "")
                }
            }
            response
        }
        .build()

    private fun since() = SystemClock.elapsedRealtime() - startedAt

    private val listener = object : AnalyticsListener {
        override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
            if (result.firstFrameMs == null) {
                result.firstFrameMs = since()
                log.i("stream %d: first picture after %d ms", number, result.firstFrameMs)
            }
        }

        override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
            if (result.soundMs == null) result.soundMs = since()
        }

        override fun onAudioDecoderInitialized(eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long) {
            result.decoder = decoderName
        }

        override fun onVideoInputFormatChanged(eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?) {
            result.video = "${describe(format)} ${format.width}x${format.height}"
        }

        override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: Tracks) {
            var count = 0
            for (group in tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }) {
                for (i in 0 until group.length) {
                    count++
                    result.audio.add(describe(group.getTrackFormat(i)) + if (group.isTrackSupported(i)) "" else "-UNSUPPORTED")
                }
            }
            result.audioTracks = maxOf(result.audioTracks, count)
            for (group in tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }) {
                for (i in 0 until group.length) if (!group.isTrackSupported(i)) result.video = describe(group.getTrackFormat(i)) + "-UNSUPPORTED"
            }
        }

        override fun onDroppedVideoFrames(eventTime: AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long) {
            result.dropped += droppedFrames
        }

        override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
            val now = SystemClock.elapsedRealtime()
            if (bufferingSince != 0L && state != Player.STATE_BUFFERING) {
                result.stalledMs += now - bufferingSince
                bufferingSince = 0
            }
            if (state == Player.STATE_BUFFERING && result.started) {
                result.rebuffers++
                bufferingSince = now
            }
            if (state == Player.STATE_ENDED) result.ended = true
        }

        override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
            result.error = codeOf(error)
            log.i("stream %d: player failed with %s", number, result.error)
        }
    }

    /** Counts the bytes as they arrive. A live stream never completes a load. */
    private val received = object : TransferListener {
        @Volatile var into = result

        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            into.bytes += bytesTransferred
        }
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    }

    private fun create(): ExoPlayer = ExoPlayer.Builder(context)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(OkHttpDataSource.Factory(client).setUserAgent(probe.AGENT).setTransferListener(received)))
        // release() waits this long for the connection to close. The default of 500 ms was too short on a slow
        // device, and the next stream must not open while this one is still connected.
        .setReleaseTimeoutMs(5_000)
        // The player's share of the memory budget (DEC-19).
        .setLoadControl(DefaultLoadControl.Builder().setTargetBufferBytes(100 * 1024 * 1024).build())
        .build()
        .also {
            it.setVideoSurfaceView(surface)
            it.addAnalyticsListener(listener)
            player = it
        }

    /** Starts a stream and returns at once. The player is kept, as when a viewer changes channel. */
    fun open(url: HttpUrl) {
        val p = player ?: create()
        if (number > 0) log.d("stream %d: stopping it before the next one", number)
        p.stop()
        number++
        servers = ServerLabels(providerUrl)
        log.i("stream %d: opening %s stream", number, url.pathSegments.firstOrNull())
        result = PlayResult()
        received.into = result
        bufferingSince = 0
        startedAt = SystemClock.elapsedRealtime()
        p.setMediaItem(MediaItem.fromUri(url.toString()))
        p.prepare()
        p.play()
    }

    val current get() = result

    val positionMs get() = player?.currentPosition ?: 0

    /** Waits for a picture or sound, then lets the stream run for [seconds]. */
    suspend fun watch(seconds: Int, startLimitSeconds: Int = 20): PlayResult {
        val r = result
        while (!r.started && r.error == null && since() < startLimitSeconds * 1000L) delay(100)
        if (r.started) {
            val from = SystemClock.elapsedRealtime()
            while (r.error == null && !r.ended && SystemClock.elapsedRealtime() - from < seconds * 1000L) delay(200)
            r.playedMs = since()
        }
        // Counts a pause that is still running, and only once if watch() is called again.
        if (bufferingSince != 0L) {
            val now = SystemClock.elapsedRealtime()
            r.stalledMs += now - bufferingSince
            bufferingSince = now
        }
        return r
    }

    /** Jumps to the middle of a movie and returns how long it took to play again, or null. */
    suspend fun seekToMiddle(): Long? {
        val p = player ?: return null
        val length = p.duration
        if (length == C.TIME_UNSET || !p.isCurrentMediaItemSeekable) return null
        val from = SystemClock.elapsedRealtime()
        p.seekTo(length / 2)
        delay(100)
        while (p.playbackState != Player.STATE_READY && result.error == null && SystemClock.elapsedRealtime() - from < 20_000) delay(50)
        return if (p.playbackState == Player.STATE_READY) SystemClock.elapsedRealtime() - from else null
    }

    /** Stops and releases, which closes the connection. */
    fun stop() {
        if (player != null) log.i("stream %d: closed after %d ms", number, since())
        player?.release()
        player = null
    }

    override fun close() = stop()
}
