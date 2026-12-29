package app.suprnova.core.sync

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.Feature
import app.suprnova.core.common.ListType
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeCatalogStore
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakeGuideChoiceStore
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.ListState
import app.suprnova.core.testing.FakeClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import org.slf4j.event.Level
import org.slf4j.Marker
import org.slf4j.helpers.LegacyAbstractLogger
import org.slf4j.helpers.MessageFormatter

internal val ACCOUNT = AccountId(1)
internal val PROVIDER_GUIDE = DueStep(ACCOUNT, SyncStep.PROVIDER_GUIDE, "provider:1")
internal const val HOUR = 3600L
internal fun step(step: SyncStep) = DueStep(ACCOUNT, step)
internal fun publicGuide(id: String) = DueStep(null, SyncStep.PUBLIC_GUIDE, id)

/**
 * An invented provider with runners for every step. It outlives a queue, so that a test can start the app again.
 * A step ends at once with Done, unless the test gives it an answer in [answers] or keeps it in work with [block].
 */
internal class InventedLoad {
    val clock = FakeClock(1_000_000_000)
    val jobs = MemoryJobStore(clock)
    val log = RecordingLogger()
    val catalogFree = MutableStateFlow(true)
    val playing = MutableStateFlow(false)
    val connections = FakeConnections(Calls().apply { set("catalogFree", catalogFree); set("playbackActive", playing) })
    val settings = Calls().apply { set("get", "1") }
    val lists = Calls()
    val choices = Calls().apply { set("filesInUse", emptySet<String>()) }
    val account = MutableStateFlow(account())
    val accounts = Calls().apply { set("account", account) }

    /** "+STEP part" for each start, "-STEP part" for each end, also of a stopped step. */
    val events = mutableListOf<String>()
    val answers = mutableMapOf<DueStep, suspend ((StepProgress) -> Unit) -> StepResult>()
    val wanted = mutableListOf(
        WantedStep(step(SyncStep.LIVE_CATEGORIES), CATALOG_HOURS),
        WantedStep(step(SyncStep.MOVIE_CATEGORIES), CATALOG_HOURS),
        WantedStep(step(SyncStep.SERIES_CATEGORIES), CATALOG_HOURS),
        WantedStep(step(SyncStep.CHANNELS), CATALOG_HOURS),
        WantedStep(step(SyncStep.CHANNEL_REFERENCE), FILES_HOURS),
        WantedStep(step(SyncStep.MOVIES), CATALOG_HOURS),
        WantedStep(step(SyncStep.SERIES), CATALOG_HOURS),
        WantedStep(step(SyncStep.CLEANUP), FILES_HOURS),
    )
    val guidesWanted = mutableListOf(
        WantedStep(PROVIDER_GUIDE, GUIDE_HOURS), WantedStep(publicGuide("de"), 24), WantedStep(publicGuide("at"), 8),
    )
    var sortingDue = true
    var hasChannels = true
    var withoutRunner = emptySet<SyncStep>()
    var guideRunnersAsked = 0

    init {
        listsCompleted(false)
        answers[step(SyncStep.LOGIN_CHECK)] = { loginRight() }
    }

    /** False: the next round is a first load. */
    fun listsCompleted(yes: Boolean) = lists.set("listState", ListState(null, 0, yes, if (yes) 1L else null, null))

    fun fail(step: DueStep, problem: SyncProblem) {
        answers[step] = { StepResult.Failed(problem) }
    }

    /** Keeps the step in work until the returned value is completed. */
    fun block(step: DueStep): CompletableDeferred<StepResult> {
        val end = CompletableDeferred<StepResult>()
        answers[step] = { end.await() }
        return end
    }

    fun hang(step: DueStep) {
        answers[step] = { awaitCancellation() }
    }

    fun works(step: DueStep) {
        answers -= step
    }

    /** What was started, in order. */
    fun started() = events.filter { it.startsWith("+") }.map { it.drop(1).trim() }

    fun queue(
        scope: CoroutineScope, features: Set<Feature> = setOf(Feature.GUIDE), daily: DailyRules = DailyRules(),
        waiting: (Connections, AccountStore) -> WaitingRules = ::WaitingRules,
    ) = RealSyncQueue(
        {
            SyncParts(
                listOf(runner(SyncStep.entries.toSet() - GUIDE_STEPS) { wanted + sorting() }),
                { listOf(runner(GUIDE_STEPS) { guideRunnersAsked++; guidesWanted.toList() }) },
                jobs, FakeCatalogStore(lists), { FakeGuideChoiceStore(choices) }, FakeSettings(settings), FakeAccountStore(accounts), connections, clock,
            )
        },
        features, scope, daily, waiting, log,
    )

    private fun sorting() = if (sortingDue) listOf(WantedStep(step(SyncStep.SORT_CHANNELS), 0)) else emptyList()

    private fun runner(all: Set<SyncStep>, wants: () -> List<WantedStep>) = object : StepRunner {
        override val steps get() = all - withoutRunner
        override suspend fun wanted(account: AccountId) = wants()
        override suspend fun run(step: DueStep, progress: (StepProgress) -> Unit): StepResult {
            events += "+${step.step} ${step.part}"
            try {
                val result = answers[step]?.invoke(progress) ?: StepResult.Done
                if (result == StepResult.Done) {
                    if ((step.step == SyncStep.CHANNELS && hasChannels) || step.step == SyncStep.CHANNEL_REFERENCE) sortingDue = true
                    if (step.step == SyncStep.SORT_CHANNELS) sortingDue = false
                }
                return result
            } finally {
                events += "-${step.step} ${step.part}"
            }
        }
    }

    companion object {
        val CATALOG_HOURS = Tunables.CATALOG_INTERVAL.inWholeHours.toInt()
        val GUIDE_HOURS = Tunables.GUIDE_INTERVAL.inWholeHours.toInt()
        val FILES_HOURS = Tunables.FILES_INTERVAL.inWholeHours.toInt()

        fun loginRight(activeConnections: Int = 0) = StepResult.LoginRight(AccountFacts(null, 1, activeConnections, allowsTs = true, allowsHls = true))
        fun account() = Account(ACCOUNT, "", 0, AccountStatus.ACTIVE, null, 1, true, true, false, null, emptyList())
    }
}

/** Keeps the results as the real store does: they stay when the app is started again. */
internal class MemoryJobStore(private val clock: FakeClock) : JobStore {
    private val states = MutableStateFlow(emptyMap<DueStep, JobState>())
    var full = false
    val triedSteps = mutableListOf<DueStep>()

    operator fun get(step: DueStep) = states.value[step]

    /** Sets the time of the last success. */
    operator fun set(step: DueStep, success: Long) {
        states.value += step to JobState(step, success, success, 0, null)
    }

    override fun jobs(account: AccountId): Flow<List<JobState>> = states.map { it.values.filter { job -> job.step.account == null || job.step.account == account } }
    override suspend fun tried(step: DueStep) = change(step) { it.copy(lastTry = clock()) }.also { triedSteps += step }
    override suspend fun finished(step: DueStep) = change(step) { it.copy(lastSuccess = clock(), failedRounds = 0, lastProblem = null) }
    override suspend fun failed(step: DueStep, problem: SyncProblem) = change(step) { it.copy(failedRounds = it.failedRounds + 1, lastProblem = problem) }

    private fun change(step: DueStep, change: (JobState) -> JobState): Written<Unit> {
        if (full) return Written.StorageFull
        states.value += step to change(states.value[step] ?: JobState(step, null, null, 0, null))
        return Written.Ok(Unit)
    }
}

/** Keeps each line as "LEVEL text". Refuses the values that the app's log would remove. */
internal class RecordingLogger : LegacyAbstractLogger() {
    val lines = mutableListOf<String>()
    override fun isTraceEnabled() = false
    override fun isDebugEnabled() = true
    override fun isInfoEnabled() = true
    override fun isWarnEnabled() = true
    override fun isErrorEnabled() = true
    override fun getFullyQualifiedCallerName(): String? = null
    override fun handleNormalizedLoggingCall(level: Level, marker: Marker?, message: String?, arguments: Array<out Any?>?, throwable: Throwable?) {
        arguments?.forEach { check(it == null || it is Number || it is Boolean || it is Enum<*>) { "the log removes $it" } }
        lines += "$level ${MessageFormatter.basicArrayFormat(message, arguments)}" + (throwable?.let { " ${it.javaClass.simpleName}" } ?: "")
    }
}
