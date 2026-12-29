package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.SyncProblem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import org.slf4j.LoggerFactory

/** What a provider may answer that does not take several requests at a time. A login check reads code 403 as a wrong login. */
internal val NOT_BESIDE_OTHERS = setOf(
    SyncProblem.REFUSED, SyncProblem.TOO_MANY_REQUESTS, SyncProblem.NO_ANSWER, SyncProblem.NOT_A_LIST, SyncProblem.BROKEN_OFF,
    SyncProblem.WRONG_LOGIN,
)

/**
 * Every request of [ListSteps] to the provider needs a turn: login checks, categories, whole lists and lists by category.
 *
 * Several turns of an account run at the same time as long as the provider takes it. Once a request fails that ran beside
 * another one, only one turn of this account runs at a time. The failed request starts again in its next turn, and the
 * others are not touched. What fails alone is a real failure.
 *
 * One at a time, the channels come first: while [channels] works, the other lists get no turn, also between two requests.
 *
 * It needs the single thread of the sync queue. Only [Turn.close] may come from another thread.
 */
internal class ProviderTurns {
    private data class State(
        val running: List<Turn> = emptyList(), val waiting: List<Turn> = emptyList(),
        val alone: Set<AccountId> = emptySet(), val channels: Set<AccountId> = emptySet(),
    )

    private val state = MutableStateFlow(State())

    /** The step that reads the channels, from its first request to its end. */
    suspend fun <T> channels(account: AccountId, work: suspend () -> T): T {
        state.update { it.copy(channels = it.channels + account) }
        try {
            return work()
        } finally {
            state.update { it.copy(channels = it.channels - account) }
        }
    }

    /** From now on, as after a request that failed beside another one. */
    fun oneAtATime(account: AccountId) = state.update { it.copy(alone = it.alone + account) }

    /** Runs [wait], a long wait of the step in [channels]. The other lists get turns meanwhile. */
    suspend fun letOthersPass(account: AccountId, type: ListType, wait: suspend () -> Unit) {
        if (type != ListType.LIVE || account !in state.value.channels) return wait()
        state.update { it.copy(channels = it.channels - account) }
        try {
            wait()
        } finally {
            state.update { it.copy(channels = it.channels + account) }
        }
    }

    /** The turns of one piece of work, one after another. */
    inner class Turn(private val account: AccountId, private val type: ListType) : AutoCloseable {
        /** Another turn of the account ran at the same time as the last one of this. */
        var beside = false
            private set

        /** Now, not since the start of the turn, as [beside]. */
        val isAlone: Boolean get() = state.value.running.none { it !== this && it.account == account }

        /** Waits for the turn, unless it is still held. [onWait] is called if that takes time, and [waiting] runs the wait. */
        suspend fun take(onWait: () -> Unit, waiting: suspend (wait: suspend () -> Unit) -> Unit) {
            if (this in state.value.running) return
            if (!state.value.mayStart(this)) {
                onWait()
                state.update { it.copy(waiting = it.waiting + this) }
                try {
                    // Asked again, because another one can be faster until the wait has ended. From here on nothing suspends.
                    while (!state.value.mayStart(this)) waiting { state.first { it.mayStart(this) } }
                } finally {
                    state.update { it.copy(waiting = it.waiting - this) }
                }
            }
            val others = state.value.running.filter { it.account == account }
            others.forEach { it.beside = true }
            beside = others.isNotEmpty()
            state.update { it.copy(running = it.running + this) }
        }

        /** True: the request may have failed only because of another one. It has to be sent again after the next [take]. */
        fun failedBesideAnother(problem: SyncProblem): Boolean {
            // After the end of the turn the answer was complete, so what is wrong with it is its own fault.
            if (problem !in NOT_BESIDE_OTHERS || !beside || this !in state.value.running) return false
            log.info("A request for {} of account {} failed beside another one: {}. One at a time now", type, account.value, problem)
            state.update { it.copy(running = it.running - this, alone = it.alone + account) }
            return true
        }

        /** The answer has arrived, so the next one may ask. */
        override fun close() = state.update { it.copy(running = it.running - this) }

        private fun State.mayStart(turn: Turn): Boolean = account !in alone ||
            (running.none { it.account == account } && (type == ListType.LIVE || account !in channels) &&
                waiting.none { it !== turn && it.account == account && it.type < type })
    }

    private companion object {
        val log = LoggerFactory.getLogger("sync")
    }
}
