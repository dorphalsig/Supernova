package app.suprnova.core.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.connections.Connections
import app.suprnova.core.log.LogFile
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.Settings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

class SyncWorker(context: Context, parameters: WorkerParameters, private val queue: SyncQueue, private val settings: Settings, private val log: LogFile) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        TODO("LogFile.setDebug with the stored setting, then SyncQueue.round")
}

interface DailyWork {                                                      // the only access of the app to WorkManager
    val factory: WorkerFactory                                             // creates SyncWorker with SyncQueue, Settings and LogFile
    fun schedule()                                                         // registers the periodic work. A second call changes nothing
}

/** What the rules of [DailyRules] and [WaitingRules] know about the round in work. */
internal data class RoundFacts(
    val account: AccountId,
    /** One of the three lists had never a complete read when the round began. */
    val firstLoad: Boolean,
    /** Every reason that was added so far. */
    val reasons: Set<SyncQueue.Reason>,
    /** The lines on which the user pressed Retry. All steps of these parts are due. */
    val retried: Set<CatalogPart>,
)

/** What is special in the daily rounds. This first version starts no round by itself and skips nothing. */
internal open class DailyRules {

    /** Rounds that begin without a call of [SyncQueue.start]. The queue follows this flow from its first use on. */
    open fun starts(connections: Connections): Flow<Pair<AccountId, SyncQueue.Reason>> = emptyFlow()

    /** Asked after a login check that was right, and again before each choice of a step. False: the round skips its provider steps and counts as failed. */
    open fun providerStepsAllowed(round: RoundFacts, account: Account, facts: AccountFacts): Boolean = true

    /** Whether movies and series load at the same time. */
    open fun listsTogether(round: RoundFacts): Boolean = round.firstLoad
}
