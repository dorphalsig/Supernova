@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.os.SystemClock
import androidx.annotation.OptIn
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import app.suprnova.core.common.Tunables
import kotlin.time.Duration
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.delay
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/** Less playing than this at the end of a stream gets no line. */
private val SHORTEST_REST = 10.seconds
private val SHORTEST_SLEEP = 500.milliseconds

/** The totals of one stream at one moment. [dropped] and [rendered] are those of [counters]. null: no picture was decoded */
internal data class Reading(
    val counters: Any?, val dropped: Int, val rendered: Int, val playedMs: Long, val waits: Int, val waitedMs: Long,
)

/** What a line says about the time between two readings of the stream [number]. It holds no name and no address. */
internal data class Smooth(
    val number: Long, val dropped: Int, val pictures: Int, val seconds: Long, val width: Int, val height: Int,
    val waits: Int, val waitedMs: Long,
)

internal fun smoothBetween(number: Long, before: Reading, now: Reading, width: Int, height: Int): Smooth {
    // New counters start at zero, so nothing of the old ones is taken off them.
    val same = now.counters === before.counters
    val dropped = now.dropped - if (same) before.dropped else 0
    return Smooth(
        number, dropped,
        // droppedBufferCount already holds the dropped input buffers.
        pictures = dropped + now.rendered - if (same) before.rendered else 0,
        seconds = (now.playedMs - before.playedMs + 500) / 1000,
        width, height, now.waits - before.waits, now.waitedMs - before.waitedMs,
    )
}

/**
 * Says in the log how smoothly one stream plays: a line after each [Tunables.SMOOTHNESS_EVERY] of playing and one for
 * the rest. It hears from the first moment of the stream when it plays and waits, and writes from [follow] on. Only on
 * the thread of the player. Nothing that goes wrong here reaches the caller, so it never stops a stream.
 *
 * @param counters of the video decoder. null: there is none now
 * @param size of the picture
 */
internal class Smoothness(
    private val counters: () -> DecoderCounters?,
    private val size: () -> VideoSize,
    private val clock: () -> Long = SystemClock::elapsedRealtime,
) {
    private val played = Stopwatch()
    private val waited = Stopwatch()
    private var waits = 0

    /** The player waits because of a jump, which does not count. */
    private var jumping = false

    private var number = 0L

    /** The reading of the last line. null: nothing is to be written. */
    private var last: Reading? = null

    // The player forgets both before the last line is written.
    private var knownCounters: DecoderCounters? = null
    private var knownSize = VideoSize.UNKNOWN

    fun playing(isPlaying: Boolean) = played.run(isPlaying)

    fun buffering(isBuffering: Boolean) {
        if (!isBuffering) jumping = false
        val waiting = isBuffering && !jumping
        if (waiting && !waited.isRunning) waits++
        waited.run(waiting)
    }

    /** @param isBuffering the player waits for the picture at the new place */
    fun jumped(isBuffering: Boolean) {
        waited.run(false)
        jumping = isBuffering
    }

    /** The first picture of the stream [number] is there. Writes the lines until it is cancelled. */
    suspend fun follow(number: Long) {
        this.number = number
        // The player can still be buffering while it shows the first picture. That is no wait.
        waited.run(false)
        safely { last = read() }
        while (true) {
            // Not less, so that a paused stream does not keep waking the thread.
            delay((Tunables.SMOOTHNESS_EVERY - playedSinceLine()).coerceAtLeast(SHORTEST_SLEEP))
            if (playedSinceLine() >= Tunables.SMOOTHNESS_EVERY) safely { write() }
        }
    }

    /** The stream ended or is about to be stopped. Further calls do nothing. */
    fun end() {
        if (playedSinceLine() >= SHORTEST_REST) safely { write() }
        last = null
    }

    private fun playedSinceLine(): Duration = last?.let { (played.total - it.playedMs).milliseconds } ?: Duration.ZERO

    private fun write() {
        val before = last ?: return
        val now = read()
        last = now
        if (now.counters == null) return
        val line = smoothBetween(number, before, now, knownSize.width, knownSize.height)
        log.info(
            "Stream {} smooth: {} of {} pictures dropped in {} s, {}x{}, waited {} times for {} ms",
            line.number, line.dropped, line.pictures, line.seconds, line.width, line.height, line.waits, line.waitedMs,
        )
    }

    private fun read(): Reading {
        counters()?.let { knownCounters = it }
        size().let { if (it.width > 0) knownSize = it }
        val found = knownCounters
        found?.ensureUpdated()
        return Reading(
            found, found?.droppedBufferCount ?: 0, found?.renderedOutputBufferCount ?: 0, played.total, waits, waited.total,
        )
    }

    private inline fun safely(work: () -> Unit) {
        try {
            work()
        } catch (e: RuntimeException) {
            log.warn("The dropped pictures could not be read", e)
            last = null
        }
    }

    /** Adds up the time in which something is the case. */
    private inner class Stopwatch {
        private var sum = 0L
        private var since: Long? = null
        val isRunning get() = since != null
        val total get() = sum + (since?.let { clock() - it } ?: 0)

        fun run(on: Boolean) {
            if (on == isRunning) return
            if (on) {
                since = clock()
            } else {
                sum = total
                since = null
            }
        }
    }
}
