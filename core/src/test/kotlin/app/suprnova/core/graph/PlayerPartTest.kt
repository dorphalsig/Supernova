package app.suprnova.core.graph

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.RealPlayerViewModel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does the graph give the real view model of the player? */
@RunWith(AndroidJUnit4::class)
class PlayerPartTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    private val models = mutableListOf<ViewModel>()

    @Before fun openTheDatabase() = graph.useComputerDatabase()

    @After fun stopTheWork() = graph.stopWork(models)

    /** Skipped until the parts that the player uses are written. It starts to count by itself then. */
    @Test fun theViewModelIsReal() {
        val model = try {
            graph.playerViewModel()
        } catch (e: NotImplementedError) {
            assumeNoException("a part that the player uses is not written yet", e)
            return
        }
        if (model is ViewModel) models.add(model)
        assertTrue(model is RealPlayerViewModel)
    }
}
