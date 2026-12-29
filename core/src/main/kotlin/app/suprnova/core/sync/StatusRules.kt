package app.suprnova.core.sync

import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.JobState

private const val SECONDS_PER_HOUR = 3600L

/** behavior.md, Guide files: a guide is missed this long after its interval. */
private const val GUIDE_LATE_HOURS = 4L

/** The line of the loading screen that a step belongs to. */
internal fun partOf(step: SyncStep): CatalogPart? = when (step) {
    SyncStep.LOGIN_CHECK, SyncStep.LIVE_CATEGORIES, SyncStep.CHANNELS, SyncStep.SORT_CHANNELS -> CatalogPart.CHANNELS
    SyncStep.MOVIE_CATEGORIES, SyncStep.MOVIES -> CatalogPart.MOVIES
    SyncStep.SERIES_CATEGORIES, SyncStep.SERIES -> CatalogPart.SERIES
    SyncStep.PROVIDER_GUIDE, SyncStep.PUBLIC_GUIDE -> CatalogPart.GUIDE
    SyncStep.CONFIG_FILE, SyncStep.CHANNEL_REFERENCE, SyncStep.CLEANUP -> null
}

/** What a running round adds to the stored results. */
internal data class RoundView(
    /** The steps that the round still has to end. */
    val open: Collection<DueStep>,
    val running: Set<DueStep>,
    /** Those of [running] that wait for the end of playback. */
    val aside: Set<DueStep>,
    /** The steps that the round has started, also those that ended. */
    val begun: Set<DueStep>,
    val waitsForPlayback: Boolean,
    val progress: Map<CatalogPart, StepProgress>,
)

/**
 * Turns results into [CatalogStatus].
 *
 * @param jobs the stored results
 * @param wanted what the runners want, or null if they were not asked yet
 * @param filesInUse the guide files of the shown channels, or null without the feature GUIDE. The status then has no part GUIDE
 */
internal class StatusRules(
    private val jobs: Map<DueStep, JobState>,
    private val wanted: List<WantedStep>?,
    private val filesInUse: Set<String>?,
    private val now: Long,
) {
    /** @param round null if no round runs */
    fun status(round: RoundView?): CatalogStatus {
        val parts = CatalogPart.entries.filter { it != CatalogPart.GUIDE || filesInUse != null }
        return CatalogStatus(
            parts = parts.associateWith { part -> round?.let { duringRound(part, it) } ?: result(part) },
            running = round != null,
            catalogSuccess = oldest(LIST_STEPS.map { list -> jobs.values.firstOrNull { it.step.step == list }?.lastSuccess }),
            guideSuccess = oldest(filesInUse.orEmpty().map { guideJob(it)?.lastSuccess }),
            guideMissed = filesInUse.orEmpty().any(::isLate),
        )
    }

    /** Null: the round has nothing more to do for this part, so its result shows. */
    private fun duringRound(part: CatalogPart, round: RoundView): PartState? {
        val open = round.open.filter { partOf(it.step) == part }
        return when {
            open.isEmpty() -> null
            round.waitsForPlayback && open.none { it in round.running } && open.any { it.step in PROVIDER_STEPS || it.step == SyncStep.SORT_CHANNELS } ->
                PartState.WaitingForPlayback
            open.any { it in round.aside } && open.none { it in round.running && it !in round.aside } -> PartState.WaitingForPlayback
            round.begun.any { partOf(it.step) == part } -> {
                val progress = round.progress[part] ?: StepProgress(0)
                val sorting = part == CatalogPart.CHANNELS && round.running.any { it.step == SyncStep.SORT_CHANNELS }
                PartState.Loading(progress.stored, progress.found, progress.total, sorting)
            }
            else -> result(part).takeIf { it is PartState.Done } ?: PartState.Waiting
        }
    }

    private fun result(part: CatalogPart): PartState = if (part == CatalogPart.GUIDE) guideResult() else listResult(part)

    private fun listResult(part: CatalogPart): PartState {
        val own = jobs.values.filter { partOf(it.step.step) == part }
        val failed = own.filter { it.hasFailed }.maxWithOrNull(compareBy({ it.lastTry ?: 0 }, { it.step.step }))
        val succeeded = own.filter { it.lastSuccess != null }.map { it.step.step }
        // Sorting is not wanted if there is nothing to sort, for example without any channel.
        val sorted = part != CatalogPart.CHANNELS || SyncStep.SORT_CHANNELS in succeeded ||
            (wanted != null && wanted.none { it.step.step == SyncStep.SORT_CHANNELS })
        return when {
            failed != null -> PartState.Failed(checkNotNull(failed.lastProblem))
            succeeded.any { it in LIST_STEPS } && sorted -> PartState.Done
            else -> PartState.Waiting
        }
    }

    /** One file that is there is enough. The provider's problem comes first, because the texts speak of the provider. */
    private fun guideResult(): PartState {
        // The step with an empty part deletes the public guides and says nothing about a file.
        val files = (wanted?.map { it.step } ?: jobs.keys).filter { it.step in GUIDE_STEPS && !(it.step == SyncStep.PUBLIC_GUIDE && it.part.isEmpty()) }
        val results = files.sortedBy { it.step }.map { jobs[it] }
        return when {
            results.any { it?.lastSuccess != null && !it.hasFailed } -> PartState.Done
            results.isEmpty() -> if (wanted == null) PartState.Waiting else PartState.Done
            results.all { it?.hasFailed == true } -> PartState.Failed(checkNotNull(results.first()?.lastProblem))
            else -> PartState.Waiting
        }
    }

    private fun guideJob(file: String): JobState? = jobs.values.firstOrNull { it.step.step in GUIDE_STEPS && it.step.part == file }

    private fun isLate(file: String): Boolean {
        val interval = wanted?.firstOrNull { it.step.step in GUIDE_STEPS && it.step.part == file }?.everyHours?.toLong()
            ?: Tunables.GUIDE_INTERVAL.inWholeHours
        return (guideJob(file)?.lastSuccess ?: 0) + (interval + GUIDE_LATE_HOURS) * SECONDS_PER_HOUR < now
    }

    /** Null if one never succeeded, or if there is none. */
    private fun oldest(successes: List<Long?>): Long? = if (null in successes) null else successes.filterNotNull().minOrNull()
}
