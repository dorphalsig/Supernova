package app.suprnova.core.graph

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.screens.RealHomeViewModel
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app build Home from the real object? */
@RunWith(AndroidJUnit4::class)
class HomePartTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    private val models = mutableListOf<ViewModel>()

    @Before
    fun database() = graph.useComputerDatabase()

    @After
    fun stop() = graph.stopWork(models)

    @Test
    fun theGraphGivesTheRealViewModelOfHome() {
        val model = graph.homeViewModel()
        assertTrue(model is RealHomeViewModel)
        models += model as ViewModel
    }
}
