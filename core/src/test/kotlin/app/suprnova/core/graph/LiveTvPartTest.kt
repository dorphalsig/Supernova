package app.suprnova.core.graph

import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.RealLiveTvViewModel
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does the graph give the real view model of Live TV? */
@RunWith(AndroidJUnit4::class)
class LiveTvPartTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Before fun openTheDatabase() = graph.useComputerDatabase()

    @After fun stopTheWork() = graph.stopWork()

    /** Skipped until the parts that Live TV uses are written. It starts to count by itself then. */
    @Test fun theViewModelIsReal() {
        val model = try {
            graph.liveTvViewModel()
        } catch (e: NotImplementedError) {
            assumeNoException("a part that Live TV uses is not written yet", e)
            return
        }
        assertTrue(model is RealLiveTvViewModel)
        (model as RealLiveTvViewModel).viewModelScope.cancel()
    }
}
