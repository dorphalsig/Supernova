package app.suprnova.core.sync

import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.storage.DueStep

internal val CATEGORY_STEPS = setOf(SyncStep.LIVE_CATEGORIES, SyncStep.MOVIE_CATEGORIES, SyncStep.SERIES_CATEGORIES)
internal val LIST_STEPS = setOf(SyncStep.CHANNELS, SyncStep.MOVIES, SyncStep.SERIES)
internal val GUIDE_STEPS = setOf(SyncStep.PROVIDER_GUIDE, SyncStep.PUBLIC_GUIDE)

/** What may load while the channels are sorted for the first time. */
private val BESIDE_SORTING = setOf(SyncStep.MOVIES, SyncStep.SERIES)

/** The steps that ask the provider's server and so need a permit and the login check. */
internal val PROVIDER_STEPS = CATEGORY_STEPS + LIST_STEPS + SyncStep.LOGIN_CHECK + SyncStep.PROVIDER_GUIDE

/**
 * Decides which step may start now. The numbers of [SyncStep] are the order of a load; this class adds what may overlap.
 *
 * @param listsTogether the three lists load at the same time. Otherwise one follows the other
 * @param sorted the channels were already sorted in this round
 */
internal class StepOrder(private val listsTogether: Boolean, private val sorted: Boolean) {

    /** Live TV must not wait for the other lists. A later sorting waits for them, because it would hold them up for nothing. */
    private val sortsBesideLists = listsTogether && !sorted

    /**
     * Goes through the steps in order and returns the first one that nothing holds up, or null.
     *
     * @param open every step that is due, running or stopped, in the order of a load and without the login check
     * @param running the steps in work, also the login check
     * @param aside those of [running] that wait for the end of playback. They let the later ones pass
     * @param held the stopped steps that wait to start again, also the login check
     */
    fun next(open: List<DueStep>, running: Set<DueStep>, held: Set<DueStep>, aside: Set<DueStep> = emptySet()): DueStep? {
        val loginHeld = held.any { it.step == SyncStep.LOGIN_CHECK }
        val working = (running - aside).map { it.step }
        // Without the new channels there is nothing to sort, and the guides need the result.
        val channelsWait = aside.any { it.step == SyncStep.LIVE_CATEGORIES || it.step == SyncStep.CHANNELS }
        val oneWaits = aside.isNotEmpty()
        val unfinished = mutableListOf<SyncStep>()
        var oneIsStopped = false
        for (step in open) {
            when {
                step in aside -> Unit
                step in running -> unfinished += step.step
                step in held || (loginHeld && step.step in PROVIDER_STEPS) -> oneIsStopped = true
                // A stopped step lets the later ones pass, but the lists keep their order and the cleanup stays last.
                oneIsStopped && (step.step in CATEGORY_STEPS || step.step in LIST_STEPS || step.step == SyncStep.CLEANUP) -> Unit
                (channelsWait && (step.step == SyncStep.SORT_CHANNELS || step.step in GUIDE_STEPS)) || (oneWaits && step.step == SyncStep.CLEANUP) -> Unit
                unfinished.none { comesBefore(it, step.step) } && fitsBeside(step.step, working) -> return step
                else -> unfinished += step.step
            }
        }
        return null
    }

    private fun comesBefore(other: SyncStep, step: SyncStep): Boolean = when {
        // The reference loads beside the lists, and only the cleanup waits for it.
        other == SyncStep.CHANNEL_REFERENCE -> step == SyncStep.CLEANUP
        step == SyncStep.CHANNEL_REFERENCE -> other < SyncStep.CHANNELS
        step == SyncStep.MOVIES || step == SyncStep.SERIES ->
            other < step && !(listsTogether && (other in LIST_STEPS || other == SyncStep.SORT_CHANNELS))
        else -> other < step
    }

    private fun fitsBeside(step: SyncStep, running: List<SyncStep>): Boolean = when (step) {
        SyncStep.CHANNEL_REFERENCE -> true
        // The guides match against the result of the sorting. StoreTurns keeps it apart from what the lists write.
        SyncStep.SORT_CHANNELS -> running.all { it == SyncStep.CHANNEL_REFERENCE || (sortsBesideLists && it in BESIDE_SORTING) }
        in PROVIDER_STEPS -> SyncStep.LOGIN_CHECK !in running &&
            (SyncStep.SORT_CHANNELS !in running || (sortsBesideLists && step in BESIDE_SORTING)) &&
            running.count { it in PROVIDER_STEPS } < Tunables.PARALLEL_CATALOG_REQUESTS
        // Public files load one after another.
        else -> SyncStep.SORT_CHANNELS !in running && step !in running
    }
}
