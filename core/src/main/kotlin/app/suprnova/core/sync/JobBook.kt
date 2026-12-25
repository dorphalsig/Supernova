package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Written
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.JobStore
import kotlinx.coroutines.flow.first

internal val JobState.hasFailed: Boolean get() = lastProblem != null && failedRounds > 0

/** The results in [JobStore], and those that a full storage did not take. Without them a failed step would look as if it had never run. */
internal class JobBook(private val jobs: JobStore, private val now: () -> Long) {
    private val unsaved = mutableMapOf<DueStep, JobState>()

    suspend fun read(account: AccountId): Map<DueStep, JobState> =
        jobs.jobs(account).first().associateBy { it.step } + unsaved.filterKeys { it.account == null || it.account == account }

    /** False: the storage is full. */
    suspend fun tried(step: DueStep): Boolean = jobs.tried(step) is Written.Ok

    /** Saves the result of a step. [problem] is null after a success. Returns the problem that counts in the end. */
    suspend fun ended(step: DueStep, problem: SyncProblem?): SyncProblem? {
        val written = if (problem == null) jobs.finished(step) else jobs.failed(step, problem)
        if (written is Written.Ok) {
            unsaved -= step
            return problem
        }
        val counts = problem ?: SyncProblem.STORAGE_FULL
        val before = unsaved[step] ?: jobs.jobs(step.account ?: AccountId(0)).first().firstOrNull { it.step == step }
        unsaved[step] = JobState(step, now(), before?.lastSuccess, (before?.failedRounds ?: 0) + 1, counts)
        return counts
    }
}
