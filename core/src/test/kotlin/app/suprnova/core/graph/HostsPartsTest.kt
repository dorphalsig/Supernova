package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.hosts.RealClients
import app.suprnova.core.hosts.RealHostList
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HostsPartsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), setOf("guide.example.test"))

    @Test
    fun theGraphGivesTheClientsAndTheHostList() {
        assertTrue(graph.clients is RealClients)
        assertTrue(graph.hostList is RealHostList)
        assertEquals(listOf("guide.example.test"), graph.hostList.publicHosts)
    }
}
