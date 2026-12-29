package app.suprnova.core.sync

import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.connections.Connections
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.DueStep
import app.suprnova.core.sync.SyncQueue.Reason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does a load go on after a fault as far as it can, and does it say what happened? */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncFaultsTest {
    private val load = InventedLoad()
    private val stops = setOf(SyncProblem.INTERRUPTED, SyncProblem.NOT_NOW)

    /** Runs a first load and returns its final status. */
    private suspend fun TestScope.firstLoad(good: Boolean = false): CatalogStatus {
        val queue = load.queue(backgroundScope)
        assertEquals(good, queue.round(ACCOUNT, Reason.FIRST_LOAD))
        return queue.status.value
    }

    private fun ran(name: String) = load.started().any { it.startsWith(name) }

    @Test
    fun eachProblemEndsInItsState() = runTest {
        for (problem in SyncProblem.entries - stops) {
            val load = InventedLoad().apply { fail(step(SyncStep.MOVIES), problem) }
            val queue = load.queue(backgroundScope)
            queue.round(ACCOUNT, Reason.FIRST_LOAD)
            assertEquals(PartState.Failed(problem), queue.status.value.parts[CatalogPart.MOVIES])
            assertEquals("$problem ran twice", 1, load.started().count { it == "MOVIES" })
        }
    }

    @Test
    fun aStoppedStepStartsAgainAndNeverShowsFailed() = runTest {
        for (problem in stops) {
            val load = InventedLoad().apply { catalogFree.value = false }
            var tries = 0
            load.answers[step(SyncStep.CHANNELS)] = { if (tries++ == 0) StepResult.Failed(problem) else StepResult.Done }
            val queue = load.queue(backgroundScope)
            val states = mutableListOf<PartState?>()
            val watcher = backgroundScope.launch { queue.status.collect { states += it.parts[CatalogPart.CHANNELS] } }
            queue.start(ACCOUNT, Reason.FIRST_LOAD)
            runCurrent()
            assertEquals(PartState.Loading(0), queue.status.value.parts[CatalogPart.CHANNELS])
            assertTrue("the others load on", "MOVIES" in load.started())
            load.catalogFree.value = true
            runCurrent()
            assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.CHANNELS])
            assertTrue(states.none { it is PartState.Failed })
            assertNull(load.jobs[step(SyncStep.CHANNELS)]?.lastProblem)
            assertEquals("tried once per round", 1, load.jobs.triedSteps.count { it.step == SyncStep.CHANNELS })
            watcher.cancel()
        }
    }

    @Test
    fun withoutAPermitForTheLoginCheckOnlyTheProviderStepsWait() = runTest {
        var tries = 0
        load.catalogFree.value = false
        load.answers[step(SyncStep.LOGIN_CHECK)] = { if (tries++ == 0) StepResult.Failed(SyncProblem.NOT_NOW) else InventedLoad.loginRight() }
        load.queue(backgroundScope).start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        assertTrue(ran("PUBLIC_GUIDE de") && ran("PUBLIC_GUIDE at") && ran("CHANNEL_REFERENCE"))
        assertFalse(ran("LIVE_CATEGORIES") || ran("PROVIDER_GUIDE") || ran("CLEANUP"))
        load.catalogFree.value = true
        runCurrent()
        assertTrue(ran("CHANNELS") && ran("CLEANUP"))
    }

    @Test
    fun ifOnlyTheProvidersGuideFailsThePublicGuidesLoad() = runTest {
        for (problem in SyncProblem.entries - stops) {
            val load = InventedLoad().apply { fail(PROVIDER_GUIDE, problem) }
            val queue = load.queue(backgroundScope)
            queue.round(ACCOUNT, Reason.FIRST_LOAD)
            assertTrue("$problem", load.started().containsAll(listOf("PUBLIC_GUIDE de", "PUBLIC_GUIDE at")))
            assertEquals("one file is enough", PartState.Done, queue.status.value.parts[CatalogPart.GUIDE])
        }
    }

    @Test
    fun afterARefusedGuideTheProviderGetsNoMoreRequests() = runTest {
        load.fail(PROVIDER_GUIDE, SyncProblem.WRONG_LOGIN)
        load.answers[publicGuide("de")] = { load.wanted += WantedStep(step(SyncStep.LIVE_CATEGORIES).copy(part = "late"), 24); StepResult.Done }
        firstLoad()
        assertFalse(ran("LIVE_CATEGORIES late"))
        assertTrue(ran("PUBLIC_GUIDE at"))
    }

    @Test
    fun theGuideFailsOnlyWithEveryFile() = runTest {
        load.fail(PROVIDER_GUIDE, SyncProblem.NOT_A_LIST)
        load.fail(publicGuide("de"), SyncProblem.NO_ANSWER)
        load.fail(publicGuide("at"), SyncProblem.BAD_FILE)
        assertEquals(PartState.Failed(SyncProblem.NOT_A_LIST), firstLoad().parts[CatalogPart.GUIDE])
    }

    @Test
    fun aLoginThatIsNotRightEndsTheRound() = runTest {
        for (problem in listOf(SyncProblem.NO_ANSWER, SyncProblem.WRONG_LOGIN, SyncProblem.EXPIRED, SyncProblem.TOO_MANY_REQUESTS)) {
            val load = InventedLoad().apply { fail(step(SyncStep.LOGIN_CHECK), problem) }
            val queue = load.queue(backgroundScope)
            assertFalse(queue.round(ACCOUNT, Reason.FIRST_LOAD))
            assertEquals(listOf("LOGIN_CHECK"), load.started())
            assertEquals(PartState.Failed(problem), queue.status.value.parts[CatalogPart.CHANNELS])
            assertEquals(PartState.Waiting, queue.status.value.parts[CatalogPart.MOVIES])
        }
    }

    @Test
    fun aListWithoutAnAnswerDoesNotEndTheRound() = runTest {
        load.fail(step(SyncStep.SERIES), SyncProblem.NO_ANSWER)
        assertEquals(PartState.Failed(SyncProblem.NO_ANSWER), firstLoad().parts[CatalogPart.SERIES])
        assertTrue(ran("PROVIDER_GUIDE") && ran("PUBLIC_GUIDE at"))
    }

    @Test
    fun aListThatTheProviderRefusesEndsTheRoundButNotTheListBesideIt() = runTest {
        val movies = load.block(step(SyncStep.MOVIES))
        val series = load.block(step(SyncStep.SERIES))
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        movies.complete(StepResult.Failed(SyncProblem.TOO_MANY_REQUESTS))
        runCurrent()
        assertTrue(queue.status.value.running)
        series.complete(StepResult.Done)
        runCurrent()
        assertFalse(queue.status.value.running)
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.SERIES])
        assertFalse(ran("PROVIDER_GUIDE") || ran("PUBLIC_GUIDE"))
    }

    @Test
    fun threeRefusalsInARowEndTheRound() = runTest {
        listOf(SyncStep.LIVE_CATEGORIES, SyncStep.MOVIE_CATEGORIES, SyncStep.SERIES_CATEGORIES).forEach { load.fail(step(it), SyncProblem.REFUSED) }
        firstLoad()
        assertFalse(ran("CHANNELS"))
    }

    @Test
    fun aSuccessBetweenRefusalsStartsTheCountAgain() = runTest {
        listOf(SyncStep.LIVE_CATEGORIES, SyncStep.MOVIE_CATEGORIES, SyncStep.CHANNELS).forEach { load.fail(step(it), SyncProblem.REFUSED) }
        firstLoad()
        assertTrue(ran("MOVIES") && ran("PUBLIC_GUIDE"))
    }

    @Test
    fun aThirdRefusalAtTheGuideStillLoadsThePublicGuides() = runTest {
        listOf(step(SyncStep.MOVIES), step(SyncStep.SERIES), PROVIDER_GUIDE).forEach { load.fail(it, SyncProblem.REFUSED) }
        firstLoad()
        assertTrue(ran("PUBLIC_GUIDE de") && ran("PUBLIC_GUIDE at"))
    }

    @Test
    fun threeFailedPublicFilesDoNotEndTheRound() = runTest {
        load.guidesWanted += WantedStep(publicGuide("ch"), 24)
        load.guidesWanted += WantedStep(publicGuide("us"), 24)
        load.fail(publicGuide("de"), SyncProblem.REFUSED)
        load.fail(publicGuide("at"), SyncProblem.TOO_MANY_REQUESTS)
        load.fail(publicGuide("ch"), SyncProblem.REFUSED)
        firstLoad()
        assertTrue(ran("PUBLIC_GUIDE us") && ran("CLEANUP"))
    }

    @Test
    fun retryRunsAFailedPartInTheRunningRound() = runTest {
        load.fail(step(SyncStep.MOVIES), SyncProblem.NO_ANSWER)
        val series = load.block(step(SyncStep.SERIES))
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        assertEquals(PartState.Failed(SyncProblem.NO_ANSWER), queue.status.value.parts[CatalogPart.MOVIES])
        load.works(step(SyncStep.MOVIES))
        queue.retry(ACCOUNT, CatalogPart.MOVIES)
        runCurrent()
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.MOVIES])
        series.complete(StepResult.Done)
        runCurrent()
        assertEquals(1, load.started().count { it == "LOGIN_CHECK" })
    }

    @Test
    fun retryLoadsAPartThatIsNotDueYet() = runTest {
        val queue = load.queue(backgroundScope)
        queue.round(ACCOUNT, Reason.FIRST_LOAD)
        load.fail(step(SyncStep.MOVIES), SyncProblem.REFUSED)
        queue.round(ACCOUNT, Reason.MANUAL)
        load.works(step(SyncStep.MOVIES))
        load.events.clear()
        queue.retry(ACCOUNT, CatalogPart.MOVIES)
        runCurrent()
        assertEquals(listOf("LOGIN_CHECK", "MOVIE_CATEGORIES", "MOVIES"), load.started())
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.MOVIES])
    }

    @Test
    fun retryAfterAFailedLoginLoadsTheChannels() = runTest {
        val queue = load.queue(backgroundScope)
        queue.round(ACCOUNT, Reason.FIRST_LOAD)
        load.fail(step(SyncStep.LOGIN_CHECK), SyncProblem.EXPIRED)
        queue.round(ACCOUNT, Reason.MANUAL)
        load.answers[step(SyncStep.LOGIN_CHECK)] = { InventedLoad.loginRight() }
        load.events.clear()
        queue.retry(ACCOUNT, CatalogPart.CHANNELS)
        runCurrent()
        assertEquals(listOf("LOGIN_CHECK", "LIVE_CATEGORIES", "CHANNELS", "SORT_CHANNELS"), load.started())
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.CHANNELS])
    }

    @Test
    fun aFullStorageShowsAsAFailureAlthoughItCannotBeSaved() = runTest {
        load.answers[step(SyncStep.MOVIES)] = { load.jobs.full = true; StepResult.Done }
        load.answers[step(SyncStep.SERIES)] = { StepResult.Failed(SyncProblem.STORAGE_FULL) }
        val queue = load.queue(backgroundScope)
        assertFalse(queue.round(ACCOUNT, Reason.FIRST_LOAD))
        val full = PartState.Failed(SyncProblem.STORAGE_FULL)
        assertEquals(full, queue.status.value.parts[CatalogPart.MOVIES])
        assertEquals(full, queue.status.value.parts[CatalogPart.SERIES])
        assertFalse("a step that cannot be noted does not run", ran("PROVIDER_GUIDE"))
        load.jobs.full = false
        load.works(step(SyncStep.MOVIES))
        load.works(step(SyncStep.SERIES))
        assertTrue(queue.round(ACCOUNT, Reason.OPENED))
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.MOVIES])
    }

    @Test
    fun aWorkerThatGivesUpStopsItsStepButNotTheRoundOfTheUser() = runTest {
        load.hang(step(SyncStep.CHANNELS))
        val queue = load.queue(backgroundScope)
        val worker = backgroundScope.launch { queue.round(ACCOUNT, Reason.TIMER) }
        runCurrent()
        worker.cancel()
        runCurrent()
        assertEquals("-CHANNELS ", load.events.last { "CHANNELS" in it })
        assertFalse(queue.status.value.running)
        assertNull(load.jobs[step(SyncStep.CHANNELS)]?.lastSuccess)
        assertEquals(PartState.Waiting, queue.status.value.parts[CatalogPart.CHANNELS])

        queue.start(ACCOUNT, Reason.OPENED)
        val second = backgroundScope.launch { queue.round(ACCOUNT, Reason.TIMER) }
        runCurrent()
        second.cancel()
        runCurrent()
        assertTrue("the start of the user keeps the round", queue.status.value.running)
    }

    @Test
    fun aPauseStopsAStepAndShowsThatItWaitsForPlayback() = runTest {
        val playing = MutableStateFlow(false)
        val hold = MutableStateFlow(Hold.WAIT_FOR_PLAYBACK)
        val waiting = { connections: Connections, accounts: AccountStore ->
            object : WaitingRules(connections, accounts) {
                override fun mustPause(step: DueStep, round: StateFlow<RoundFacts>): Flow<Boolean> =
                    if (step.step in LIST_STEPS) playing else super.mustPause(step, round)
                override fun hold(step: DueStep, round: StateFlow<RoundFacts>): Flow<Hold> = hold
            }
        }
        var stopped: Throwable? = null
        load.answers[step(SyncStep.CHANNELS)] = {
            try { awaitCancellation() } catch (cause: StepPausedException) { stopped = cause; throw cause }
        }
        val queue = load.queue(backgroundScope, waiting = waiting)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        playing.value = true
        runCurrent()
        assertTrue(stopped is StepPausedException)
        assertEquals(PartState.WaitingForPlayback, queue.status.value.parts[CatalogPart.CHANNELS])
        assertTrue("guides do not pause", ran("PUBLIC_GUIDE at"))
        load.works(step(SyncStep.CHANNELS))
        playing.value = false
        hold.value = Hold.GO
        runCurrent()
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.CHANNELS])
        assertEquals("one round", 1, load.started().count { it == "LOGIN_CHECK" })
    }

    /** Pauses the lists while a channel plays, unless the user refreshes by hand. */
    private class ManualGoesOn(connections: Connections, accounts: AccountStore, private val playing: StateFlow<Boolean>) : WaitingRules(connections, accounts) {
        override fun mustPause(step: DueStep, round: StateFlow<RoundFacts>): Flow<Boolean> =
            combine(playing, round) { plays, facts -> plays && step.step in LIST_STEPS && Reason.MANUAL !in facts.reasons }
        override fun hold(step: DueStep, round: StateFlow<RoundFacts>): Flow<Hold> =
            mustPause(step, round).map { if (it) Hold.WAIT_FOR_PLAYBACK else Hold.GO }
    }

    @Test
    fun aManualRefreshEndsAPause() = runTest {
        val queue = load.queue(backgroundScope, waiting = { connections, accounts -> ManualGoesOn(connections, accounts, MutableStateFlow(true)) })
        queue.start(ACCOUNT, Reason.TIMER)
        runCurrent()
        assertFalse(ran("CHANNELS"))
        assertEquals(PartState.WaitingForPlayback, queue.status.value.parts[CatalogPart.MOVIES])
        queue.start(ACCOUNT, Reason.MANUAL)
        runCurrent()
        assertTrue(ran("CHANNELS") && ran("MOVIES") && ran("SERIES"))
        assertFalse(queue.status.value.running)
    }

    @Test
    fun aManualRefreshKeepsARunningListFromAPause() = runTest {
        val playing = MutableStateFlow(false)
        load.hang(step(SyncStep.CHANNELS))
        val queue = load.queue(backgroundScope, waiting = { connections, accounts -> ManualGoesOn(connections, accounts, playing) })
        queue.start(ACCOUNT, Reason.TIMER)
        runCurrent()
        queue.start(ACCOUNT, Reason.MANUAL)
        runCurrent()
        playing.value = true
        runCurrent()
        assertFalse("-CHANNELS " in load.events)
        assertEquals(PartState.Loading(0), queue.status.value.parts[CatalogPart.CHANNELS])
    }

    @Test
    fun aRunnerThatThrowsFailsItsStepAndIsLogged() = runTest {
        load.answers[step(SyncStep.MOVIES)] = { throw IllegalStateException() }
        assertTrue(firstLoad().parts[CatalogPart.MOVIES] is PartState.Failed)
        assertTrue("ERROR Step MOVIES number 1 broke IllegalStateException" in load.log.lines)
        assertTrue("the round goes on", ran("SERIES") && ran("PUBLIC_GUIDE at"))
    }

    @Test
    fun theLogTellsStartCountsAndEnd() = runTest {
        load.answers[step(SyncStep.CHANNELS)] = { progress -> progress(StepProgress(1200)); StepResult.Done }
        load.fail(step(SyncStep.MOVIES), SyncProblem.BROKEN_OFF)
        firstLoad()
        assertEquals(
            listOf(
                "INFO Sync round for account 1 started: reason FIRST_LOAD, first load true",
                "INFO Step MOVIES number 1 failed: BROKEN_OFF",
                "INFO Sync round for account 1 ended: 12 steps done, 1 failed, 0 not finished. Entries read: 1200 channels, 0 movies, 0 series",
            ),
            load.log.lines.filter { it.startsWith("INFO") },
        )
    }
}
