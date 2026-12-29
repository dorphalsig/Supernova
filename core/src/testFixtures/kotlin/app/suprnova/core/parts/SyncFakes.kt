package app.suprnova.core.parts

import androidx.work.WorkerFactory
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.TitleId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.DueStep
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.DailyWork
import app.suprnova.core.sync.ShortGuide
import app.suprnova.core.sync.StepProgress
import app.suprnova.core.sync.StepResult
import app.suprnova.core.sync.StepRunner
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.sync.WantedStep
import kotlinx.coroutines.flow.StateFlow

class FakeDailyWork(val calls: Calls = Calls()) : DailyWork {
    override val factory: WorkerFactory get() = calls.answer("factory")
    override fun schedule() = calls.done("schedule")
}

class FakeShortGuide(val calls: Calls = Calls()) : ShortGuide {
    override suspend fun load(filter: Filter, account: AccountId, titles: List<TitleId>) = calls.done("load", filter, account, titles)
}

class FakeSyncQueue(val calls: Calls = Calls()) : SyncQueue {
    override fun start(account: AccountId, reason: SyncQueue.Reason) = calls.done("start", account, reason)
    override fun retry(account: AccountId, part: CatalogPart) = calls.done("retry", account, part)
    override suspend fun round(account: AccountId, reason: SyncQueue.Reason): Boolean = calls.answer("round", account, reason)
    override val status: StateFlow<CatalogStatus> get() = calls.answer("status")
}

class FakeStepRunner(val calls: Calls = Calls()) : StepRunner {
    override val steps: Set<SyncStep> get() = calls.answer("steps")
    override suspend fun wanted(account: AccountId): List<WantedStep> = calls.answer("wanted", account)
    override suspend fun run(step: DueStep, progress: (StepProgress) -> Unit): StepResult = calls.answer("run", step, progress)
}
