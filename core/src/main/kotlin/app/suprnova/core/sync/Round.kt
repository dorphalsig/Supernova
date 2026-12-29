package app.suprnova.core.sync

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.JobState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.Logger

private const val SECONDS_PER_HOUR = 3600L

/** The problems of a step that was stopped. It did not fail and starts again. */
private val STOPPED = setOf(SyncProblem.INTERRUPTED, SyncProblem.NOT_NOW)

/** After these answers the provider gets no more requests in this round. */
private val PROVIDER_REFUSES = setOf(SyncProblem.WRONG_LOGIN, SyncProblem.EXPIRED, SyncProblem.TOO_MANY_REQUESTS)

/** A manual refresh loads these again, however young they are. */
private val REFRESHED = CATEGORY_STEPS + LIST_STEPS + GUIDE_STEPS

/** One call that wants a round: with a [reason], or for the [retry] of a part. [end] gets the result of the round. */
internal class Ask(val account: AccountId, val reason: SyncQueue.Reason?, val retry: CatalogPart? = null, val end: CompletableDeferred<Boolean>? = null)

/**
 * One run through all steps that are due. It asks the runners what they want, starts what [StepOrder] allows, and asks again
 * after each step and each added reason. Everything here runs on the thread of the caller; the steps report through [events].
 *
 * @param newAsks takes the calls that came for this account since the last question
 * @param show publishes a status
 */
internal class Round(
    private val account: AccountId,
    private val parts: SyncParts,
    private val runners: List<StepRunner>,
    private val book: JobBook,
    private val daily: DailyRules,
    private val waiting: WaitingRules,
    private val filesInUse: suspend (AccountId) -> Set<String>?,
    private val newAsks: () -> List<Ask>,
    private val show: (CatalogStatus) -> Unit,
    private val log: Logger,
) {
    private sealed interface Event {
        /** [result] is null if the step was stopped. */
        class Ended(val step: DueStep, val result: StepResult?) : Event
        class Progress(val step: DueStep, val progress: StepProgress) : Event
        class HoldChanged(val step: DueStep, val hold: Hold) : Event
        data object Asked : Event
    }

    private enum class Outcome { DONE, FAILED }

    private val events = Channel<Event>(Channel.UNLIMITED)
    private val login = DueStep(account, SyncStep.LOGIN_CHECK)

    /** A flow, because a reason that comes later can end a pause. */
    private val facts = MutableStateFlow(RoundFacts(account, firstLoad = false, reasons = emptySet(), retried = emptySet()))
    private var jobs: Map<DueStep, JobState> = emptyMap()
    private var wanted: List<WantedStep> = emptyList()
    private var guideFiles: Set<String>? = null

    /** Steps that are due, running or stopped, in the order of a load. */
    private var open: List<DueStep> = emptyList()
    private val running = mutableMapOf<DueStep, Job>()

    /** Those of [running] that wait for the end of playback before their next request. */
    private val aside = mutableSetOf<DueStep>()
    private val held = mutableMapOf<DueStep, Hold>()
    private val holdWatchers = mutableMapOf<DueStep, Job>()

    /** Public guides that a changed setting stopped. They start again only if the runner still wants them. */
    private val askedAgain = mutableSetOf<DueStep>()
    private val begun = mutableSetOf<DueStep>()
    private val outcomes = mutableMapOf<DueStep, Outcome>()

    private val progress = mutableMapOf<CatalogPart, StepProgress>()

    private var refusals = 0
    private var providerAllowed = true

    /** What the login check found, and the account that it belongs to. Null before. */
    private var loginFacts: AccountFacts? = null
    private var storedAccount: Account? = null

    /** The provider steps are left out, because other devices use the connections. */
    private var skipped = false

    /** True: no further step starts. Those in work end by themselves. */
    private var ending = false

    /** Tells the round that [newAsks] has something. */
    fun wake() {
        events.trySend(Event.Asked)
    }

    /** Returns false if a step failed or was skipped. */
    suspend fun run(): Boolean {
        if (parts.settings.get(SettingName.SETUP_FINISHED) != "1") {
            newAsks()
            log.debug("No sync round, because the setup is not finished")
            return true
        }
        facts.value = facts.value.copy(firstLoad = ListType.entries.any { parts.lists.listState(account, it).lastComplete == null })
        try {
            // Whoever asked may have given up in the meantime.
            if (!takeAsks()) return true
            coroutineScope {
                work()
                coroutineContext.cancelChildren()
            }
        } finally {
            withContext(NonCancellable) { finish() }
        }
        return isGood()
    }

    private fun isGood() = !skipped && Outcome.FAILED !in outcomes.values

    private suspend fun CoroutineScope.work() {
        while (true) {
            // A call that comes while the round ends belongs to the next one.
            if (!ending) takeAsks()
            plan()
            while (!ending) begin(nextReady() ?: break)
            publish()
            if (running.isEmpty() && (ending || held.isEmpty())) {
                // An ask that came while this turn was suspended still belongs to this round.
                if (ending || !takeAsks()) return
            } else {
                awaitChange()
            }
        }
    }

    /** The end of the round, also if it was cancelled. */
    private suspend fun finish() {
        readResults()
        show(StatusRules(jobs, wanted, guideFiles, parts.now()).status(null))
        if (begun.isEmpty()) {
            log.debug("Sync round for account {}: nothing is due", account.value)
        } else {
            log.info(
                "Sync round for account {} ended: {} steps done, {} failed, {} not finished. Entries read: {} channels, {} movies, {} series",
                account.value, outcomes.values.count { it == Outcome.DONE }, outcomes.values.count { it == Outcome.FAILED },
                begun.count { it !in outcomes }, progress[CatalogPart.CHANNELS]?.stored ?: 0, progress[CatalogPart.MOVIES]?.stored ?: 0, progress[CatalogPart.SERIES]?.stored ?: 0,
            )
        }
    }

    // What is asked for

    private fun takeAsks(): Boolean {
        val asks = newAsks()
        for (ask in asks) {
            log.debug("Sync round for account {}: asked by {}, retry of {}", account.value, ask.reason, ask.retry)
            ask.reason?.let { facts.value = facts.value.copy(reasons = facts.value.reasons + it) }
            ask.retry?.let { facts.value = facts.value.copy(retried = facts.value.retried + it) }
            if (ask.retry != null || ask.reason == SyncQueue.Reason.MANUAL) allowSecondTry()
            if (ask.reason == SyncQueue.Reason.SETTINGS_CHANGED) stopPublicGuide()
        }
        return asks.isNotEmpty()
    }

    /** The user asked during the round, so what failed before may run once more. */
    private fun allowSecondTry() {
        val failed = outcomes.filterValues { it == Outcome.FAILED }.keys
        begun -= failed
        outcomes -= failed
        providerAllowed = true
        refusals = 0
    }

    private fun stopPublicGuide() {
        for ((step, job) in running) {
            if (step.step != SyncStep.PUBLIC_GUIDE) continue
            askedAgain += step
            job.cancel(StepPausedException())
        }
    }

    // What is due

    private suspend fun readResults() {
        jobs = book.read(account)
        guideFiles = filesInUse(account)
    }

    private suspend fun plan() {
        readResults()
        checkOtherDevices()
        wanted = runners.flatMap { it.wanted(account) }.filter { runnerOf(it.step) != null }
        val due = wanted.filter(::isDue).map { it.step }.filter { (providerAllowed && !skipped) || it.step !in PROVIDER_STEPS }
        for (step in held.keys.toList()) {
            val stillDue = if (step == login) due.any { it.step in PROVIDER_STEPS } else step in due
            if (!stillDue) release(step)
        }
        open = (due + running.keys + held.keys).filter { it != login }.distinct().sortedBy { it.step }
    }

    private fun isDue(wanted: WantedStep): Boolean {
        val step = wanted.step
        val last = jobs[step]?.lastSuccess
        return when {
            outcomes[step] == Outcome.FAILED -> false
            wanted.everyHours == 0 -> true
            outcomes[step] == Outcome.DONE -> false
            partOf(step.step) in facts.value.retried || last == null -> true
            SyncQueue.Reason.MANUAL in facts.value.reasons && step.step in REFRESHED -> true
            else -> last + wanted.everyHours * SECONDS_PER_HOUR <= parts.now()
        }
    }

    /** The place of a step among those of its kind, for the log, which takes no text such as the key of a guide file. */
    private fun number(step: DueStep): Int = wanted.map { it.step }.filter { it.step == step.step }.indexOf(step) + 1

    private fun runnerOf(step: DueStep): StepRunner? = runners.firstOrNull { step.step in it.steps }

    /** The next step that may start now. It is the login check if that one must come first. */
    private fun nextReady(): DueStep? {
        val order = StepOrder(daily.listsTogether(facts.value), sorted = outcomes.any { (step, end) -> step.step == SyncStep.SORT_CHANNELS && end == Outcome.DONE })
        val next = order.next(open, running.keys, held.keys, aside)
        val needsLogin = next != null && next.step in PROVIDER_STEPS && login !in outcomes && runnerOf(login) != null
        return if (needsLogin) login else next
    }

    // Start, stop and end of a step

    private suspend fun CoroutineScope.begin(step: DueStep) {
        val runner = checkNotNull(runnerOf(step))
        if (waiting.mustPause(step, facts).firstOrNull() == true) return hold(step)
        if (begun.isEmpty()) {
            log.info("Sync round for account {} started: reason {}, first load {}", account.value, facts.value.reasons.firstOrNull(), facts.value.firstLoad)
        }
        if (begun.add(step) && !book.tried(step)) return ended(step, SyncProblem.STORAGE_FULL)
        log.debug("Step {} number {} starts", step.step, number(step))
        var result: StepResult? = null
        val job = launch {
            try {
                val answer = runner.run(step) { count -> events.trySend(Event.Progress(step, count)) }
                // A step that was told to stop may still answer, for example that its connection broke off.
                if (isActive || answer !is StepResult.Failed) result = answer
            } catch (stopped: CancellationException) {
                log.debug("Step {} number {} was cancelled, pause {}", step.step, number(step), stopped is StepPausedException)
            } catch (fault: Throwable) {
                // A runner never throws by contract. If it does, one lost step is better than an app that ends during playback.
                log.error("Step {} number {} broke", step.step, number(step), fault)
                result = StepResult.Failed(SyncProblem.BAD_FILE)
            }
        }
        running[step] = job
        val watcher = launch { if (waiting.mustPause(step, facts).firstOrNull { it } == true) job.cancel(StepPausedException()) }
        job.invokeOnCompletion {
            watcher.cancel()
            events.trySend(Event.Ended(step, result))
        }
    }

    private fun CoroutineScope.hold(step: DueStep) {
        log.debug("Step {} number {} waits to start again", step.step, number(step))
        held[step] = Hold.WAIT
        holdWatchers[step] = launch {
            waiting.hold(step, facts).first { hold ->
                events.trySend(Event.HoldChanged(step, hold))
                hold == Hold.GO
            }
        }
    }

    private fun release(step: DueStep) {
        held -= step
        holdWatchers.remove(step)?.cancel()
    }

    /** Waits for something that can let another step start. Until then only the status changes. */
    private suspend fun CoroutineScope.awaitChange() {
        while (true) {
            var event: Event? = events.receive()
            var planAgain = false
            // Everything that is there already counts for the next plan, so that the order of a load decides and not the order of the events.
            while (event != null) {
                if (handle(event)) planAgain = true
                event = events.tryReceive().getOrNull()
            }
            if (planAgain) return
            publish()
        }
    }

    /** True: another step may be able to start. */
    private suspend fun CoroutineScope.handle(event: Event): Boolean {
        when (event) {
            is Event.Asked -> return true
            is Event.Progress -> {
                // The categories have no count of their own and must not reset that of the list.
                partOf(event.step.step)?.takeIf { event.step.step !in CATEGORY_STEPS }?.let { progress[it] = event.progress }
                if (!event.progress.waitsForPlayback) aside -= event.step
                else return event.step in running && aside.add(event.step)
            }
            is Event.HoldChanged -> when {
                event.step !in held -> Unit
                event.hold == Hold.GO -> {
                    release(event.step)
                    return true
                }
                else -> held[event.step] = event.hold
            }
            is Event.Ended -> {
                running -= event.step
                aside -= event.step
                val stoppedBySetting = askedAgain.remove(event.step)
                val problem = (event.result as? StepResult.Failed)?.problem
                when {
                    event.result != null && problem !in STOPPED -> {
                        ended(event.step, problem)
                        (event.result as? StepResult.LoginRight)?.let {
                            loginFacts = it.facts
                            storedAccount = parts.accounts.account(account).first()
                        }
                    }
                    // While the round ends, a stopped step stays due for the next one.
                    !stoppedBySetting && !ending -> hold(event.step)
                }
                return true
            }
        }
        return false
    }

    private suspend fun ended(step: DueStep, answer: SyncProblem?) {
        val problem = book.ended(step, answer)
        open = open - step
        outcomes[step] = if (problem == null) Outcome.DONE else Outcome.FAILED
        if (problem == null) log.debug("Step {} number {} done", step.step, number(step))
        else log.info("Step {} number {} failed: {}", step.step, number(step), problem)
        if (step.step in PROVIDER_STEPS) judgeProvider(step, problem)
    }

    /** Decides after a provider step whether the round goes on. A guide that fails ends only the requests to the provider. */
    private fun judgeProvider(step: DueStep, problem: SyncProblem?) {
        refusals = if (problem == SyncProblem.REFUSED) refusals + 1 else 0
        val refuses = problem in PROVIDER_REFUSES || refusals >= Tunables.REFUSALS_END_ROUND
        when {
            refuses && step.step == SyncStep.PROVIDER_GUIDE -> providerAllowed = false
            refuses || (step == login && problem == SyncProblem.NO_ANSWER) -> {
                ending = true
                log.info("Sync round for account {} ends early: {} at {}", account.value, problem, step.step)
            }
        }
    }

    /** Asked before each choice, because a reason that comes later can allow the provider again. */
    private fun checkOtherDevices() {
        val before = skipped
        skipped = storedAccount?.let { account -> loginFacts?.let { !daily.providerStepsAllowed(facts.value, account, it) } } ?: false
        if (skipped && !before) log.info("Sync round for account {} skips the provider, because other devices use its connections", account.value)
    }

    private fun publish() {
        // The channels can be watched, so a repeated sorting does not take back their finished line.
        val shown = open.filterNot { it.step == SyncStep.SORT_CHANNELS && outcomes[it] == Outcome.DONE }
        val view = RoundView(
            open = if (login in running || login in held) shown + login else shown,
            running = running.keys,
            aside = aside,
            begun = begun,
            waitsForPlayback = Hold.WAIT_FOR_PLAYBACK in held.values,
            progress = progress,
        )
        show(StatusRules(jobs, wanted, guideFiles, parts.now()).status(view.takeIf { begun.isNotEmpty() || held.isNotEmpty() }))
    }
}
