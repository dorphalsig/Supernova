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

    @Test
    fun sportRulesReadTheShippedTable() {
        assertEquals(Sport.TENNIS, graph.sportRules.find("Wimbledon", emptyList(), "", null, ""))
    }
}
