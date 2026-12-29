package app.suprnova.core.sync

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.ListState
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.ListSummary
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.XcApi
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("sync")

private val CATEGORY_TYPES = mapOf(
    SyncStep.LIVE_CATEGORIES to ListType.LIVE,
    SyncStep.MOVIE_CATEGORIES to ListType.MOVIE,
    SyncStep.SERIES_CATEGORIES to ListType.SERIES,
)

private val LIST_TYPES = mapOf(SyncStep.CHANNELS to ListType.LIVE, SyncStep.MOVIES to ListType.MOVIE, SyncStep.SERIES to ListType.SERIES)

/** The reasons of a failed read of a whole list that lead to reading it by category (DEC-46). `EMPTY` has its own condition. */
private val COUNTED = setOf(SyncProblem.BROKEN_OFF, SyncProblem.REFUSED, SyncProblem.NOT_A_LIST, SyncProblem.EMPTY)

/** Answers that say no. The other ones of [NOT_BESIDE_OTHERS] can also come from a bad network. */
private val REFUSALS = setOf(SyncProblem.REFUSED, SyncProblem.TOO_MANY_REQUESTS, SyncProblem.WRONG_LOGIN)

/** Ends the read of a list as soon as the storage takes no more entries. */
private class StorageFullException : RuntimeException()

/**
 * Runs the login check, reads the category lists and reads the three lists into storage.
 *
 * Every request waits for its turn in [ProviderTurns], also a repeated one. Each step opens a permit and closes it, also when it
 * is cancelled. It gives the permit back while it waits for a turn, and when a whole list is downloaded, although its entries
 * are still being stored. A list is read whole. It is read category by
 * category if the whole list failed [Tunables.LIST_FAILURES] times or proved to be incomplete (DEC-46).
 *
 * The parts that don't exist when the graph creates this class come as functions.
 */
internal class ListSteps(
    private val connections: Connections,
    private val servers: Servers,
    private val api: () -> XcApi,
    private val catalog: () -> CatalogStore,
    private val accounts: () -> AccountStore,
    private val now: () -> Long,
    private val turns: StoreTurns = StoreTurns(),
) : StepRunner {
    private val providerTurns = ProviderTurns()

    override val steps: Set<SyncStep> = CATEGORY_TYPES.keys + LIST_TYPES.keys + SyncStep.LOGIN_CHECK

    override suspend fun wanted(account: AccountId): List<WantedStep> {
        val hours = Tunables.CATALOG_INTERVAL.inWholeHours.toInt()
        return (CATEGORY_TYPES.keys + LIST_TYPES.keys).map { WantedStep(DueStep(account, it), hours) }
    }

    override suspend fun run(step: DueStep, progress: (StepProgress) -> Unit): StepResult {
        val account = checkNotNull(step.account)
        val permit = connections.openForSync(account, onScreen = false) ?: return StepResult.Failed(SyncProblem.NOT_NOW)
        val report = Report(progress)
        return Line(account, permit, report::waits).use {
            val categoryType = CATEGORY_TYPES[step.step]
            when {
                step.step == SyncStep.LOGIN_CHECK -> checkLogin(it, account)
                categoryType != null -> readCategories(it, account, categoryType)
                step.step == SyncStep.CHANNELS -> providerTurns.channels(account) { readList(it, account, ListType.LIVE, report::counts) }
                else -> readList(it, account, LIST_TYPES.getValue(step.step), report::counts)
            }
        }
    }

    /** Puts together what the reader and the requests of a step report. */
    private class Report(private val progress: (StepProgress) -> Unit) {
        private var last = StepProgress(0)

        @Synchronized
        fun counts(counts: StepProgress) = show(counts.copy(waitsForPlayback = last.waitsForPlayback))

        @Synchronized
        fun waits(forPlayback: Boolean) {
            if (forPlayback != last.waitsForPlayback) show(last.copy(waitsForPlayback = forPlayback))
        }

        private fun show(next: StepProgress) {
            last = next
            progress(next)
        }
    }

    /**
     * The permit of a step. A step can give it back and get a new one for a later request.
     *
     * @param waits is told whether the step waits for the end of playback
     */
    private inner class Line(private val account: AccountId, private var permit: Permit, private val waits: (Boolean) -> Unit) : AutoCloseable {
        @Volatile
        private var givenBack = false

        /** Waits for a new permit if the last one was given back. Null: a channel plays, and [unlessPlaying] is true. */
        suspend fun permit(unlessPlaying: Boolean): Permit? {
            while (givenBack) {
                val next = connections.openForSync(account, onScreen = false)
                if (next == null) {
                    if (unlessPlaying && connections.playbackActive.value) return null
                    waiting {
                        combine(connections.playbackActive, connections.catalogFree(account)) { playing, free -> free || (unlessPlaying && playing) }.first { it }
                    }
                } else {
                    permit = next
                    givenBack = false
                }
            }
            return permit
        }

        /** Runs [work], which waits for a turn or a permit, and tells meanwhile whether a channel is the reason. */
        suspend fun <T> waiting(work: suspend () -> T): T = coroutineScope {
            val watcher = launch {
                combine(connections.playbackActive, connections.catalogFree(account)) { playing, free -> playing && !free }.collect { waits(it) }
            }
            try {
                work()
            } finally {
                watcher.cancel()
                waits(false)
            }
        }

        /** Waits until no channel plays, whether or not there is a permit. */
        suspend fun untilPlaybackEnds() {
            if (!connections.playbackActive.value) return
            waits(true)
            try {
                connections.playbackActive.first { !it }
            } finally {
                waits(false)
            }
        }

        /** Any thread may call it. */
        fun giveBack() {
            givenBack = true
            permit.close()
        }

        override fun close() {
            if (!givenBack) permit.close()
        }
    }

    /**
     * The tries of one request. If it failed beside another one, it may be sent again: beside another one of the load, as
     * [ProviderTurns] says; beside a channel, after the channel has ended; beside a screen, such as a poster, while the
     * screens may not ask. Only this request waits. The other lists go on until they are refused themselves.
     *
     * If the provider refused it and takes it alone, catalog requests count towards the connections of the account from then
     * on, as after [Connections.pauseCatalog] for a channel, and the permits keep them apart.
     */
    private inner class Tries(private val line: Line, private val account: AccountId, private val type: ListType) {
        private val turn = providerTurns.Turn(account, type)
        private var wasRefused = false
        private var afterPlayback = false
        private var withoutScreens = false

        /** The limit of the account is 1 for this request. That closes the permits of the screens. Never while a channel plays. */
        private var limited = false

        suspend fun <T> use(work: suspend (Tries) -> T): T = try {
            work(this)
        } finally {
            turn.close()
            endLimit()
        }

        suspend fun permit(): Permit {
            while (true) {
                if (afterPlayback) {
                    providerTurns.letOthersPass(account, type, line::untilPlaybackEnds)
                    afterPlayback = false
                }
                turn.take(onWait = line::giveBack, waiting = { line.waiting(it) })
                // With another list in work the limit would end it. If this request is refused again, it gets its turn alone.
                if (withoutScreens && !limited && turn.isAlone && !connections.playbackActive.value) {
                    limited = true
                    connections.setLimit(account, 1, catalogCounts = true)
                }
                line.permit(unlessPlaying = limited)?.let { return it }
                // A channel started, and the limit must not hold up the other lists as long as it plays.
                turn.close()
                endLimit()
                afterPlayback = true
            }
        }

        /** The answer has arrived completely, so the next request may start. Any thread may call it. */
        fun arrived() {
            line.giveBack()
            turn.close()
        }

        /** True: the request may be sent again with the next [permit]. */
        suspend fun mayTryAgain(permit: Permit, problem: SyncProblem): Boolean {
            val again = turn.failedBesideAnother(problem) || failedBesideScreen(permit, problem)
            if (!again) return false
            if (problem in REFUSALS) wasRefused = true
            endLimit()
            return true
        }

        private suspend fun failedBesideScreen(permit: Permit, problem: SyncProblem): Boolean {
            if (problem !in NOT_BESIDE_OTHERS || !permit.wasBesideOthers || !permit.isOpen) return false
            if (connections.playbackActive.value) afterPlayback = true else withoutScreens = true
            log.info("A request for {} of account {} failed beside a {}: {}. It is sent again later", type, account.value, if (afterPlayback) "channel" else "screen", problem)
            line.giveBack()
            turn.close()
            // With one connection the refused requests would meet each other after playback, and none could show that it is taken alone.
            if (afterPlayback && problem in REFUSALS && accounts().account(account).first()?.maxConnections == 1) providerTurns.oneAtATime(account)
            return true
        }

        suspend fun succeeded() {
            if (!wasRefused || turn.beside) return
            val stored = accounts().account(account).first()?.takeIf { !it.catalogCounts } ?: return
            log.info("Catalog requests count towards the connections of account {}", account.value)
            limited = false
            connections.setLimit(account, stored.maxConnections, catalogCounts = true)
            withContext(NonCancellable) { accounts().saveCatalogCounts(account, true) }
        }

        /** Back to the stored limit. Playback may have found out in the meantime that requests count. */
        private suspend fun endLimit() {
            if (!limited) return
            limited = false
            withContext(NonCancellable) {
                accounts().account(account).first()?.let { connections.setLimit(account, it.maxConnections, it.catalogCounts) }
            }
        }
    }

    /** Runs [work] when the list of [type] may write. */
    private suspend fun <T> store(type: ListType, work: suspend () -> T): T =
        if (type == ListType.LIVE) turns.forChannels(work) else turns.forOthers(work)

    /** Saves the status of the account and, after a right login, its facts and connection limit. */
    private suspend fun checkLogin(line: Line, account: AccountId): StepResult {
        val check = Tries(line, account, ListType.LIVE).use { tries ->
            var answer: LoginCheck
            do {
                val permit = tries.permit()
                answer = servers.check(permit, account, Servers.From.FIRST)
            } while (answer !is LoginCheck.Right && tries.mayTryAgain(permit, problemOf(answer)))
            if (answer is LoginCheck.Right) tries.succeeded()
            answer
        }
        if (check !is LoginCheck.Right) {
            val status = when (check) {
                is LoginCheck.Expired -> AccountStatus.EXPIRED
                LoginCheck.WrongLogin -> AccountStatus.LOGIN_REFUSED
                else -> null
            }
            if (status != null) accounts().saveFacts(account, status, null)
            return StepResult.Failed(problemOf(check))
        }
        if (accounts().saveFacts(account, AccountStatus.ACTIVE, check.facts) is Written.StorageFull) {
            return StepResult.Failed(SyncProblem.STORAGE_FULL)
        }
        val catalogCounts = accounts().account(account).first()?.catalogCounts ?: false
        connections.setLimit(account, check.facts.maxConnections, catalogCounts)
        return StepResult.LoginRight(check.facts)
    }

    private suspend fun readCategories(line: Line, account: AccountId, type: ListType): StepResult =
        when (val read = atWorkingAddress(line, account, type) { permit, _ -> api().categories(permit, account, type) }) {
            is ListResult.Failed -> StepResult.Failed(read.problem)
            is ListResult.Complete -> resultOf(catalog().saveCategories(account, type, read.value))
        }

    private suspend fun readList(line: Line, account: AccountId, type: ListType, progress: (StepProgress) -> Unit): StepResult {
        val state = catalog().listState(account, type)
        val byCategorySince = state.byCategorySince
        val wholeDue = byCategorySince == null || now() - byCategorySince >= Tunables.WHOLE_LIST_AGAIN.inWholeSeconds
        return try {
            // Without categories there is nothing to read one by one.
            val categories = if (wholeDue) emptyList() else catalog().categories(account, type).map { it.providerId }
            if (categories.isEmpty()) {
                readWhole(line, account, type, progress)
            } else {
                readByCategory(line, account, type, categories, progress)
            }
        } catch (full: StorageFullException) {
            StepResult.Failed(SyncProblem.STORAGE_FULL)
        }
    }

    /** Reads the whole list and checks it against one category before entries may leave. */
    private suspend fun readWhole(line: Line, account: AccountId, type: ListType, progress: (StepProgress) -> Unit): StepResult {
        try {
            val whole = when (val read = downloadList(line, account, type, progress)) {
                is ListResult.Failed -> return failedWhole(account, type, read.problem)
                is ListResult.Complete -> read.value
            }
            if (whole.delivered == 0 && (catalog().counts(account)[type] ?: 0) > 0) return failedWhole(account, type, SyncProblem.EMPTY)

            val check = catalog().categoryToCheck(account, type, whole.ids)
            if (check != null) {
                val part = when (val read = readEntries(line, account, type, check)) {
                    is ListResult.Failed -> return failedWhole(account, type, read.problem)
                    is ListResult.Complete -> read.value
                }
                if (part.ids.any { whole.ids.binarySearch(it) < 0 }) {
                    log.info("List {} of account {} is incomplete as a whole and is read by category", type, account.value)
                    val state = catalog().listState(account, type)
                    val failed = state.copy(byCategorySince = now(), failuresInARow = state.failuresInARow + 1)
                    if (catalog().saveListState(account, type, failed) is Written.StorageFull) return StepResult.Failed(SyncProblem.STORAGE_FULL)
                    val categories = catalog().categories(account, type).map { it.providerId }
                    return readByCategory(line, account, type, categories, progress)
                }
            }
            return store(type) {
                if (!whole.hadUnreadableId && catalog().finishRead(account, type, null, whole.ids) is Written.StorageFull) {
                    StepResult.Failed(SyncProblem.STORAGE_FULL)
                } else {
                    completed(account, type) {
                        it.copy(byCategorySince = null, failuresInARow = 0, firstReadChecked = it.firstReadChecked || check != null)
                    }
                }
            }
        } catch (stopped: CancellationException) {
            // A pause is no fault of the list. Any other cancel is the time limit of WorkManager, and by category gets further.
            if (stopped !is StepPausedException) withContext(NonCancellable) { countFailure(account, type) }
            throw stopped
        }
    }

    /**
     * Reads one category after another. Each finished one counts at once. A refused category is passed over, until
     * [Tunables.REFUSALS_END_ROUND] in a row are refused. Every other fault ends the step.
     */
    private suspend fun readByCategory(
        line: Line, account: AccountId, type: ListType, categories: List<String>, progress: (StepProgress) -> Unit,
    ): StepResult {
        log.debug("List {} of account {} is read in {} categories", type, account.value, categories.size)
        var stored = 0
        var refusedInARow = 0
        var refused = false
        for (category in categories) {
            var inCategory = 0
            val read = readEntries(line, account, type, category) {
                inCategory = it
                progress(StepProgress(stored + it))
            }
            stored += inCategory
            when (read) {
                is ListResult.Complete -> {
                    refusedInARow = 0
                    val summary = read.value
                    if (!summary.hadUnreadableId && catalog().finishRead(account, type, category, summary.ids) is Written.StorageFull) {
                        return StepResult.Failed(SyncProblem.STORAGE_FULL)
                    }
                }
                is ListResult.Failed -> {
                    if (read.problem != SyncProblem.REFUSED || ++refusedInARow >= Tunables.REFUSALS_END_ROUND) {
                        return StepResult.Failed(read.problem)
                    }
                    refused = true
                }
            }
        }
        return if (refused) StepResult.Failed(SyncProblem.REFUSED) else completed(account, type) { it }
    }

    /** Downloads the whole list and saves its entries meanwhile. The next request may start as soon as it is downloaded. */
    private suspend fun downloadList(line: Line, account: AccountId, type: ListType, progress: (StepProgress) -> Unit): ListResult<ListSummary> =
        atWorkingAddress(line, account, type) { permit, downloaded ->
            var counts = StepProgress(0)
            val lock = Any()
            // Both sides report, and the last report has to be the newest.
            fun change(change: (StepProgress) -> StepProgress) = synchronized(lock) {
                counts = change(counts)
                progress(counts)
            }
            // From the end of the download on, the channels have everything to be stored at once.
            var turn: AutoCloseable? = null
            try {
                api().readList(
                    permit, account, type, category = null,
                    onFound = { found, complete ->
                        change { it.copy(found = found, total = found.takeIf { complete }) }
                        if (complete) {
                            if (type == ListType.LIVE) turn = turns.reserveForChannels()
                            downloaded()
                        }
                    },
                    onBatch = { batch ->
                        save(account, type, batch)
                        change { it.copy(stored = it.stored + batch.size) }
                    },
                )
            } finally {
                turn?.close()
            }
        }

    /** Reads one category. Its entries are saved batch by batch, and [progress] gets the number read so far. */
    private suspend fun readEntries(
        line: Line, account: AccountId, type: ListType, category: String, progress: (Int) -> Unit = {},
    ): ListResult<ListSummary> = atWorkingAddress(line, account, type) { permit, _ ->
        var stored = 0
        api().readList(permit, account, type, category) { batch ->
            save(account, type, batch)
            stored += batch.size
            progress(stored)
        }
    }

    private suspend fun save(account: AccountId, type: ListType, batch: List<ProviderEntry>) = store(type) {
        if (catalog().saveEntries(account, type, batch) is Written.StorageFull) throw StorageFullException()
    }

    /**
     * Sends [request] to the server address in use. After a failure it asks [Servers.ready] again, which runs the login
     * check if the address is in doubt, and repeats the request at another address that works. Each address is tried once,
     * and once more if the request failed beside another one.
     *
     * @param request may call the function that it gets when the answer has arrived completely
     */
    private suspend fun <T> atWorkingAddress(
        line: Line, account: AccountId, type: ListType, request: suspend (Permit, arrived: () -> Unit) -> ListResult<T>,
    ): ListResult<T> = Tries(line, account, type).use { atWorkingAddress(it, account, request) }

    private suspend fun <T> atWorkingAddress(
        tries: Tries, account: AccountId, request: suspend (Permit, arrived: () -> Unit) -> ListResult<T>,
    ): ListResult<T> {
        var address = servers.inUse(account)
        val asked = mutableSetOf<ServerNumber>()
        var failed: ListResult<T>? = null
        while (true) {
            val permit = tries.permit()
            when (val ready = servers.ready(permit, account, address)) {
                is Ready.Stop -> {
                    val problem = problemOf(ready.cause)
                    if (tries.mayTryAgain(permit, problem)) continue
                    return ListResult.Failed(problem)
                }
                is Ready.Go -> if (failed != null) return failed
                is Ready.Other -> address = ready.address
            }
            if (!asked.add(address.number)) return checkNotNull(failed)
            val result = request(permit, tries::arrived)
            // A request that was cancelled may answer with a failure of its own.
            currentCoroutineContext().ensureActive()
            when {
                result !is ListResult.Failed -> {
                    tries.succeeded()
                    return result
                }
                tries.mayTryAgain(permit, result.problem) -> asked -= address.number
                else -> failed = result
            }
        }
    }

    /** Saves that the list was read completely. [change] sets what else that read proved. */
    private suspend fun completed(account: AccountId, type: ListType, change: (ListState) -> ListState): StepResult {
        // Read again, because finishRead may have changed the state.
        val state = change(catalog().listState(account, type))
        return resultOf(catalog().saveListState(account, type, state.copy(lastComplete = now())))
    }

    private suspend fun failedWhole(account: AccountId, type: ListType, problem: SyncProblem): StepResult {
        val saved = if (problem in COUNTED) countFailure(account, type) else null
        // A count that is not saved would let the same whole list be read again and again.
        return StepResult.Failed(if (saved is Written.StorageFull) SyncProblem.STORAGE_FULL else problem)
    }

    /** After too many failures, or if the one new try of the whole list failed, the list is read by category. */
    private suspend fun countFailure(account: AccountId, type: ListType): Written<Unit> {
        val state = catalog().listState(account, type)
        val failures = state.failuresInARow + 1
        val byCategory = state.byCategorySince != null || failures >= Tunables.LIST_FAILURES
        log.info("Reading list {} of account {} as a whole failed {} times, by category now {}", type, account.value, failures, byCategory)
        return catalog().saveListState(account, type, state.copy(failuresInARow = failures, byCategorySince = if (byCategory) now() else null))
    }

    private fun resultOf(written: Written<*>) =
        if (written is Written.Ok) StepResult.Done else StepResult.Failed(SyncProblem.STORAGE_FULL)

    private fun problemOf(check: LoginCheck) = when (check) {
        LoginCheck.WrongLogin -> SyncProblem.WRONG_LOGIN
        is LoginCheck.Expired -> SyncProblem.EXPIRED
        LoginCheck.TooManyRequests -> SyncProblem.TOO_MANY_REQUESTS
        LoginCheck.NotNow -> SyncProblem.INTERRUPTED
        LoginCheck.LoginUnreadable -> SyncProblem.LOGIN_UNREADABLE
        LoginCheck.NoAnswer, is LoginCheck.OtherCode, is LoginCheck.Right -> SyncProblem.NO_ANSWER
    }
}
