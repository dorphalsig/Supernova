@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.content.res.Configuration
import android.os.Handler
import android.os.Looper
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.View
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks as PlayerTracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderReuseEvaluation
import androidx.media3.exoplayer.analytics.AnalyticsListener
import app.suprnova.core.common.Tunables
import app.suprnova.core.log.DecoderName
import java.util.WeakHashMap
import org.slf4j.LoggerFactory

/*
 * The lines about the picture of a stream, for finding out why one stays black. Every line has the number of the stream,
 * and none has a name or an address. Only on the main thread.
 */

private val log = LoggerFactory.getLogger("video")

// An enum, because the logger removes every text.
private enum class Turned { UPRIGHT, SIDEWAYS }

private fun turnedOf(orientation: Int) =
    if (orientation == Configuration.ORIENTATION_LANDSCAPE) Turned.SIDEWAYS else Turned.UPRIGHT

/** Writes only the last of the lines of one kind that follow each other within [Tunables.LOG_SETTLE], such as sizes. */
private class Settled {
    private val handler = Handler(Looper.getMainLooper())
    private val waiting = LinkedHashMap<Any, Runnable>()

    fun later(kind: Any, line: () -> Unit) {
        waiting.remove(kind)?.let(handler::removeCallbacks)
        val write = Runnable {
            waiting.remove(kind)
            line()
        }
        waiting[kind] = write
        handler.postDelayed(write, Tunables.LOG_SETTLE.inWholeMilliseconds)
    }

    /** Writes what still waits, so that it stands before the line that follows. */
    fun now() {
        waiting.values.toList().forEach {
            handler.removeCallbacks(it)
            it.run()
        }
    }
}

/** Says what the player does with the picture: the track, the decoder, the size, the first picture and each error. */
internal class VideoLog : AnalyticsListener {
    private val settled = Settled()
    private var stream = 0L

    /** The stream that started the decoder. It can be released when the next one is already open. */
    private var decoderStream = 0L

    fun opens(number: Long, orientation: Int) {
        settled.now()
        stream = number
        log.info("Stream {} opens, the device is {}", number, turnedOf(orientation))
    }

    fun stops() {
        settled.now()
        log.info("Stream {}: the player stops", stream)
    }

    override fun onTracksChanged(eventTime: AnalyticsListener.EventTime, tracks: PlayerTracks) {
        // Empty while the stream is not read yet.
        if (tracks.isEmpty) return
        val video = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }
        val chosen = video.firstNotNullOfOrNull { group ->
            (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
        }
        log.info(
            "Stream {}: {} video tracks, one chosen {}, of {}x{}",
            stream, video.sumOf { it.length }, chosen != null, chosen?.width ?: 0, chosen?.height ?: 0,
        )
    }

    override fun onVideoDecoderInitialized(
        eventTime: AnalyticsListener.EventTime, decoderName: String, initializedTimestampMs: Long, initializationDurationMs: Long,
    ) {
        decoderStream = stream
        log.info("Stream {}: video decoder {} started", stream, DecoderName(decoderName))
    }

    override fun onVideoInputFormatChanged(
        eventTime: AnalyticsListener.EventTime, format: Format, decoderReuseEvaluation: DecoderReuseEvaluation?,
    ) {
        log.info("Stream {}: the decoder gets {}x{}, turned by {}", stream, format.width, format.height, format.rotationDegrees)
    }

    override fun onVideoDecoderReleased(eventTime: AnalyticsListener.EventTime, decoderName: String) {
        log.info("Stream {}: video decoder {} released", decoderStream, DecoderName(decoderName))
    }

    override fun onVideoSizeChanged(eventTime: AnalyticsListener.EventTime, videoSize: VideoSize) {
        log.info("Stream {}: the video is {}x{}", stream, videoSize.width, videoSize.height)
    }

    override fun onSurfaceSizeChanged(eventTime: AnalyticsListener.EventTime, width: Int, height: Int) {
        val number = stream
        settled.later("player") { log.info("Stream {}: the player's surface is {}x{}", number, width, height) }
    }

    override fun onRenderedFirstFrame(eventTime: AnalyticsListener.EventTime, output: Any, renderTimeMs: Long) {
        settled.now()
        log.info("Stream {}: first picture reported", stream)
    }

    override fun onPlayerError(eventTime: AnalyticsListener.EventTime, error: PlaybackException) {
        log.info("Stream {}: player error with the code {}", stream, error.errorCode)
    }

    override fun onVideoCodecError(eventTime: AnalyticsListener.EventTime, videoCodecError: Exception) {
        log.warn("Stream {}: the video decoder failed", stream, videoCodecError)
    }
}

/**
 * Says what happens to the surfaces of the picture area. Each view gets a number, so that two can be told apart.
 *
 * @param holder has the number of the stream
 */
internal class SurfaceLog(private val holder: PlayerHolder) {
    private val settled = Settled()

    /** Weak, because a view that is gone must not be kept. */
    private val views = WeakHashMap<SurfaceView, Int>()
    private var count = 0

    /** The player as the surface gets it, so that each attaching and detaching is seen. */
    fun watch(player: Player): Player = object : ForwardingPlayer(player) {
        override fun setVideoSurfaceView(surfaceView: SurfaceView?) {
            surfaceView?.let(::attached)
            super.setVideoSurfaceView(surfaceView)
        }

        override fun clearVideoSurfaceView(surfaceView: SurfaceView?) {
            surfaceView?.let { detached(it) }
            super.clearVideoSurfaceView(surfaceView)
        }
    }

    fun turned(orientation: Int) = log.info("Stream {}: the device is {}", holder.stream, turnedOf(orientation))

    fun covered(covered: Boolean) =
        if (covered) log.info("Stream {}: a black cover lies over the picture", holder.stream)
        else log.info("Stream {}: the black cover is taken away", holder.stream)

    private fun attached(view: SurfaceView) {
        val number = views[view] ?: follow(view)
        log.info("Stream {} view {}: attached to the player", holder.stream, number)
        if (view.holder.surface?.isValid == true) {
            val frame = view.holder.surfaceFrame
            log.info("Stream {} view {}: its surface is already created, {}x{}", holder.stream, number, frame.width(), frame.height())
        } else {
            log.info("Stream {} view {}: its surface is not created yet", holder.stream, number)
        }
        placed(view, number)
    }

    private fun detached(view: SurfaceView) {
        settled.now()
        log.info("Stream {} view {}: detached from the player", holder.stream, views[view] ?: 0)
    }

    private fun follow(view: SurfaceView): Int {
        val number = ++count
        views[view] = number
        view.holder.addCallback(object : SurfaceHolder.Callback {
            override fun surfaceCreated(surface: SurfaceHolder) {
                log.info("Stream {} view {}: surface created", holder.stream, number)
            }

            override fun surfaceChanged(surface: SurfaceHolder, format: Int, width: Int, height: Int) {
                val stream = holder.stream
                settled.later("surface $number") { log.info("Stream {} view {}: surface is {}x{}", stream, number, width, height) }
            }

            override fun surfaceDestroyed(surface: SurfaceHolder) {
                settled.now()
                log.info("Stream {} view {}: surface destroyed", holder.stream, number)
            }
        })
        view.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> placed(view, number) }
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(shown: View) = Unit
            override fun onViewDetachedFromWindow(shown: View) {
                settled.now()
                log.info("Stream {} view {}: the view is removed", holder.stream, number)
            }
        })
        return number
    }

    /** Where the view lies on the window, once it has stopped moving. */
    private fun placed(view: SurfaceView, number: Int) {
        settled.later("place $number") {
            val place = IntArray(2)
            view.getLocationInWindow(place)
            log.info(
                "Stream {} view {}: the view is {}x{} at {},{}, shown {}",
                holder.stream, number, view.width, view.height, place[0], place[1], view.isShown,
            )
        }
    }
}
