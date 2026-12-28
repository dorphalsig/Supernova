package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Feature
import app.suprnova.core.common.SettingName
import app.suprnova.core.connections.Connections
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.GuideChoiceStore
import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.Settings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * What the queue uses from the other parts.
 *
 * @param runners the runners of the lists, of sorting and of the cleanup
 * @param guideRunners the runners of the guides, and [choices] the chosen guides. Both are called only with the feature GUIDE
 */
class SyncParts(
    val runners: List<StepRunner>,
    val guideRunners: () -> List<StepRunner>,
    val jobs: JobStore,
    val lists: CatalogStore,
    val choices: () -> GuideChoiceStore,
    val settings: Settings,
    val accounts: AccountStore,
    val connections: Connections,
    val now: () -> Long,
)

/**
 * Runs one [Round] at a time. A call during a round of the same account joins it, others wait for the next one.
 *
 * All state is used only on the thread of [scope], so nothing here is locked.
 *
 * @param makeParts is called at the first use, so that the queue can be created before the database is open
 * @param scope lives as long as the process and has one thread
 */
class RealSyncQueue internal constructor(
    makeParts: () -> SyncParts,
    private val features: Set<Feature>,
    private val scope: CoroutineScope,
    private val daily: DailyRules,
    private val makeWaiting: (Connections, AccountStore) -> WaitingRules,
    private val log: Logger = LoggerFactory.getLogger("sync"),
) : SyncQueue {
    constructor(makeParts: () -> SyncParts, features: Set<Feature>, scope: CoroutineScope) : this(makeParts, features, scope, DailyRules(), ::WaitingRules)

    private val parts by lazy(makeParts)
    private val runners by lazy { parts.runners + if (Feature.GUIDE in features) parts.guideRunners() else emptyList() }
    private val waiting by lazy { makeWaiting(parts.connections, parts.accounts) }
    private val book by lazy { JobBook(parts.jobs, parts.now) }

    /** Every part is [PartState.Waiting] until the stored results are read. */
    private val shown = MutableStateFlow(
        StatusRules(emptyMap(), wanted = null, filesInUse = if (Feature.GUIDE in features) emptySet() else null, now = 0).status(round = null),
    )

    /** Starts at the first use of the queue: shows the stored results and follows the starts of [DailyRules]. */
    private val opening: Unit by lazy {
        scope.launch {
            showStoredResults()
            daily.starts(parts.connections).collect { (account, reason) -> add(Ask(account, reason)) }
        }
        Unit
    }

    /** Calls that no round has taken yet, and those of the round in work. */
    private val asks = mutableListOf<Ask>()
    private val joined = mutableListOf<Ask>()
    private var working = false
    private var round: Round? = null
    private var inWork: Deferred<Boolean>? = null
    private var roundShown = false

    override val status: StateFlow<CatalogStatus>
        get() {
            opening
            return shown
        }

    override fun start(account: AccountId, reason: SyncQueue.Reason) = send(Ask(account, reason))

    override fun retry(account: AccountId, part: CatalogPart) = send(Ask(account, reason = null, retry = part))

    override suspend fun round(account: AccountId, reason: SyncQueue.Reason): Boolean {
        val end = CompletableDeferred<Boolean>()
        val ask = Ask(account, reason, end = end)
        send(ask)
        try {
            return end.await()
        } catch (cancelled: CancellationException) {
            scope.launch { withdraw(ask) }
            throw cancelled
        }
    }

    private fun send(ask: Ask) {
        opening
        scope.launch { add(ask) }
    }

    private fun add(ask: Ask) {
        asks += ask
        round?.wake()
        if (working) return
        working = true
        scope.launch { work() }
    }

    /** One round after another until nobody asks any more. */
    private suspend fun work() {
        while (asks.isNotEmpty()) {
            val next = newRound(asks.first().account)
            round = next
            val result = scope.async { next.run() }
            inWork = result
            val good = try {
                result.await()
            } catch (cancelled: CancellationException) {
                currentCoroutineContext().ensureActive()
                false
            }
            round = null
            inWork = null
            joined.forEach { it.end?.complete(good) }
            joined.clear()
        }
        working = false
    }

    private fun newRound(account: AccountId) = Round(
        account, parts, runners, book, daily, waiting, ::filesInUse,
        newAsks = {
            val own = asks.filter { it.account == account }
            asks -= own.toSet()
            joined += own
            own
        },
        show = {
            roundShown = true
            shown.value = it
        },
        log = log,
    )

    /** The caller of [round] gave up. The round stops too, unless someone else asked for it. */
    private fun withdraw(ask: Ask) {
        if (asks.remove(ask)) return
        if (joined.remove(ask) && joined.isEmpty()) {
            log.info("Sync round for account {} is stopped by its caller", ask.account.value)
            inWork?.cancel()
        }
    }

    private suspend fun showStoredResults() {
        val account = parts.settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId) ?: return
        val stored = StatusRules(book.read(account), wanted = null, filesInUse(account), parts.now()).status(round = null)
        if (!roundShown) shown.value = stored
    }

    private suspend fun filesInUse(account: AccountId): Set<String>? =
        if (Feature.GUIDE in features) parts.choices().filesInUse(account) else null
}
