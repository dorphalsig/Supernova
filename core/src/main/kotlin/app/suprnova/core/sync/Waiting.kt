package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.connections.Connections
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.DueStep
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

/** Whether a stopped step may start again. */
internal enum class Hold {
    GO,
    WAIT,

    /** As [WAIT], and the lines of the provider's steps show [PartState.WaitingForPlayback]. */
    WAIT_FOR_PLAYBACK,
}

/** The steps that a daily round leaves for the time after playback. */
private val PAUSED_WHILE_PLAYING = LIST_STEPS + SyncStep.SORT_CHANNELS

/**
 * When a load waits for playback.
 *
 * A daily round pauses its lists and their sorting while a channel plays. A first load and a manual refresh go on (item 142).
 * Any step that asks the provider waits as long as [Connections] has no permit for it. That happens during playback if
 * catalog requests count towards the limit of the account and it leaves no room.
 *
 * The facts of the round are a flow, because a manual refresh that is added during a pause ends it.
 */
internal open class WaitingRules(private val connections: Connections, private val accounts: AccountStore) {

    /**
     * True: [step] must stop, or must not start. The round reads the first value before each start and follows the flow while
     * the step runs. It stops the step with [StepPausedException] and then follows [hold].
     */
    open fun mustPause(step: DueStep, round: StateFlow<RoundFacts>): Flow<Boolean> =
        if (step.step !in PAUSED_WHILE_PLAYING) flowOf(false)
        else combine(connections.playbackActive, round) { playing, facts ->
            playing && (!facts.firstLoad || Tunables.LOAD_WAITS_WHILE_PLAYING) && SyncQueue.Reason.MANUAL !in facts.reasons
        }

    /** The round follows this flow for each stopped step, also for the login check, until it says [Hold.GO]. */
    open fun hold(step: DueStep, round: StateFlow<RoundFacts>): Flow<Hold> =
        combine(
            mustPause(step, round), connections.catalogFree(round.value.account), connections.playbackActive, catalogCounts(round.value.account),
        ) { paused, free, playing, counts ->
            when {
                paused -> Hold.WAIT_FOR_PLAYBACK
                free || step.step !in PROVIDER_STEPS -> Hold.GO
                // While requests don't count, only the second try of a refused stream stops them, and that is over soon.
                playing && counts -> Hold.WAIT_FOR_PLAYBACK
                else -> Hold.WAIT
            }
        }.distinctUntilChanged()

    private fun catalogCounts(account: AccountId): Flow<Boolean> =
        accounts.account(account).map { it?.catalogCounts ?: false }.distinctUntilChanged()
}
