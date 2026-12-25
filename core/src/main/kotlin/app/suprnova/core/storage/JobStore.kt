package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

interface JobStore {
    fun jobs(account: AccountId): Flow<List<JobState>>                        // also the files that belong to no account
    suspend fun tried(step: DueStep): Written<Unit>
    suspend fun finished(step: DueStep): Written<Unit>
    suspend fun failed(step: DueStep, problem: SyncProblem): Written<Unit>
}

data class DueStep(val account: AccountId?, val step: SyncStep, val part: String = "")

data class JobState(val step: DueStep, val lastTry: Long?, val lastSuccess: Long?, val failedRounds: Int, val lastProblem: SyncProblem?)

/**
 * The job states in the table `job`. A step without an account is stored with account 0.
 *
 * @param store the thread for writing
 * @param now the time in UTC seconds
 */
class RealJobStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val store: CoroutineDispatcher,
    private val now: () -> Long,
) : JobStore {
    private val dao = database.jobDao()

    override fun jobs(account: AccountId): Flow<List<JobState>> =
        dao.watch(account.value).map { rows -> rows.map { it.state() } }.distinctUntilChanged()

    override suspend fun tried(step: DueStep): Written<Unit> = change(step) { it.copy(lastTry = now()) }

    override suspend fun finished(step: DueStep): Written<Unit> =
        change(step) { it.copy(lastSuccess = now(), failedRounds = 0, lastProblem = null) }

    override suspend fun failed(step: DueStep, problem: SyncProblem): Written<Unit> =
        change(step) { it.copy(failedRounds = it.failedRounds + 1, lastProblem = problem.number) }

    private suspend fun change(step: DueStep, change: (JobRow) -> JobRow): Written<Unit> = withContext(store) {
        database.write(cleanup) {
            val account = step.account?.value ?: NO_ACCOUNT
            val row = dao.job(account, step.step.number, step.part) ?: JobRow(account, step.step.number, step.part)
            dao.put(change(row))
        }
    }

    private fun JobRow.state() = JobState(
        DueStep(accountId.takeIf { it != NO_ACCOUNT }?.let(::AccountId), SyncStep.entries.first { it.number == step }, part),
        lastTry, lastSuccess, failedRounds,
        lastProblem?.let { number -> SyncProblem.entries.first { it.number == number } },
    )

    private companion object {
        const val NO_ACCOUNT = 0L
    }
}
