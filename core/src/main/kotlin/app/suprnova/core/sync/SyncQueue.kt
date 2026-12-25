package app.suprnova.core.sync

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.storage.DueStep
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow

interface SyncQueue {
    fun start(account: AccountId, reason: Reason)                             // returns at once
    fun retry(account: AccountId, part: CatalogPart)
    suspend fun round(account: AccountId, reason: Reason): Boolean            // for SyncWorker: waits for the end. false: a step failed. Cancelling ends the step in work
    val status: StateFlow<CatalogStatus>
    enum class Reason { FIRST_LOAD, MANUAL, OPENED, TIMER, PLAYBACK_ENDED, SETTINGS_CHANGED }
}

enum class CatalogPart { CHANNELS, MOVIES, SERIES, GUIDE }

data class CatalogStatus(val parts: Map<CatalogPart, PartState>, val running: Boolean, val catalogSuccess: Long?, val guideSuccess: Long?, val guideMissed: Boolean)

sealed interface PartState {
    data object Waiting : PartState
    data object WaitingForPlayback : PartState
    data class Loading(val stored: Int) : PartState
    data object Done : PartState
    data class Failed(val problem: SyncProblem) : PartState
}

interface StepRunner {                                                    // one implementation for each group of steps
    val steps: Set<SyncStep>
    suspend fun wanted(account: AccountId): List<WantedStep>                // everything that the account needs now, due or not. Never LOGIN_CHECK
    suspend fun run(step: DueStep, progress: (Int) -> Unit): StepResult     // cancelled when the step must stop
}

data class WantedStep(val step: DueStep, val everyHours: Int)               // 0: due as long as the runner wants it. Only SORT_CHANNELS and the step that deletes the public guides

sealed interface StepResult {
    data object Done : StepResult
    data class LoginRight(val facts: AccountFacts) : StepResult             // only LOGIN_CHECK
    data class Failed(val problem: SyncProblem) : StepResult
}

class StepPausedException : CancellationException("paused")                 // cancels a step that starts again later
