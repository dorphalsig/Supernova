package app.suprnova.core.sync

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SyncStep
import app.suprnova.core.connections.Connections
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.DueStep
import app.suprnova.core.sync.SyncQueue.Reason
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Do the steps run in the right order, only when they are due, and again after a restart? */
@OptIn(ExperimentalCoroutinesApi::class)
class SyncOrderTest {
    private val load = InventedLoad()
    private val firstLoad = listOf(
        "LOGIN_CHECK", "LIVE_CATEGORIES", "MOVIE_CATEGORIES", "SERIES_CATEGORIES", "CHANNELS", "CHANNEL_REFERENCE",
        "MOVIES", "SERIES", "SORT_CHANNELS", "PROVIDER_GUIDE provider:1", "PUBLIC_GUIDE de", "PUBLIC_GUIDE at", "CLEANUP",
    )

    private fun sortedBeforeTheMovies(steps: List<String>) =
        (steps - "SORT_CHANNELS").toMutableList().apply { add(indexOf("MOVIES"), "SORT_CHANNELS") }

    private suspend fun TestScope.round(reason: Reason = Reason.TIMER, queue: RealSyncQueue = load.queue(backgroundScope)): List<String> {
        load.events.clear()
        queue.round(ACCOUNT, reason)
        return load.started()
    }

    @Test
    fun aFirstLoadRunsEveryStepInOrder() = runTest {
        assertEquals(firstLoad, round(Reason.FIRST_LOAD))
    }

    @Test
    fun theThreeListsRunTogetherAndTheSortingWaitsOnlyForTheChannels() = runTest {
        val channels = load.block(step(SyncStep.CHANNELS))
        val movies = load.block(step(SyncStep.MOVIES))
        val series = load.block(step(SyncStep.SERIES))
        load.queue(backgroundScope).start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        assertTrue(load.started().containsAll(listOf("CHANNELS", "MOVIES", "SERIES")))
        assertFalse("SORT_CHANNELS" in load.started())
        channels.complete(StepResult.Done)
        runCurrent()
        assertEquals("beside the two lists", "-SORT_CHANNELS ", load.events.last())
        movies.complete(StepResult.Done)
        runCurrent()
        assertFalse("the guide waits for both lists", "PROVIDER_GUIDE provider:1" in load.started())
        series.complete(StepResult.Done)
        runCurrent()
        assertEquals("CLEANUP", load.started().last())
    }

    @Test
    fun inALaterRoundTheListsFollowOneAnother() = runTest {
        load.listsCompleted(true)
        load.block(step(SyncStep.MOVIES))
        load.queue(backgroundScope).start(ACCOUNT, Reason.TIMER)
        runCurrent()
        assertEquals("MOVIES", load.started().last())
    }

    @Test
    fun aLateReferenceSortsAgainAndHoldsUpNothing() = runTest {
        val reference = load.block(step(SyncStep.CHANNEL_REFERENCE))
        val movies = load.block(step(SyncStep.MOVIES))
        load.queue(backgroundScope).start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        assertTrue("SERIES" in load.started())
        assertFalse("CLEANUP" in load.started())
        reference.complete(StepResult.Done)
        movies.complete(StepResult.Done)
        runCurrent()
        assertEquals(2, load.started().count { it == "SORT_CHANNELS" })
        assertTrue(load.started().lastIndexOf("SORT_CHANNELS") < load.started().indexOf("PROVIDER_GUIDE provider:1"))
        assertEquals("CLEANUP", load.started().last())
    }

    @Test
    fun sortingWaitsWhileTheSeriesListIsRead() = runTest {
        val series = load.block(step(SyncStep.SERIES))
        // Each batch of the first series list makes sorting due again.
        load.answers[step(SyncStep.MOVIES)] = { load.sortingDue = true; StepResult.Done }
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        assertEquals(1, load.started().count { it == "SORT_CHANNELS" })
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.CHANNELS])
        series.complete(StepResult.Done)
        runCurrent()
        assertTrue(load.started().lastIndexOf("SORT_CHANNELS") > load.started().indexOf("SERIES"))
        assertTrue(load.started().lastIndexOf("SORT_CHANNELS") < load.started().indexOf("PROVIDER_GUIDE provider:1"))
    }

    @Test
    fun aLoadStoppedAtAnyStepGoesOnAfterARestart() = runTest {
        for (stoppedAt in firstLoad) {
            val load = InventedLoad()
            val name = stoppedAt.split(" ")
            val stopped = (load.wanted + load.guidesWanted).map { it.step }.firstOrNull { it.step.name == name[0] && it.part == name.getOrElse(1) { "" } }
                ?: step(SyncStep.valueOf(name[0]))
            val rightAnswer = load.answers[stopped]
            load.hang(stopped)
            val firstRun = CoroutineScope(backgroundScope.coroutineContext + Job())
            load.queue(firstRun).start(ACCOUNT, Reason.FIRST_LOAD)
            runCurrent()
            firstRun.cancel()
            runCurrent()
            assertTrue(stoppedAt, stoppedAt in load.started())
            val finished = load.started().toSet() - stoppedAt - "LOGIN_CHECK"

            if (rightAnswer == null) load.works(stopped) else load.answers[stopped] = rightAnswer
            load.events.clear()
            val queue = load.queue(backgroundScope)
            queue.start(ACCOUNT, Reason.OPENED)
            runCurrent()
            val again = load.started()
            // The reference and movies that ended make another sorting right. Nothing else may run twice, except the partner of a stopped list.
            val twice = finished.intersect(again.toSet()) - "SORT_CHANNELS" - "SERIES" - "CHANNEL_REFERENCE"
            assertEquals(stoppedAt, emptySet<String>(), twice)
            assertTrue(stoppedAt, stoppedAt in again)
            assertTrue(stoppedAt, queue.status.value.parts.values.all { it == PartState.Done })
            assertFalse(stoppedAt, queue.status.value.running)
        }
    }

    @Test
    fun eachStepRunsAgainAfterItsInterval() = runTest {
        round(Reason.FIRST_LOAD)
        load.listsCompleted(true)
        val start = load.clock.seconds
        val hours = (load.wanted + load.guidesWanted).associate { it.step to it.everyHours }
        assertEquals(setOf(8, 20, 24, 24 * 7), hours.values.toSet())
        for ((step, every) in hours) {
            val name = "${step.step} ${step.part}".trim()
            // Only this step, so that its own success decides.
            load.jobs.setSuccess(hours.keys, start)
            load.clock.seconds = start + every * HOUR - 1
            assertFalse("$name is too early", name in round())
            load.jobs.setSuccess(hours.keys, start)
            load.clock.seconds = start + every * HOUR
            assertTrue("$name is due", name in round())
        }
    }

    @Test
    fun aManualRefreshLoadsListsAndGuidesAgain() = runTest {
        round(Reason.FIRST_LOAD)
        load.listsCompleted(true)
        assertEquals(sortedBeforeTheMovies(firstLoad - "CHANNEL_REFERENCE" - "CLEANUP"), round(Reason.MANUAL))
    }

    @Test
    fun theLoginCheckRunsOnlyBeforeProviderRequests() = runTest {
        assertEquals(1, round(Reason.FIRST_LOAD).count { it == "LOGIN_CHECK" })
        assertEquals("nothing is due", emptyList<String>(), round())
        load.clock.seconds += 8 * HOUR
        assertEquals(listOf("PUBLIC_GUIDE at"), round())
    }

    @Test
    fun aStepWithoutARunnerIsSkipped() = runTest {
        for (missing in SyncStep.entries) {
            val load = InventedLoad().apply { withoutRunner = setOf(missing) }
            assertTrue(missing.name, load.queue(backgroundScope).round(ACCOUNT, Reason.FIRST_LOAD))
            val rest = firstLoad.filterNot { it.substringBefore(" ") == missing.name }
            // Without the channels the sorting has nothing to wait for.
            val expected = if (missing == SyncStep.CHANNELS) sortedBeforeTheMovies(rest) else rest
            assertEquals(missing.name, expected, load.started().distinct())
        }
    }

    @Test
    fun guideRunnersAreAskedOnlyWithTheirFeature() = runTest {
        val queue = load.queue(backgroundScope, features = emptySet())
        assertFalse(round(Reason.FIRST_LOAD, queue).any { "GUIDE" in it })
        assertEquals(0, load.guideRunnersAsked)
        assertEquals(emptyList<String>(), load.choices.names())
        assertFalse(CatalogPart.GUIDE in queue.status.value.parts)
        round(Reason.OPENED)
        assertTrue(load.guideRunnersAsked > 0)
    }

    @Test
    fun aStepThatIsWantedOnlyAfterAnotherOneRunsInTheSameRound() = runTest {
        val late = WantedStep(publicGuide("reserve"), 24)
        load.answers[PROVIDER_GUIDE] = { load.guidesWanted += late; StepResult.Done }
        assertTrue("PUBLIC_GUIDE reserve" in round(Reason.FIRST_LOAD))
    }

    @Test
    fun aRegionOpenedDuringTheRoundLoadsInIt() = runTest {
        val guide = load.block(publicGuide("de"))
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        load.guidesWanted += WantedStep(publicGuide("ch"), 24)
        queue.start(ACCOUNT, Reason.OPENED)
        guide.complete(StepResult.Done)
        runCurrent()
        assertTrue("PUBLIC_GUIDE ch" in load.started())
        assertEquals("one round", 1, load.started().count { it == "LOGIN_CHECK" })
    }

    @Test
    fun aChangedSettingStopsThePublicGuideAndAsksAgain() = runTest {
        load.hang(publicGuide("de"))
        val delete = publicGuide("")
        load.answers[delete] = { load.guidesWanted.removeAll { it.step == delete }; StepResult.Done }
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        load.guidesWanted.removeAll { it.step.step == SyncStep.PUBLIC_GUIDE }
        load.guidesWanted += WantedStep(delete, 0)
        queue.start(ACCOUNT, Reason.SETTINGS_CHANGED)
        runCurrent()
        assertEquals(listOf("+PUBLIC_GUIDE de", "-PUBLIC_GUIDE de", "+PUBLIC_GUIDE ", "-PUBLIC_GUIDE "), load.events.filter { "PUBLIC" in it })
        assertFalse(queue.status.value.running)
    }

    @Test
    fun withoutAFinishedSetupNothingRuns() = runTest {
        load.settings.set("get", "0")
        assertEquals(emptyList<String>(), round(Reason.TIMER))
    }

    @Test
    fun roundsOfTwoAccountsFollowOneAnother() = runTest {
        val login = load.block(step(SyncStep.LOGIN_CHECK))
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        val other = backgroundScope.launch { queue.round(AccountId(2), Reason.TIMER) }
        runCurrent()
        assertFalse(other.isCompleted)
        login.complete(InventedLoad.loginRight())
        runCurrent()
        assertTrue(other.isCompleted)
        assertEquals(2, load.log.lines.count { it.startsWith("INFO") && "started" in it })
    }

    @Test
    fun theRulesOfTheDailyRoundsCanStartARoundAndSkipTheProvider() = runTest {
        val starts = MutableSharedFlow<Pair<AccountId, Reason>>()
        val daily = object : DailyRules() {
            override fun starts(connections: Connections): Flow<Pair<AccountId, Reason>> = starts
            override fun providerStepsAllowed(round: RoundFacts, account: Account, facts: AccountFacts) =
                Reason.TIMER !in round.reasons || facts.activeConnections < facts.maxConnections
        }
        load.answers[step(SyncStep.LOGIN_CHECK)] = { InventedLoad.loginRight(activeConnections = 1) }
        val queue = load.queue(backgroundScope, daily = daily)
        assertFalse("counts as failed", queue.round(ACCOUNT, Reason.TIMER))
        assertEquals(listOf("LOGIN_CHECK", "CHANNEL_REFERENCE", "SORT_CHANNELS", "PUBLIC_GUIDE de", "PUBLIC_GUIDE at", "CLEANUP"), load.started().distinct())
        load.events.clear()
        starts.emit(ACCOUNT to Reason.PLAYBACK_ENDED)
        runCurrent()
        assertTrue("CHANNELS" in load.started())
    }

    @Test
    fun aReasonThatComesLaterBringsTheSkippedProviderStepsBack() = runTest {
        val daily = object : DailyRules() {
            override fun providerStepsAllowed(round: RoundFacts, account: Account, facts: AccountFacts) = round.reasons != setOf(Reason.TIMER)
        }
        val guide = load.block(publicGuide("de"))
        val queue = load.queue(backgroundScope, daily = daily)
        val worker = backgroundScope.async { queue.round(ACCOUNT, Reason.TIMER) }
        runCurrent()
        assertFalse("CHANNELS" in load.started())
        queue.start(ACCOUNT, Reason.OPENED)
        guide.complete(StepResult.Done)
        runCurrent()
        assertTrue("CHANNELS" in load.started())
        assertTrue("nothing was skipped in the end", worker.await())
        assertEquals(1, load.started().count { it == "LOGIN_CHECK" })
    }

    private fun MemoryJobStore.setSuccess(steps: Set<DueStep>, at: Long) = steps.forEach { set(it, at) }
}
