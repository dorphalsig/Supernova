package app.suprnova.core.sync

import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.sync.SyncQueue.Reason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Which steps wait while a channel plays, and when do they go on? */
@OptIn(ExperimentalCoroutinesApi::class)
class WaitingTest {
    private val load = InventedLoad()

    private fun starts(step: String) = load.started().count { it == step }

    private fun TestScope.startRound(reason: Reason): SyncQueue = load.queue(backgroundScope).also {
        it.start(ACCOUNT, reason)
        runCurrent()
    }

    private fun SyncQueue.line(part: CatalogPart) = status.value.parts[part]

    @Test
    fun aDailyRoundLeavesListsAndSortingForTheTimeAfterPlayback() = runTest {
        load.listsCompleted(true)
        load.playing.value = true
        val queue = startRound(Reason.TIMER)

        for (list in listOf("CHANNELS", "MOVIES", "SERIES", "SORT_CHANNELS")) assertEquals(list, 0, starts(list))
        for (other in listOf("LIVE_CATEGORIES", "CHANNEL_REFERENCE", "PROVIDER_GUIDE provider:1", "PUBLIC_GUIDE de")) assertEquals(other, 1, starts(other))
        for (part in listOf(CatalogPart.CHANNELS, CatalogPart.MOVIES, CatalogPart.SERIES)) {
            assertEquals(PartState.WaitingForPlayback, queue.line(part))
        }

        load.playing.value = false
        runCurrent()
        for (list in listOf("CHANNELS", "MOVIES", "SERIES", "SORT_CHANNELS")) assertEquals(list, 1, starts(list))
        assertFalse(queue.status.value.running)
        assertEquals("one round", 1, starts("LOGIN_CHECK"))
    }

    @Test
    fun aRunningDailyListStopsAndStartsAgainAfterPlayback() = runTest {
        load.listsCompleted(true)
        load.hang(step(SyncStep.MOVIES))
        val queue = startRound(Reason.TIMER)
        load.playing.value = true
        runCurrent()
        assertTrue("-MOVIES " in load.events)
        assertEquals(PartState.WaitingForPlayback, queue.line(CatalogPart.MOVIES))

        load.works(step(SyncStep.MOVIES))
        load.playing.value = false
        runCurrent()
        assertEquals(2, starts("MOVIES"))
        assertEquals(PartState.Done, queue.line(CatalogPart.MOVIES))
        assertEquals("a pause is no failure", 0, load.jobs[step(SyncStep.MOVIES)]!!.failedRounds)
    }

    @Test
    fun aFirstLoadGoesOnDuringPlayback() = runTest {
        load.playing.value = true
        assertFalse(startRound(Reason.OPENED).status.value.running)
        for (list in listOf("CHANNELS", "MOVIES", "SERIES", "SORT_CHANNELS")) assertTrue(list, starts(list) > 0)
    }

    @Test
    fun aManualRefreshEndsThePauseOfARound() = runTest {
        load.listsCompleted(true)
        load.playing.value = true
        val queue = startRound(Reason.TIMER)
        assertEquals(0, starts("MOVIES"))
        queue.start(ACCOUNT, Reason.MANUAL)
        runCurrent()
        assertEquals(1, starts("MOVIES"))
        assertFalse(queue.status.value.running)
    }

    @Test
    fun aLoadWithoutAPlaceBesideTheChannelWaitsForTheEndOfPlayback() = runTest {
        load.answers[step(SyncStep.MOVIES)] = {
            load.playing.value = true
            load.catalogFree.value = false
            load.account.value = load.account.value.copy(catalogCounts = true)
            StepResult.Failed(SyncProblem.INTERRUPTED)
        }
        load.answers[step(SyncStep.SERIES)] = { StepResult.Failed(SyncProblem.NOT_NOW) }
        val queue = startRound(Reason.FIRST_LOAD)
        assertEquals(PartState.WaitingForPlayback, queue.line(CatalogPart.MOVIES))
        assertEquals(PartState.WaitingForPlayback, queue.line(CatalogPart.SERIES))
        assertEquals("public files need no place", 1, starts("PUBLIC_GUIDE de"))

        load.works(step(SyncStep.MOVIES))
        load.works(step(SyncStep.SERIES))
        load.playing.value = false
        load.catalogFree.value = true
        runCurrent()
        assertEquals(PartState.Done, queue.line(CatalogPart.MOVIES))
        assertEquals(PartState.Done, queue.line(CatalogPart.SERIES))
    }

    @Test
    fun duringTheSecondTryOfARefusedStreamALoadShowsNoWait() = runTest {
        load.answers[step(SyncStep.MOVIES)] = {
            load.playing.value = true
            load.catalogFree.value = false
            StepResult.Failed(SyncProblem.INTERRUPTED)
        }
        val queue = startRound(Reason.FIRST_LOAD)
        assertEquals(PartState.Loading(0), queue.line(CatalogPart.MOVIES))

        load.account.value = load.account.value.copy(catalogCounts = true)
        runCurrent()
        assertEquals("the stream plays", PartState.WaitingForPlayback, queue.line(CatalogPart.MOVIES))
    }

    @Test
    fun withoutPlaybackAStoppedStepOnlyLoads() = runTest {
        load.answers[step(SyncStep.MOVIES)] = {
            load.catalogFree.value = false
            StepResult.Failed(SyncProblem.INTERRUPTED)
        }
        assertEquals(PartState.Loading(0), startRound(Reason.FIRST_LOAD).line(CatalogPart.MOVIES))
    }

    @Test
    fun sortingAfterAManualRefreshNeedsNoConnection() = runTest {
        load.playing.value = true
        load.answers[step(SyncStep.SORT_CHANNELS)] = {
            load.catalogFree.value = false
            load.works(step(SyncStep.SORT_CHANNELS))
            StepResult.Failed(SyncProblem.INTERRUPTED)
        }
        startRound(Reason.FIRST_LOAD)
        assertTrue(starts("SORT_CHANNELS") >= 2)
    }
}
