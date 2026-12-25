package app.suprnova.core.playback

import app.suprnova.core.storage.PlayableChannel
import kotlinx.coroutines.awaitCancellation

/** When [Tuner] asks again whether the channel may play. T81 writes it. Until then nothing asks again. */
internal open class ProgramLock {
    /**
     * Returns at [PlayableChannel.askAgainAt], or when the channel got another guide. [Tuner] then reads the channel again,
     * locks it or starts it, and calls this again with the new values.
     */
    open suspend fun waitForChange(channel: PlayableChannel) {
        awaitCancellation()
    }
}
