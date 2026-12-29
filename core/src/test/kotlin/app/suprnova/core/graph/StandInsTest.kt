package app.suprnova.core.graph

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.SyncStep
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

/** Does the graph give an object for everything, and do the stand-ins do no harm? */
@RunWith(AndroidJUnit4::class)
class StandInsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    private val models = mutableListOf<ViewModel>()

    @Before fun openDatabase() = graph.useComputerDatabase()

    @After fun stop() = graph.stopWork(models)

    @Test
    fun everyPartAndViewModelCanBeCreated() {
        val creators = CoreGraph::class.java.declaredMethods
            .filter { it.parameterCount == 0 && (it.name.startsWith("get") || it.name.endsWith("ViewModel")) }
        assertTrue(creators.size > 50)
        for (creator in creators) {
            val made = try {
                creator.invoke(graph)
            } catch (e: InvocationTargetException) {
                throw AssertionError("${creator.name} cannot be created", e.cause)
            }
            if (made is ViewModel) models.add(made)
            assertNotNull(creator.name, made)
            // RealViewModels keeps them as ViewModel.
            if (creator.name.endsWith("ViewModel")) assertTrue(creator.name, made is ViewModel)
        }
    }

    @Test
    fun sortingGoesOnWithoutAChannelReference() = runBlocking {
        val sorting = DueStep(AccountId(1), SyncStep.SORT_CHANNELS)
        assertEquals(StepResult.Done, graph.sortSteps.single().run(sorting) {})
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
    fun theGuideStoresAreEmpty() = runBlocking {
        val account = AccountId(1)
        assertEquals(emptyList<String>(), graph.guideStore.publicFiles())
        assertEquals(emptySet<String>(), graph.guideChoiceStore.filesInUse(account))
    }
}
