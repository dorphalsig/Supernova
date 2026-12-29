package app.suprnova.core.sync

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeCatalogStore
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakePermit
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.parts.FakeXcApi
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.ListState
import app.suprnova.core.storage.SaveCount
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.ListSummary
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.XcApi
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private val ID = AccountId(1)
private const val NOW = 10_000_000L

/** Does each list reach storage, also when the provider sends broken lists? */
class ListStepsTest {
    private val provider = Provider()
    private val storage = Storage()
    private val addresses = Addresses()
    private val permit = FakePermit()
    private val connections = FakeConnections().apply { calls.set("openForSync", permit) }
    private val accounts = FakeAccountStore()
    private val steps = ListSteps(connections, addresses, { provider }, { storage }, { accounts }, { NOW })

    private suspend fun run(step: SyncStep, progress: (StepProgress) -> Unit = {}) = steps.run(DueStep(ID, step), progress)

    private fun closed() = permit.calls.made.count { it.first == "close" }

    // What is wanted

    @Test
    fun theLoginCheckIsNeverWanted() = runTest {
        val wanted = steps.wanted(ID)
        assertEquals(
            setOf(SyncStep.LIVE_CATEGORIES, SyncStep.MOVIE_CATEGORIES, SyncStep.SERIES_CATEGORIES, SyncStep.CHANNELS, SyncStep.MOVIES, SyncStep.SERIES),
            wanted.map { it.step.step }.toSet(),
        )
        assertTrue(wanted.all { it.everyHours == 24 && it.step.account == ID })
        assertTrue(SyncStep.LOGIN_CHECK in steps.steps)
    }

    // Login check and categories

    @Test
    fun aRightLoginSetsTheLimitAndCarriesTheConnectionsInUse() = runTest {
        val facts = AccountFacts(null, maxConnections = 3, activeConnections = 2, allowsTs = true, allowsHls = true)
        addresses.check = LoginCheck.Right(ServerNumber(1), facts)
        accounts.calls.set("saveFacts", Written.Ok(Unit))
        accounts.calls.set("account", flowOf(Account(ID, "a", 0, AccountStatus.ACTIVE, null, 1, true, true, true, null, emptyList())))

        assertEquals(StepResult.LoginRight(facts), run(SyncStep.LOGIN_CHECK))

        assertEquals("setLimit" to listOf<Any?>(ID, 3, true), connections.calls.made.last())
        assertEquals(Servers.From.FIRST, addresses.from)
        assertEquals(1, closed())
    }

    @Test
    fun aRefusedLoginIsSavedAsTheStatusOfTheAccount() = runTest {
        accounts.calls.set("saveFacts", Written.Ok(Unit))
        val cases = listOf(
            LoginCheck.WrongLogin to (AccountStatus.LOGIN_REFUSED to SyncProblem.WRONG_LOGIN),
            LoginCheck.Expired(null) to (AccountStatus.EXPIRED to SyncProblem.EXPIRED),
        )
        for ((check, expected) in cases) {
            addresses.check = check
            assertEquals(StepResult.Failed(expected.second), run(SyncStep.LOGIN_CHECK))
            assertEquals("saveFacts" to listOf<Any?>(ID, expected.first, null), accounts.calls.made.last())
        }
        addresses.check = LoginCheck.NoAnswer
        assertEquals(StepResult.Failed(SyncProblem.NO_ANSWER), run(SyncStep.LOGIN_CHECK))
        assertEquals(2, accounts.calls.made.size)
    }

    @Test
    fun withoutAPermitNothingIsAsked() = runTest {
        connections.calls.set("openForSync", null)
        assertEquals(StepResult.Failed(SyncProblem.NOT_NOW), run(SyncStep.CHANNELS))
        assertTrue(provider.requests.isEmpty())
    }

    @Test
    fun categoriesAreSaved() = runTest {
        assertEquals(StepResult.Done, run(SyncStep.MOVIE_CATEGORIES))
        assertEquals(ListType.MOVIE to listOf("10", "20"), storage.savedCategories)
        assertEquals(1, closed())
    }

    // The numbered rules of "Reading one list"

    @Test
    fun rule1EachBatchIsSavedAndCounted() = runTest {
        provider.whole = { Read(listOf(1, 2), listOf(3)) }
        val counts = mutableListOf<StepProgress>()
        assertEquals(StepResult.Done, run(SyncStep.CHANNELS) { counts += it })
        assertEquals(listOf(listOf(1L, 2L), listOf(3L)), storage.batches)
        assertEquals(listOf(0, 2, 3).map { StepProgress(it, found = 3, total = 3) }, counts)
    }

    @Test
    fun rule2OneCategoryChecksTheWholeListAndItsFailureDeletesNothing() = runTest {
        storage.check = "10"
        provider.categories["10"] = { Fail(SyncProblem.BROKEN_OFF) }

        assertEquals(StepResult.Failed(SyncProblem.BROKEN_OFF), run(SyncStep.CHANNELS))

        assertTrue(storage.finished.isEmpty())
        assertEquals(1, storage.state.failuresInARow)
        assertNull(storage.state.lastComplete)
    }

    @Test
    fun rule3ACheckedWholeListCountsForEveryCategory() = runTest {
        storage.check = "10"
        provider.categories["10"] = { Read(listOf(2)) }
        storage.state = storage.state.copy(failuresInARow = 1)

        assertEquals(StepResult.Done, run(SyncStep.CHANNELS))

        assertEquals(listOf<String?>(null), storage.finished)
        assertEquals(ListState(null, 0, true, NOW, null), storage.state)
        assertEquals("one permit for the download, one for the check", 2, closed())
    }

    @Test
    fun rule4AnUnknownIdInTheCheckSwitchesToReadingByCategory() = runTest {
        storage.check = "10"
        provider.categories["10"] = { Read(listOf(99)) }
        provider.categories["20"] = { Read(listOf(2)) }

        assertEquals(StepResult.Done, run(SyncStep.CHANNELS))

        assertEquals(listOf(null, "10", "10", "20"), provider.requests)
        assertEquals(listOf<String?>("10", "20"), storage.finished)
        assertEquals(NOW, storage.state.byCategorySince)
        assertEquals(NOW, storage.state.lastComplete)
    }

    @Test
    fun rule4TwoFailuresSwitchToCategoriesAndTheWholeListComesBack() = runTest {
        provider.whole = { Fail(SyncProblem.BROKEN_OFF) }
        run(SyncStep.CHANNELS)
        assertNull(storage.state.byCategorySince)
        run(SyncStep.CHANNELS)
        assertEquals(NOW, storage.state.byCategorySince)

        provider.requests.clear()
        assertEquals(StepResult.Done, run(SyncStep.CHANNELS))
        assertEquals(listOf<String?>("10", "20"), provider.requests)

        // After WHOLE_LIST_AGAIN one try. It fails, so the categories follow again.
        val long = NOW - Tunables.WHOLE_LIST_AGAIN.inWholeSeconds
        storage.state = storage.state.copy(byCategorySince = long, failuresInARow = 0)
        run(SyncStep.CHANNELS)
        assertEquals(NOW, storage.state.byCategorySince)

        storage.state = storage.state.copy(byCategorySince = long)
        provider.whole = { Read(listOf(1)) }
        provider.requests.clear()
        assertEquals(StepResult.Done, run(SyncStep.CHANNELS))
        assertEquals(listOf<String?>(null), provider.requests)
        assertNull(storage.state.byCategorySince)
        assertEquals(0, storage.state.failuresInARow)
    }

    @Test
    fun rule5OnlyFaultsOfTheListCount() = runTest {
        val counted = setOf(SyncProblem.BROKEN_OFF, SyncProblem.REFUSED, SyncProblem.NOT_A_LIST)
        val others = setOf(SyncProblem.NO_ANSWER, SyncProblem.TOO_MANY_REQUESTS, SyncProblem.INTERRUPTED)
        for (problem in counted + others) {
            storage.state = EMPTY_STATE
            provider.whole = { Fail(problem) }
            assertEquals(StepResult.Failed(problem), run(SyncStep.CHANNELS))
            assertEquals("$problem", if (problem in counted) 1 else 0, storage.state.failuresInARow)
        }
    }

    @Test
    fun rule5AnEmptyAnswerCountsOnlyIfEntriesAreStored() = runTest {
        provider.whole = { Read() }
        storage.stored = 5
        assertEquals(StepResult.Failed(SyncProblem.EMPTY), run(SyncStep.MOVIES))
        assertEquals(1, storage.state.failuresInARow)
        assertTrue(storage.finished.isEmpty())

        storage.stored = 0
        storage.state = EMPTY_STATE
        assertEquals(StepResult.Done, run(SyncStep.MOVIES))
        assertEquals(NOW, storage.state.lastComplete)
    }

    @Test
    fun rule5TheTimeLimitCountsAndAPauseDoesNot() = runTest {
        provider.whole = { Hang }
        cancelRunning(StepPausedException())
        assertEquals(0, storage.state.failuresInARow)
        assertEquals(1, closed())

        cancelRunning(CancellationException())
        assertEquals(1, storage.state.failuresInARow)
        assertEquals(2, closed())
    }

    private fun TestScope.cancelRunning(cause: CancellationException) {
        val job = launch { run(SyncStep.CHANNELS) }
        runCurrent()
        job.cancel(cause)
        runCurrent()
    }

    @Test
    fun rule6AnUnreadableIdDeletesNothing() = runTest {
        provider.whole = { Read(listOf(1), unreadable = true) }
        assertEquals(StepResult.Done, run(SyncStep.SERIES))
        assertTrue(storage.finished.isEmpty())
        assertEquals(NOW, storage.state.lastComplete)
    }

    // By category, addresses and storage

    @Test
    fun refusedCategoriesArePassedOverUntilThreeInARow() = runTest {
        storage.state = storage.state.copy(byCategorySince = NOW)
        storage.categoryIds = listOf("1", "2", "3", "4", "5")
        provider.categories["1"] = { Fail(SyncProblem.REFUSED) }

        assertEquals(StepResult.Failed(SyncProblem.REFUSED), run(SyncStep.CHANNELS))
        assertEquals(listOf<String?>("2", "3", "4", "5"), storage.finished)
        assertNull(storage.state.lastComplete)

        for (id in storage.categoryIds) provider.categories[id] = { Fail(SyncProblem.REFUSED) }
        provider.requests.clear()
        run(SyncStep.CHANNELS)
        assertEquals(listOf<String?>("1", "2", "3"), provider.requests)
    }

    @Test
    fun aFailedRequestIsRepeatedAtAnotherAddress() = runTest {
        addresses.afterFailure = { Ready.Other(ServerAddress(ServerNumber(2), "http://two.example")) }
        var tries = 0
        provider.whole = { if (tries++ == 0) Fail(SyncProblem.NO_ANSWER) else Read(listOf(1)) }

        assertEquals(StepResult.Done, run(SyncStep.CHANNELS))
        assertEquals(2, tries)
    }

    @Test
    fun aLoginCheckThatStopsTheSearchNamesTheCause() = runTest {
        addresses.afterFailure = { Ready.Stop(LoginCheck.WrongLogin) }
        provider.whole = { Fail(SyncProblem.NOT_A_LIST) }
        assertEquals(StepResult.Failed(SyncProblem.WRONG_LOGIN), run(SyncStep.CHANNELS))
    }

    @Test
    fun aFullStorageEndsTheRead() = runTest {
        storage.full = true
        assertEquals(StepResult.Failed(SyncProblem.STORAGE_FULL), run(SyncStep.CHANNELS))
        assertTrue(storage.finished.isEmpty())
        assertNull(storage.state.lastComplete)
        assertEquals(1, closed())
    }

    @Test
    fun aFailureThatCannotBeCountedReportsTheFullStorage() = runTest {
        storage.stateFull = true
        provider.whole = { Fail(SyncProblem.BROKEN_OFF) }
        assertEquals(StepResult.Failed(SyncProblem.STORAGE_FULL), run(SyncStep.CHANNELS))
    }
}

/** Does a load bring everything from a provider that takes only one request at a time? */
class OneRequestAtATimeTest {
    private fun load(problem: SyncProblem, byCategory: Boolean) = repeat(100) { seed ->
        runTest {
            val provider = OneAtATime(problem, Random(seed))
            val storage = Storage().apply {
                check = "10"
                if (byCategory) state = state.copy(byCategorySince = NOW)
            }
            val connections = FakeConnections().apply {
                calls.set("openForSync", FakePermit())
                calls.set("playbackActive", MutableStateFlow(false))
                calls.set("catalogFree", flowOf(true))
            }
            val accounts = FakeAccountStore()
            accounts.calls.set("account", flowOf(Account(ID, "", 0, AccountStatus.ACTIVE, null, 1, true, true, false, null, emptyList())))
            accounts.calls.set("saveCatalogCounts", Written.Ok(Unit))
            val steps = ListSteps(connections, provider, { provider }, { storage }, { accounts }, { NOW })
            val ends = listOf(SyncStep.CHANNELS, SyncStep.MOVIES, SyncStep.SERIES).map { async { steps.run(DueStep(ID, it)) {} } }.awaitAll()

            assertEquals("$problem, seed $seed", List(3) { StepResult.Done }, ends)
            assertTrue("$problem, seed $seed: nothing was refused", provider.refusedOnce)
            assertEquals("$problem, seed $seed: requests beside another one after a refusal", 0, provider.besideAfterRefusal)
        }
    }

    @Test fun code403() = listOf(false, true).forEach { load(SyncProblem.REFUSED, it) }

    @Test fun code429() = listOf(false, true).forEach { load(SyncProblem.TOO_MANY_REQUESTS, it) }

    @Test fun aConnectionThatEndsWithoutAnAnswer() = listOf(false, true).forEach { load(SyncProblem.NO_ANSWER, it) }

    @Test fun anAnswerThatBreaksOff() = listOf(false, true).forEach { load(SyncProblem.BROKEN_OFF, it) }
}

/** Answers a request beside another one with [problem], also a login check. After a refusal the address is in doubt, so a check follows. */
private class OneAtATime(private val problem: SyncProblem, private val random: Random) : XcApi by FakeXcApi(), Servers by FakeServers() {
    private val address = ServerAddress(ServerNumber(1), "http://one.example")
    private var running = 0
    private var doubt = false
    var refusedOnce = false
        private set
    var besideAfterRefusal = 0
        private set

    /** Returns false if another request runs. */
    private suspend fun request(): Boolean {
        val refused = running > 0
        if (refused && refusedOnce) besideAfterRefusal++
        running++
        delay(random.nextLong(1, if (refused) 20 else 200))
        running--
        if (refused) refusedOnce = true
        return !refused
    }

    override suspend fun inUse(account: AccountId) = address

    override suspend fun ready(permit: Permit, account: AccountId, address: ServerAddress?): Ready {
        if (!doubt) return Ready.Go(this.address)
        if (!request()) return Ready.Stop(if (problem == SyncProblem.REFUSED) LoginCheck.WrongLogin else LoginCheck.NoAnswer)
        doubt = false
        return Ready.Go(this.address)
    }

    override suspend fun readList(
        permit: Permit, account: AccountId, type: ListType, category: String?, onFound: (Int, Boolean) -> Unit,
        onBatch: suspend (List<ProviderEntry>) -> Unit,
    ): ListResult<ListSummary> {
        if (!request()) {
            doubt = true
            return ListResult.Failed(problem)
        }
        if (category == null) onFound(1, true)
        // The storing.
        delay(random.nextLong(1, 100))
        return ListResult.Complete(ListSummary(1, 0, false, longArrayOf(1)))
    }
}

private val EMPTY_STATE = ListState(null, 0, false, null, null)

private sealed interface Answer

private class Read(vararg val batches: List<Int>, val unreadable: Boolean = false) : Answer

private class Fail(val problem: SyncProblem) : Answer

private data object Hang : Answer

/** A provider whose whole list and categories answer as the test says. */
private class Provider : XcApi by FakeXcApi() {
    var whole: () -> Answer = { Read(listOf(1, 2)) }
    val categories = mutableMapOf<String, () -> Answer>()

    /** The category of each request for entries, null for the whole list. */
    val requests = mutableListOf<String?>()

    override suspend fun categories(permit: Permit, account: AccountId, type: ListType): ListResult<List<CategoryEntry>> =
        ListResult.Complete(listOf(CategoryEntry("10", "a"), CategoryEntry("20", "b")))

    override suspend fun readList(
        permit: Permit, account: AccountId, type: ListType, category: String?, onFound: (Int, Boolean) -> Unit,
        onBatch: suspend (List<ProviderEntry>) -> Unit,
    ): ListResult<ListSummary> {
        requests += category
        return when (val answer = if (category == null) whole() else categories[category]?.invoke() ?: Read(listOf(1))) {
            is Fail -> ListResult.Failed(answer.problem)
            Hang -> awaitCancellation()
            is Read -> {
                if (category == null) onFound(answer.batches.sumOf { it.size }, true)
                for (batch in answer.batches) onBatch(batch.map(::entry))
                val ids = answer.batches.flatMap { it }.map { it.toLong() }.sorted().toLongArray()
                ListResult.Complete(ListSummary(ids.size, 0, answer.unreadable, ids))
            }
        }
    }

    private fun entry(id: Int) = ProviderEntry(
        id.toLong(), "Invented $id", null, null, null, emptyList(), AdultField.MISSING, null, false, 0, null, null, null, null, null, 0,
    )
}

/** Keeps the state of one list and notes what was written. */
private class Storage : CatalogStore by FakeCatalogStore() {
    var state = EMPTY_STATE
    var stored = 0
    var check: String? = null
    var full = false
    var stateFull = false
    var categoryIds = listOf("10", "20")
    var savedCategories: Pair<ListType, List<String>>? = null
    val batches = mutableListOf<List<Long>>()
    val finished = mutableListOf<String?>()

    override suspend fun saveCategories(account: AccountId, type: ListType, categories: List<CategoryEntry>): Written<Unit> {
        savedCategories = type to categories.map { it.providerId }
        return Written.Ok(Unit)
    }

    override suspend fun saveEntries(account: AccountId, type: ListType, batch: List<ProviderEntry>): Written<SaveCount> {
        if (full) return Written.StorageFull
        batches += batch.map { it.id }
        return Written.Ok(SaveCount(batch.size, 0, 0))
    }

    override suspend fun finishRead(account: AccountId, type: ListType, category: String?, ids: LongArray): Written<Int> {
        finished += category
        return Written.Ok(0)
    }

    override suspend fun listState(account: AccountId, type: ListType) = state

    override suspend fun saveListState(account: AccountId, type: ListType, state: ListState): Written<Unit> {
        if (stateFull) return Written.StorageFull
        this.state = state
        return Written.Ok(Unit)
    }

    override suspend fun categoryToCheck(account: AccountId, type: ListType, ids: LongArray) = check

    override suspend fun categories(account: AccountId, type: ListType) = categoryIds.map { CategoryEntry(it, it) }

    override suspend fun counts(account: AccountId) = mapOf(ListType.MOVIE to stored)
}

/** One address in use. After a request, [ready] answers [afterFailure] if the test set one. */
private class Addresses : Servers by FakeServers() {
    var check: LoginCheck = LoginCheck.NoAnswer
    var from: Servers.From? = null
    var afterFailure: (() -> Ready)? = null
    private val first = ServerAddress(ServerNumber(1), "http://one.example")
    private var asked = false

    override suspend fun check(permit: Permit, account: AccountId, from: Servers.From): LoginCheck {
        this.from = from
        return check
    }

    override suspend fun inUse(account: AccountId): ServerAddress {
        asked = false
        return first
    }

    override suspend fun ready(permit: Permit, account: AccountId, address: ServerAddress?): Ready {
        val answer = afterFailure?.takeIf { asked }?.invoke() ?: Ready.Go(address ?: first)
        asked = true
        return answer
    }
}
