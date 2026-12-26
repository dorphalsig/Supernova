package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.profiles.RealGate
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the graph give the real PIN guard? */
@RunWith(AndroidJUnit4::class)
class GatePartTest {
    @Test
    fun graphGivesTheRealGate() {
        assertTrue(CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet()).gate is RealGate)
    }
}
