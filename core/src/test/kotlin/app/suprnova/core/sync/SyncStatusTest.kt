package app.suprnova.core.sync

import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.sync.SyncQueue.Reason
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the loading screen get the right state of each line? */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SyncStatusTest {
    private val load = InventedLoad()

    @Test
    fun eachStepSetsItsPart() = runTest {
        val steps = mapOf(
            CatalogPart.CHANNELS to listOf(step(SyncStep.LOGIN_CHECK), step(SyncStep.LIVE_CATEGORIES), step(SyncStep.CHANNELS), step(SyncStep.SORT_CHANNELS)),
            CatalogPart.MOVIES to listOf(step(SyncStep.MOVIE_CATEGORIES), step(SyncStep.MOVIES)),
            CatalogPart.SERIES to listOf(step(SyncStep.SERIES_CATEGORIES), step(SyncStep.SERIES)),
        )
        for ((part, own) in steps) for (failing in own) {
            val load = InventedLoad().apply { fail(failing, SyncProblem.STORAGE_FULL) }
            val queue = load.queue(backgroundScope)
            queue.round(ACCOUNT, Reason.FIRST_LOAD)
            val failed = queue.status.value.parts.filterValues { it is PartState.Failed }
            assertEquals("$failing", mapOf(part to PartState.Failed(SyncProblem.STORAGE_FULL)), failed)
        }
        for (silent in listOf(SyncStep.CHANNEL_REFERENCE, SyncStep.CLEANUP)) {
            val load = InventedLoad().apply { fail(step(silent), SyncProblem.STORAGE_FULL) }
            val queue = load.queue(backgroundScope)
            queue.round(ACCOUNT, Reason.FIRST_LOAD)
            assertTrue("$silent has no line", queue.status.value.parts.values.all { it == PartState.Done })
        }
    }

    @Test
    fun aPartLoadsFromItsFirstStepToItsLast() = runTest {
        val sorting = load.block(step(SyncStep.SORT_CHANNELS))
        val channels = load.block(step(SyncStep.CHANNELS))
        val blocked = load.answers.getValue(step(SyncStep.CHANNELS))
        load.answers[step(SyncStep.CHANNELS)] = { progress -> progress(StepProgress(1000)); progress(StepProgress(2000, 3000, 3000)); blocked(progress) }
        val queue = load.queue(backgroundScope)
        queue.start(ACCOUNT, Reason.FIRST_LOAD)
        runCurrent()
        assertTrue(queue.status.value.running)
        assertEquals(PartState.Loading(2000, 3000, 3000), queue.status.value.parts[CatalogPart.CHANNELS])
        assertEquals("nothing of the guide began", PartState.Waiting, queue.status.value.parts[CatalogPart.GUIDE])
        channels.complete(StepResult.Done)
        runCurrent()
        assertEquals("sorting is missing", PartState.Loading(2000, 3000, 3000, sorting = true), queue.status.value.parts[CatalogPart.CHANNELS])
        load.sortingDue = false
        sorting.complete(StepResult.Done)
        runCurrent()
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.CHANNELS])
    }

    @Test
    fun afterAStartOfTheAppTheStoredResultsShow() = runTest {
        load.jobs[step(SyncStep.LIVE_CATEGORIES)] = 10
        load.jobs[step(SyncStep.CHANNELS)] = 20
        load.jobs[step(SyncStep.SORT_CHANNELS)] = 30
        load.jobs[step(SyncStep.MOVIES)] = 40
        load.jobs.failed(step(SyncStep.MOVIES), SyncProblem.BROKEN_OFF)
        load.jobs[PROVIDER_GUIDE] = 50
        val queue = load.queue(backgroundScope)
        queue.status
        runCurrent()
        assertEquals(
            mapOf(
                CatalogPart.CHANNELS to PartState.Done, CatalogPart.MOVIES to PartState.Failed(SyncProblem.BROKEN_OFF),
                CatalogPart.SERIES to PartState.Waiting, CatalogPart.GUIDE to PartState.Done,
            ),
            queue.status.value.parts,
        )
        assertFalse(queue.status.value.running)
        assertEquals(emptyList<String>(), load.events)
    }

    @Test
    fun beforeAnythingIsReadEveryPartWaits() = runTest {
        assertEquals(CatalogPart.entries.associateWith { PartState.Waiting }, load.queue(backgroundScope).status.value.parts)
    }

    @Test
    fun aRoundThatFindsNothingToSortIsDone() = runTest {
        load.sortingDue = false
        load.hasChannels = false
        load.withoutRunner = setOf(SyncStep.CHANNEL_REFERENCE)
        val queue = load.queue(backgroundScope)
        queue.round(ACCOUNT, Reason.FIRST_LOAD)
        assertFalse("SORT_CHANNELS" in load.started())
        assertEquals(PartState.Done, queue.status.value.parts[CatalogPart.CHANNELS])
    }

    @Test
    fun deletingThePublicGuidesDoesNotHideAFailedGuide() = runTest {
        load.guidesWanted.removeAll { it.step.step == SyncStep.PUBLIC_GUIDE }
        load.guidesWanted += WantedStep(publicGuide(""), 24)
        load.fail(PROVIDER_GUIDE, SyncProblem.BROKEN_OFF)
        val queue = load.queue(backgroundScope)
        queue.round(ACCOUNT, Reason.FIRST_LOAD)
        assertEquals(PartState.Failed(SyncProblem.BROKEN_OFF), queue.status.value.parts[CatalogPart.GUIDE])
    }

    @Test
    fun theTimesAreThoseOfTheOldestSuccess() = runTest {
        val start = load.clock.seconds
        load.choices.set("filesInUse", setOf("provider:1", "at"))
        val queue = load.queue(backgroundScope)
        load.fail(step(SyncStep.SERIES), SyncProblem.NO_ANSWER)
        queue.round(ACCOUNT, Reason.FIRST_LOAD)
        assertNull("series never succeeded", queue.status.value.catalogSuccess)
        assertEquals(start, queue.status.value.guideSuccess)

        load.works(step(SyncStep.SERIES))
        load.fail(publicGuide("at"), SyncProblem.NO_ANSWER)
        load.clock.seconds = start + 12 * HOUR
        queue.round(ACCOUNT, Reason.TIMER)
        assertEquals(start, queue.status.value.catalogSuccess)
        assertFalse("8 hours and 4 more", queue.status.value.guideMissed)
        load.clock.seconds += 1
        queue.round(ACCOUNT, Reason.TIMER)
        assertTrue(queue.status.value.guideMissed)
    }

    @Test
    fun theGraphGivesTheRealQueue() {
        assertTrue(CoreGraph(ApplicationProvider.getApplicationContext(), emptySet()).syncQueue is RealSyncQueue)
    }
}
