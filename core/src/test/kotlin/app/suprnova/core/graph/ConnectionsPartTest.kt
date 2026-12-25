package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.connections.RealConnections
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Do all parts of the app share the one object that keeps the limit? */
@RunWith(AndroidJUnit4::class)
class ConnectionsPartTest {
    @Test
    fun theGraphGivesOneRealObject() {
        val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
        assertTrue(graph.connections is RealConnections)
        assertSame(graph.connections, graph.connections)
    }
}
