package app.suprnova.core.sync

import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.storage.DueStep

internal val CATEGORY_STEPS = setOf(SyncStep.LIVE_CATEGORIES, SyncStep.MOVIE_CATEGORIES, SyncStep.SERIES_CATEGORIES)
internal val LIST_STEPS = setOf(SyncStep.CHANNELS, SyncStep.MOVIES, SyncStep.SERIES)
internal val GUIDE_STEPS = setOf(SyncStep.PROVIDER_GUIDE, SyncStep.PUBLIC_GUIDE)

/** The steps that ask the provider's server and so need a permit and the login check. */
internal val PROVIDER_STEPS = CATEGORY_STEPS + LIST_STEPS + SyncStep.LOGIN_CHECK + SyncStep.PROVIDER_GUIDE

/**
 * Decides which step may start now. The numbers of [SyncStep] are the order of a load; this class adds what may overlap.
 *
 * @param listsTogether movies and series load at the same time. Otherwise one follows the other
 */
internal class StepOrder(private val listsTogether: Boolean) {

    /**
     * Goes through the steps in order and returns the first one that nothing holds up, or null.
     *
     * @param open every step that is due, running or stopped, in the order of a load and without the login check
     * @param running the steps in work, also the login check
     * @param held the stopped steps that wait to start again, also the login check
     */
    fun next(open: List<DueStep>, running: Set<DueStep>, held: Set<DueStep>): DueStep? {
        val loginHeld = held.any { it.step == SyncStep.LOGIN_CHECK }
        val unfinished = mutableListOf<SyncStep>()
        var oneIsStopped = false
        for (step in open) {
            when {
                step in running -> unfinished += step.step
                step in held || (loginHeld && step.step in PROVIDER_STEPS) -> oneIsStopped = true
                // A stopped step lets the later ones pass, but the lists keep their order and the cleanup stays last.
                oneIsStopped && (step.step in CATEGORY_STEPS || step.step in LIST_STEPS || step.step == SyncStep.CLEANUP) -> Unit
                unfinished.none { comesBefore(it, step.step) } && fitsBeside(step.step, running.map { it.step }) -> return step
                else -> unfinished += step.step
            }
        }
        return null
    }

    private fun comesBefore(other: SyncStep, step: SyncStep): Boolean = when {
        // The reference loads beside the lists, and only the cleanup waits for it.
        other == SyncStep.CHANNEL_REFERENCE -> step == SyncStep.CLEANUP
        step == SyncStep.CHANNEL_REFERENCE -> other < SyncStep.CHANNELS
        other == SyncStep.MOVIES && step == SyncStep.SERIES -> !listsTogether
        else -> other < step
    }

    private fun fitsBeside(step: SyncStep, running: List<SyncStep>): Boolean = when (step) {
        SyncStep.CHANNEL_REFERENCE -> true
        // Sorting reads what the lists write, and the guides match against its result. So only the reference may load beside it.
        SyncStep.SORT_CHANNELS -> running.all { it == SyncStep.CHANNEL_REFERENCE }
        in PROVIDER_STEPS -> SyncStep.LOGIN_CHECK !in running && SyncStep.SORT_CHANNELS !in running &&
            running.count { it in PROVIDER_STEPS } < Tunables.PARALLEL_CATALOG_REQUESTS
        // Public files load one after another.
        else -> SyncStep.SORT_CHANNELS !in running && step !in running
    }
}
