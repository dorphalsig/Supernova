package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Sport
import app.suprnova.core.images.LetterLogo
import app.suprnova.core.publicfiles.RealPublicFiles
import app.suprnova.core.sync.ListSteps
import app.suprnova.core.sync.SortSteps
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Can the app start with the graph while most parts are not written yet? */
@RunWith(AndroidJUnit4::class)
class CoreGraphTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Test
    fun whatTheStartNeedsIsThere() {
        assertNotNull(graph.viewModels)
        graph.dailyWork.schedule()
        assertEquals(LetterLogo, graph.channelLogo)
        assertEquals(emptyList<Any>(), graph.guideSteps + graph.cleanupStep)
        assertTrue(graph.sortSteps.single() is SortSteps)
        assertTrue(graph.listSteps.single() is ListSteps)
        assertTrue(graph.publicFiles is RealPublicFiles)
    }

    /** A part that is not written yet has a stand-in. What a computer does not have, such as a key store, may fail here. */
    @Test
    fun noPartThrowsBecauseItIsNotWritten() {
        val parts = CoreGraph::class.java.methods.filter { it.name.startsWith("get") && it.parameterCount == 0 && it.name != "getClass" }
        assertTrue(parts.any { it.name == "getProgramStore" })
        val missing = parts.filter { part ->
            val error = runCatching { part.invoke(graph) }.exceptionOrNull()
            generateSequence(error) { it.cause }.any { it is NotImplementedError }
        }
        assertEquals(emptyList<String>(), missing.map { it.name })
    }

    @Test
    fun sportRulesReadTheShippedTable() {
        assertEquals(Sport.TENNIS, graph.sportRules.find("Wimbledon", emptyList(), "", null, ""))
    }

    @Test
    fun sportRulesReadTheShippedTable() {
        assertEquals(Sport.TENNIS, graph.sportRules.find("Wimbledon", emptyList(), "", null, ""))
    }
}
