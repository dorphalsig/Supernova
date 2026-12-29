package app.suprnova.core.sync

import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Who may write lists into the storage. Channels go first, so that live TV is ready as early as possible although movies
 * and series load beside them. It also keeps the sorting and the end of the series list apart.
 */
internal class StoreTurns {
    private val turn = Mutex()

    /** How much work for the channels waits or runs. */
    private val channels = MutableStateFlow(0)

    /** Keeps all others waiting until the result is closed. Any thread may call it. */
    fun reserveForChannels(): AutoCloseable {
        channels.update { it + 1 }
        val open = AtomicBoolean(true)
        return AutoCloseable { if (open.getAndSet(false)) channels.update { it - 1 } }
    }

    suspend fun <T> forChannels(work: suspend () -> T): T = reserveForChannels().use { turn.withLock { work() } }

    /** Runs [work] as soon as nothing of the channels waits. */
    suspend fun <T> forOthers(work: suspend () -> T): T {
        while (true) {
            channels.first { it == 0 }
            turn.withLock { if (channels.value == 0) return work() }
        }
    }
}
