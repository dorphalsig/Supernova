package app.suprnova.core.graph

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.SyncStep
import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.screens.PinState
import app.suprnova.core.storage.DueStep
import app.suprnova.core.sync.StepResult
import java.lang.reflect.InvocationTargetException
import java.time.LocalDate
import java.time.ZoneOffset
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** These parts have their own tasks, which run now. The exception goes with the last of them. */
private val BEING_WRITTEN = listOf("RealAddresses", "RealTypedAddress", "RealProgramStore")

/** Does the graph give an object for everything, and do the stand-ins do no harm? */
@RunWith(AndroidJUnit4::class)
class StandInsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Before fun openDatabase() = graph.useComputerDatabase()

    @After fun stop() = graph.stopWork()

    @Test
    fun everyPartAndViewModelCanBeCreated() {
        val creators = CoreGraph::class.java.declaredMethods
            .filter { it.parameterCount == 0 && (it.name.startsWith("get") || it.name.endsWith("ViewModel")) }
        assertTrue(creators.size > 50)
        for (creator in creators) {
            val made = try {
                creator.invoke(graph)
            } catch (e: InvocationTargetException) {
                val cause = e.cause
                if (cause is NotImplementedError && BEING_WRITTEN.any { it in cause.message.orEmpty() }) continue
                throw AssertionError("${creator.name} cannot be created", cause)
            }
            assertNotNull(creator.name, made)
            // RealViewModels keeps them as ViewModel.
            if (creator.name.endsWith("ViewModel")) assertTrue(creator.name, made is ViewModel)
        }
    }

    @Test
    fun theReferenceStepHasNothingToDoAndSortingGoesOn() = runBlocking {
        val runner = graph.sortSteps.single()
        val account = AccountId(1)
        assertEquals(StepResult.Done, runner.run(DueStep(null, SyncStep.CHANNEL_REFERENCE)) {})
        assertEquals(StepResult.Done, runner.run(DueStep(account, SyncStep.SORT_CHANNELS)) {})
    }

    @Test
    fun channelsAreSortedWithoutPublicFilesAndSportRules() {
        val rules = graph.channelRulesMaker.make(ChannelReference.EMPTY)
        val raw = listOf("US: Example Sports HD", "US: Example News").mapIndexed { index, name ->
            RawChannel(ListingId(index + 1L), name, "US SPORTS", index + 1, null, isRadio = false, providerAdult = false)
        }

        val titles = rules.titles(rules.sort(rules.clean(raw, LocalDate.of(2026, 1, 1), ZoneOffset.UTC), emptyList()))

        assertEquals(2, titles.size)
    }

    @Test
    fun leavingStopsAndAnswersStop() {
        assertEquals(LeaveAction.STOP, graph.leaving.leave(pipAllowed = true))
        graph.leaving.hidden()
        graph.leaving.windowClosed()
    }

    @Test
    fun thePinPromptAcceptsNothing() {
        val pin = graph.pinViewModel()
        pin.open(Purpose.SETTINGS)
        pin.enter("0000")

        assertEquals(PinState.Enter(wrong = false), pin.state.value)
    }

    @Test
    fun theSettingsSayNotBuiltYet() {
        val settings = graph.settingsViewModel()
        settings.open()

        assertEquals(R.string.common_not_built, settings.state.value.message?.id)
    }

    @Test
    fun theGuideStoresAreEmpty() = runBlocking {
        val account = AccountId(1)
        assertEquals(emptyList<String>(), graph.guideStore.publicFiles())
        assertEquals(emptySet<String>(), graph.guideChoiceStore.filesInUse(account))
        assertEquals(emptyList<Any>(), graph.publicFiles.guideSources())
    }
}
