@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.app.ActivityManager
import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.Log
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.exoplayer.source.MediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES
import app.suprnova.core.common.Tunables
import app.suprnova.core.connections.Permit
import app.suprnova.core.xc.StreamAddress
import java.io.EOFException
import kotlin.time.TimeSource
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory
import androidx.media3.common.Tracks as PlayerTracks

private const val MB = 1024 * 1024
private val log = LoggerFactory.getLogger("playback")

/**
 * The one player of the app, with one stream at a time. Only on main. It puts the player into [holder] when the first
 * stream needs it.
 */
internal class StreamPlayer(
    private val context: Context,
    private val holder: PlayerHolder,
    // The second decoder of the device gets a try if the first one fails to start.
    private val renderers: RenderersFactory = DefaultRenderersFactory(context).setEnableDecoderFallback(true),
) {
    private val exo: ExoPlayer by lazy { create().also { holder.player = it } }
    private var running: OpenStream? = null

    /** Writes what the player does with the picture, for every stream of the player. */
    private val videoLog = VideoLog()

    /** The player, which is created now if there is none. */
    val player: Player get() = exo

    /**
     * Ends the running stream and opens the next one. Every request goes through a new sender of [permit].
     *
     * @param startAtMs the place where a movie starts. null: a channel
     * @param number names the stream in the log
     */
    fun open(address: StreamAddress, client: OkHttpClient, permit: Permit, startAtMs: Long? = null, number: Long = 0): OpenStream {
        stop()
        holder.stream = number
        videoLog.opens(number, context.resources.configuration.orientation)
        val stream = OpenStream(exo, isMovie = startAtMs != null)
        val observed = client.newBuilder().addNetworkInterceptor { chain ->
            stream.connected = true
            chain.proceed(chain.request())
        }.build()
        running = stream
        exo.addAnalyticsListener(stream)
        val source = source(address, OkHttpDataSource.Factory(permit.requests(observed)).setTransferListener(stream))
        // The place comes with the stream, so that nothing from the beginning is loaded first.
        exo.setMediaSource(source, startAtMs ?: C.TIME_UNSET)
        exo.prepare()
        exo.play()
        return stream
    }

    /** Ends the running stream, if there is one. The player stays for the next one. */
    fun stop() {
        val stream = running ?: return
        videoLog.stops()
        // Before the player forgets its counters.
        stream.smoothness.end()
        exo.removeAnalyticsListener(stream)
        exo.stop()
        running = null
    }

    private fun source(address: StreamAddress, data: DataSource.Factory): MediaSource {
        val factory = if (address.isHls) {
            HlsMediaSource.Factory(data)
        } else {
            // Many live channels have key frames that H.264 does not mark as such. Without the flag they stay black.
            ProgressiveMediaSource.Factory(data, DefaultExtractorsFactory().setTsExtractorFlags(FLAG_ALLOW_NON_IDR_KEYFRAMES))
        }
        return factory.setLoadErrorHandlingPolicy(ChannelRetryPolicy()).createMediaSource(MediaItem.fromUri(address.url.toString()))
    }

    private fun create(): ExoPlayer {
        // Its messages can hold the address of a stream, and with it the login.
        Log.setLogLevel(Log.LOG_LEVEL_OFF)
        val memory = context.getSystemService(ActivityManager::class.java).memoryClass
        val buffer = bufferBytes(memory)
        log.info("Player created with a buffer of {} MB, Android gives the app {} MB", buffer / MB, memory)
        val sound = AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build()
        return ExoPlayer.Builder(context, renderers)
            .setLoadControl(DefaultLoadControl.Builder().setTargetBufferBytes(buffer).build())
            .setUsePlatformDiagnostics(false)
            .setHandleAudioBecomingNoisy(true)
            .setAudioAttributes(sound, /* handleAudioFocus = */ true)
            .build()
            .apply { addAnalyticsListener(videoLog) }
    }
}

/**
 * The share of the player's buffer in the memory that Android gives the app (DEC-19).
 *
 * @param memoryClass in MB. If it leaves nothing, the player still gets the smallest buffer that Media3 uses itself
 */
internal fun bufferBytes(memoryClass: Int): Int =
    (memoryClass.toLong() * MB - Tunables.OTHER_MEMORY)
        .coerceIn(DefaultLoadControl.DEFAULT_MIN_BUFFER_SIZE.toLong(), Tunables.BUFFER_MAX).toInt()

/**
 * One try to play one address. It hears the player until the next stream opens.
 *
 * @param isMovie a movie has an end and can be paused. For a channel both are failures
 */
internal class OpenStream(private val player: ExoPlayer, private val isMovie: Boolean = false) : AnalyticsListener, TransferListener {
    /** How smoothly the stream plays, for the log. */
    val smoothness = Smoothness({ player.videoDecoderCounters }, { player.videoSize })

    /** Whether any server was reached for this stream. Written by the network thread. */
    @Volatile var connected = false

    /** Called on each change of the tracks. */
    var onTracks: () -> Unit = {}

    /** Called when a movie pauses, goes on, or waits for data. */
    var onPlaying: () -> Unit = {}

    /** Whether the stream has a picture that this device decodes. */
    val hasVideo: Boolean get() = player.currentTracks.isTypeSelected(C.TRACK_TYPE_VIDEO)

    /** Whether the stream has a picture, but only its sound can play. */
    val pictureNotSupported: Boolean get() = player.currentTracks.pictureNotSupported

    /** Called on each change of the tracks, also when none of them can play. */
    var onFormat: (PlayerTracks) -> Unit = {}

    /** null: no data before the stream failed. */
    private val firstData = CompletableDeferred<TimeSource.Monotonic.ValueTimeMark?>()
    private val started = CompletableDeferred<Failure?>()
    private val ended = CompletableDeferred<Failure>()
    private var tracksKnown = false

    /** Waits for the first picture, or for the first sound if there is no picture to wait for. null: it is there. */
    suspend fun start(): Failure? {
        val dataSince = firstData.await() ?: return started.await()
        withTimeoutOrNull(Tunables.START_LIMIT) { started.join() } ?: return Failure.SILENT
        return started.await().also { failure ->
            // START_LIMIT is not measured yet. Its final value comes from this line.
            if (failure == null) log.info("First picture or sound {} ms after the first data", dataSince.elapsedNow().inWholeMilliseconds)
        }
    }

    /** Waits until the stream ends or fails. */
    suspend fun end(): Failure = ended.await()

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: PlayerTracks) {
        if (tracks.isEmpty) return
        tracksKnown = true
        onFormat(tracks)
        if (tracks.isTypeSelected(C.TRACK_TYPE_VIDEO) || tracks.isTypeSelected(C.TRACK_TYPE_AUDIO)) onTracks() else fail(Failure.NOT_SUPPORTED)
    }

    // The first picture of the previous stream can still arrive after this one was opened. The tracks can't: the player
    // drops them. So a picture counts only after the tracks of this stream.
    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        if (tracksKnown) started.complete(null)
    }

    override fun onAudioPositionAdvancing(eventTime: AnalyticsListener.EventTime, playoutStartSystemTimeMs: Long) {
        if (tracksKnown && !hasVideo) started.complete(null)
    }

    /** A channel has no end, so a clean end is a failure too. */
    override fun onPlaybackStateChanged(eventTime: AnalyticsListener.EventTime, state: Int) {
        smoothness.buffering(state == Player.STATE_BUFFERING)
        if (state == Player.STATE_ENDED) fail(if (isMovie) Failure.ENDED else Failure.BROKEN_OFF)
    }

    /** A pause that ends by itself, such as a short message of another app, keeps playWhenReady. */
    override fun onPlayWhenReadyChanged(eventTime: AnalyticsListener.EventTime, playWhenReady: Boolean, reason: Int) {
        if (isMovie) onPlaying() else if (!playWhenReady) fail(Failure.PAUSED)
    }

    override fun onIsPlayingChanged(eventTime: AnalyticsListener.EventTime, isPlaying: Boolean) {
        smoothness.playing(isPlaying)
        onPlaying()
    }

    override fun onPositionDiscontinuity(
        eventTime: AnalyticsListener.EventTime, oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int,
    ) {
        if (reason == Player.DISCONTINUITY_REASON_SEEK) smoothness.jumped(player.playbackState == Player.STATE_BUFFERING)
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        val failure = failureOf(error, connected)
        // The data of a movie ended before the length that its index names, without a fault of the connection. A connection
        // that broke off has another cause.
        fail(if (isMovie && failure == Failure.BROKEN_OFF && error.cause is EOFException) Failure.ENDED else failure)
    }

    // These four come from the thread that loads.
    override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
    override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
        if (!firstData.isCompleted) firstData.complete(TimeSource.Monotonic.markNow())
    }

    private fun fail(failure: Failure) {
        smoothness.end()
        firstData.complete(null)
        started.complete(failure)
        ended.complete(failure)
    }
}
