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
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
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

/** Ends the read of a list as soon as the storage takes no more entries. */
private class StorageFullException : RuntimeException()

/**
 * Runs the login check, reads the category lists and reads the three lists into storage.
 *
 * Each step opens one permit and closes it, also when it is cancelled. A list is read whole. It is read category by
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
) : StepRunner {

    override val steps: Set<SyncStep> = CATEGORY_TYPES.keys + LIST_TYPES.keys + SyncStep.LOGIN_CHECK

    override suspend fun wanted(account: AccountId): List<WantedStep> {
        val hours = Tunables.CATALOG_INTERVAL.inWholeHours.toInt()
        return (CATEGORY_TYPES.keys + LIST_TYPES.keys).map { WantedStep(DueStep(account, it), hours) }
    }

    override suspend fun run(step: DueStep, progress: (Int) -> Unit): StepResult {
        val account = checkNotNull(step.account)
        val permit = connections.openForSync(account, onScreen = false) ?: return StepResult.Failed(SyncProblem.NOT_NOW)
        return permit.use {
            val categoryType = CATEGORY_TYPES[step.step]
            when {
                step.step == SyncStep.LOGIN_CHECK -> checkLogin(it, account)
                categoryType != null -> readCategories(it, account, categoryType)
                else -> readList(it, account, LIST_TYPES.getValue(step.step), progress)
            }
        }
    }

    /** Saves the status of the account and, after a right login, its facts and connection limit. */
    private suspend fun checkLogin(permit: Permit, account: AccountId): StepResult {
        val check = servers.check(permit, account, Servers.From.FIRST)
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

    private suspend fun readCategories(permit: Permit, account: AccountId, type: ListType): StepResult =
        when (val read = atWorkingAddress(permit, account) { api().categories(permit, account, type) }) {
            is ListResult.Failed -> StepResult.Failed(read.problem)
            is ListResult.Complete -> resultOf(catalog().saveCategories(account, type, read.value))
        }

    private suspend fun readList(permit: Permit, account: AccountId, type: ListType, progress: (Int) -> Unit): StepResult {
        val state = catalog().listState(account, type)
        val byCategorySince = state.byCategorySince
        val wholeDue = byCategorySince == null || now() - byCategorySince >= Tunables.WHOLE_LIST_AGAIN.inWholeSeconds
        return try {
            // Without categories there is nothing to read one by one.
            val categories = if (wholeDue) emptyList() else catalog().categories(account, type).map { it.providerId }
            if (categories.isEmpty()) {
                readWhole(permit, account, type, progress)
            } else {
                readByCategory(permit, account, type, categories, progress)
            }
        } catch (full: StorageFullException) {
            StepResult.Failed(SyncProblem.STORAGE_FULL)
        }
    }

    /** Reads the whole list and checks it against one category before entries may leave. */
    private suspend fun readWhole(permit: Permit, account: AccountId, type: ListType, progress: (Int) -> Unit): StepResult {
        try {
            val whole = when (val read = readEntries(permit, account, type, category = null, progress)) {
                is ListResult.Failed -> return failedWhole(account, type, read.problem)
                is ListResult.Complete -> read.value
            }
            if (whole.delivered == 0 && (catalog().counts(account)[type] ?: 0) > 0) return failedWhole(account, type, SyncProblem.EMPTY)

            val check = catalog().categoryToCheck(account, type, whole.ids)
            if (check != null) {
                val part = when (val read = readEntries(permit, account, type, check)) {
                    is ListResult.Failed -> return failedWhole(account, type, read.problem)
                    is ListResult.Complete -> read.value
                }
                if (part.ids.any { whole.ids.binarySearch(it) < 0 }) {
                    log.info("List {} of account {} is incomplete as a whole and is read by category", type, account.value)
                    val state = catalog().listState(account, type)
                    val failed = state.copy(byCategorySince = now(), failuresInARow = state.failuresInARow + 1)
                    if (catalog().saveListState(account, type, failed) is Written.StorageFull) return StepResult.Failed(SyncProblem.STORAGE_FULL)
                    val categories = catalog().categories(account, type).map { it.providerId }
                    return readByCategory(permit, account, type, categories, progress)
                }
            }
            if (!whole.hadUnreadableId && catalog().finishRead(account, type, null, whole.ids) is Written.StorageFull) {
                return StepResult.Failed(SyncProblem.STORAGE_FULL)
            }
            return completed(account, type) {
                it.copy(byCategorySince = null, failuresInARow = 0, firstReadChecked = it.firstReadChecked || check != null)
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
        permit: Permit, account: AccountId, type: ListType, categories: List<String>, progress: (Int) -> Unit,
    ): StepResult {
        log.debug("List {} of account {} is read in {} categories", type, account.value, categories.size)
        var stored = 0
        var refusedInARow = 0
        var refused = false
        for (category in categories) {
            var inCategory = 0
            val read = readEntries(permit, account, type, category) {
                inCategory = it
                progress(stored + it)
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

    /** One request for entries. They are saved batch by batch, and [progress] gets the number read so far. */
    private suspend fun readEntries(
        permit: Permit, account: AccountId, type: ListType, category: String?, progress: (Int) -> Unit = {},
    ): ListResult<ListSummary> = atWorkingAddress(permit, account) {
        var stored = 0
        val onBatch: suspend (List<ProviderEntry>) -> Unit = { batch ->
            if (catalog().saveEntries(account, type, batch) is Written.StorageFull) throw StorageFullException()
            stored += batch.size
            progress(stored)
        }
        api().readList(permit, account, type, category, onBatch)
    }

    /**
     * Sends [request] to the server address in use. After a failure it asks [Servers.ready] again, which runs the login
     * check if the address is in doubt, and repeats the request at another address that works. Each address is tried once.
     */
    private suspend fun <T> atWorkingAddress(permit: Permit, account: AccountId, request: suspend () -> ListResult<T>): ListResult<T> {
        var address = servers.inUse(account)
        val asked = mutableSetOf<ServerNumber>()
        var failed: ListResult<T>? = null
        while (true) {
            when (val ready = servers.ready(permit, account, address)) {
                is Ready.Stop -> return ListResult.Failed(problemOf(ready.cause))
                is Ready.Go -> if (failed != null) return failed
                is Ready.Other -> address = ready.address
            }
            if (!asked.add(address.number)) return checkNotNull(failed)
            val result = request()
            // A request that was cancelled may answer with a failure of its own.
            currentCoroutineContext().ensureActive()
            if (result is ListResult.Complete) return result
            failed = result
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
