package app.suprnova.core.playback

import kotlin.time.Duration

/** The rules for a stream that stops while the user watches. T78 writes them. Until then nothing brings it back. */
internal open class Breaks {
    /**
     * Called when the running stream ended and its buffer is empty.
     *
     * @param failure why it ended. A clean end is [Failure.BROKEN_OFF]
     * @param playedFor how long the picture was there since the start or the last break
     * @param tryAgain shows [PlayerState.Reconnecting] with the number of the attempt and opens the stream again. null: the
     *   picture is back. After a failure with [Failure.isFinal], no further attempt makes sense
     * @return whether the picture is back. Otherwise the next listing follows, then the login check
     */
    open suspend fun recover(failure: Failure, playedFor: Duration, tryAgain: suspend (attempt: Int) -> Failure?): Boolean = false
}
