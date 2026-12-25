package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Written
import kotlinx.coroutines.flow.Flow

interface JobStore {
    fun jobs(account: AccountId): Flow<List<JobState>>                        // also the files that belong to no account
    suspend fun tried(step: DueStep): Written<Unit>
    suspend fun finished(step: DueStep): Written<Unit>
    suspend fun failed(step: DueStep, problem: SyncProblem): Written<Unit>
}

data class DueStep(val account: AccountId?, val step: SyncStep, val part: String = "")

data class JobState(val step: DueStep, val lastTry: Long?, val lastSuccess: Long?, val failedRounds: Int, val lastProblem: SyncProblem?)
