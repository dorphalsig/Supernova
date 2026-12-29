package app.suprnova.core.sync

import app.suprnova.core.catalog.CHANNEL_RULES_VERSION
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.ChannelRules
import app.suprnova.core.catalog.ChannelRulesMaker
import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Feature
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeCatalogStore
import app.suprnova.core.parts.FakeChannelRules
import app.suprnova.core.parts.FakeGuideChoiceStore
import app.suprnova.core.parts.FakePublicFiles
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeTitleStore
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.SortBasis
import app.suprnova.core.storage.TitleStore
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.coroutines.ContinuationInterceptor
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Are the channels sorted after each load and again with better data, and only then? */
@OptIn(ExperimentalCoroutinesApi::class)
class SortStepsTest {
    private val folder = File("reference")
    private val files = Calls().apply { set("channelReference", null) }
    private val rules = Calls().apply {
        set("clean", emptyList<Any>())
        set("sort", emptyList<Any>())
        set("titles", emptyList<Any>())
    }
    private val made = mutableListOf<Long>()
    private val store = SortedStore()

    private fun reference(version: Long) =
        ChannelReference(version, emptyList(), emptyList(), emptyList(), emptyMap(), emptyList(), emptyList(), emptyList())

    private fun TestScope.runner(): SortSteps {
        val maker = object : ChannelRulesMaker {
            override fun make(reference: ChannelReference): ChannelRules {
                made += reference.version
                return FakeChannelRules(rules)
            }
        }
        val dispatcher = coroutineContext[ContinuationInterceptor] as CoroutineDispatcher
        // 1,000,000,000 is 2001-09-09 in UTC.
        return SortSteps({ FakePublicFiles(files) }, { maker }, { store }, folder, dispatcher, { 1_000_000_000 }, { ZoneOffset.UTC })
    }

    private val sortStep = DueStep(ACCOUNT, SyncStep.SORT_CHANNELS)
    private val referenceStep = DueStep(null, SyncStep.CHANNEL_REFERENCE)

    private suspend fun SortSteps.wantsSorting() = wanted(ACCOUNT).any { it.step == sortStep }

    @Test
    fun aLoadWithoutTheReferenceSortsAndSortsAgainWhenItArrives() = runTest {
        val runner = runner()
        assertTrue(runner.wantsSorting())
        assertEquals(StepResult.Done, runner.run(sortStep) {})
        assertEquals(listOf(0L), made)
        assertEquals(false, runner.wantsSorting())

        files.set("download", FileResult.Saved)
        assertEquals(StepResult.Done, runner.run(referenceStep) {})
        files.set("channelReference", reference(50))
        assertTrue(runner.wantsSorting())
        runner.run(sortStep) {}
        assertEquals(listOf(0L, 50L), made)
        assertEquals(SortBasis(CHANNEL_RULES_VERSION, 50), store.basis)
        assertEquals(false, runner.wantsSorting())
    }

    @Test
    fun sortingIsWantedOnlyForChangedChannelsReferenceOrRules() = runTest {
        files.set("channelReference", reference(50))
        val runner = runner()
        store.sorted(SortBasis(CHANNEL_RULES_VERSION, 50))
        assertEquals(false, runner.wantsSorting())
        store.changed = true
        assertTrue(runner.wantsSorting())
        store.sorted(SortBasis(CHANNEL_RULES_VERSION - 1, 50))
        assertTrue(runner.wantsSorting())
        store.sorted(SortBasis(CHANNEL_RULES_VERSION, 49))
        assertTrue(runner.wantsSorting())
    }

    @Test
    fun theTablesAreReadOnceUntilADownload() = runTest {
        val runner = runner()
        repeat(3) { runner.wanted(ACCOUNT) }
        assertEquals(1, files.made.size)
        files.set("download", FileResult.Failed(SyncProblem.NO_ANSWER))
        runner.run(referenceStep) {}
        runner.wanted(ACCOUNT)
        assertEquals(listOf("channelReference", "download"), files.names())
    }

    @Test
    fun theReferenceIsWantedEveryWeekForNoAccount() = runTest {
        assertEquals(WantedStep(referenceStep, 7 * 24), runner().wanted(ACCOUNT).first())
    }

    @Test
    fun theReferenceIsDownloadedFromIptvOrg() = runTest {
        files.set("download", FileResult.Saved)
        runner().run(referenceStep) {}
        assertEquals(listOf("https://raw.githubusercontent.com/iptv-org/database/master/data/", folder), files.made.single().second)
    }

    @Test
    fun aFailedDownloadKeepsItsProblem() = runTest {
        files.set("download", FileResult.Failed(SyncProblem.HOST_REFUSED))
        assertEquals(StepResult.Failed(SyncProblem.HOST_REFUSED), runner().run(referenceStep) {})
    }

    @Test
    fun theRulesGetTodayAndTheSeries() = runTest {
        runner().run(sortStep) {}
        assertEquals(LocalDate.of(2001, 9, 9), rules.made.first { it.first == "clean" }.second[1])
        assertEquals(listOf("rawChannels", "seriesTitles", "saveChannels"), store.calls.names())
    }

    @Test
    fun aFullStorageFailsTheStepAndSortingStaysDue() = runTest {
        store.full = true
        val runner = runner()
        assertEquals(StepResult.Failed(SyncProblem.STORAGE_FULL), runner.run(sortStep) {})
        assertTrue(runner.wantsSorting())
    }

    @Test
    fun aRoundSortsAfterTheChannelsAndAgainAfterALateReference() = runTest {
        val load = InventedLoad()
        val runner = runner()
        store.changed = false
        files.set("download", FileResult.Saved)
        val reference = CompletableDeferred<Unit>()
        val order = mutableListOf<SyncStep>()
        val channels = object : StepRunner {
            override val steps = setOf(SyncStep.CHANNELS)
            override suspend fun wanted(account: AccountId) = listOf(WantedStep(step(SyncStep.CHANNELS), 24))
            override suspend fun run(step: DueStep, progress: (StepProgress) -> Unit): StepResult {
                order += step.step
                store.changed = true
                return StepResult.Done
            }
        }
        val sorting = object : StepRunner by runner {
            override suspend fun run(step: DueStep, progress: (StepProgress) -> Unit): StepResult {
                if (step.step == SyncStep.CHANNEL_REFERENCE) reference.await()
                order += step.step
                return runner.run(step, progress)
            }
        }
        val queue = RealSyncQueue(
            {
                SyncParts(
                    listOf(channels, sorting), { emptyList() }, load.jobs, FakeCatalogStore(load.lists),
                    { FakeGuideChoiceStore(load.choices) }, FakeSettings(load.settings), FakeAccountStore(load.accounts),
                    load.connections, load.clock,
                )
            },
            emptySet<Feature>(), backgroundScope, DailyRules(), ::WaitingRules, load.log,
        )
        backgroundScope.launch { queue.round(ACCOUNT, SyncQueue.Reason.FIRST_LOAD) }
        runCurrent()
        assertEquals(listOf(SyncStep.CHANNELS, SyncStep.SORT_CHANNELS), order)

        files.set("channelReference", reference(50))
        reference.complete(Unit)
        runCurrent()
        assertEquals(
            listOf(SyncStep.CHANNELS, SyncStep.SORT_CHANNELS, SyncStep.CHANNEL_REFERENCE, SyncStep.SORT_CHANNELS), order,
        )
        assertEquals(listOf(0L, 50L), made)
    }

    /** Remembers the last sorting, as the real store does. */
    private class SortedStore(private val fake: FakeTitleStore = FakeTitleStore()) : TitleStore by fake {
        val calls = fake.calls.apply {
            set("rawChannels", emptyList<Any>())
            set("seriesTitles", emptyList<Any>())
        }
        var changed = true
        var full = false
        var basis: SortBasis? = null

        fun sorted(last: SortBasis) {
            basis = last
            changed = false
        }

        override suspend fun sortingDue(account: AccountId, basis: SortBasis) = changed || basis != this.basis

        override suspend fun saveChannels(
            account: AccountId, basis: SortBasis, sorted: List<SortedChannel>,
            titles: List<ChannelTitle>,
        ): Written<Unit> {
            calls.done("saveChannels")
            if (full) return Written.StorageFull
            sorted(basis)
            return Written.Ok(Unit)
        }
    }
}
