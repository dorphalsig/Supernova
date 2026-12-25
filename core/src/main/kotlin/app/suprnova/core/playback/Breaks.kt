package app.suprnova.core.playback

import app.suprnova.core.common.Tunables
import kotlin.time.Duration

/** Counts the attempts to bring one listing back while the user watches it. */
internal class Breaks {
    /** Number of the last attempt since the listing played steadily. The first one is 1. */
    var attempt = 0
        private set

    /** The listing played for [duration] until it stopped. After [Tunables.STEADY_AFTER] the count starts again. */
    fun played(duration: Duration) {
        if (duration >= Tunables.STEADY_AFTER) attempt = 0
    }

    /** Counts one more attempt and returns the wait before it. null: all attempts are used. */
    fun next(): Duration? = Tunables.WATCH_RETRY_WAITS.getOrNull(attempt)?.also { attempt++ }
}
