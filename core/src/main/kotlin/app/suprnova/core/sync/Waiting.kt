package app.suprnova.core.sync

import app.suprnova.core.connections.Connections
import app.suprnova.core.storage.DueStep
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Whether a stopped step may start again. */
internal enum class Hold {
    GO,
    WAIT,

    /** As [WAIT], and the lines of the provider's steps show [PartState.WaitingForPlayback]. */
    WAIT_FOR_PLAYBACK,
}

/**
 * When a load waits for playback. This first version pauses nothing. It only starts a stopped step again as soon as the
 * provider's connection is free.
 *
 * The facts of the round are a flow, because a manual refresh that is added during a pause ends it.
 */
internal open class WaitingRules(protected val connections: Connections) {

    /**
     * True: [step] must stop, or must not start. The round reads the first value before each start and follows the flow while
     * the step runs. It stops the step with [StepPausedException] and then follows [hold].
     */
    open fun mustPause(step: DueStep, round: StateFlow<RoundFacts>): Flow<Boolean> = flowOf(false)

    /** The round follows this flow for each stopped step, also for the login check, until it says [Hold.GO]. */
    open fun hold(step: DueStep, round: StateFlow<RoundFacts>): Flow<Hold> =
        connections.catalogFree(round.value.account).map { free -> if (free) Hold.GO else Hold.WAIT }
}
