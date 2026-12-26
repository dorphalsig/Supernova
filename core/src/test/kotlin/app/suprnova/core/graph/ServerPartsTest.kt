package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.Written
import app.suprnova.core.common.RealTypedAddress
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.storage.Account
import app.suprnova.core.xc.RealAddresses
import app.suprnova.core.xc.RealServers
import app.suprnova.core.xc.RealXcApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the graph give the real classes, and does the server memory keep its data in the account store? */
@RunWith(AndroidJUnit4::class)
class ServerPartsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    private val store = FakeAccountStore()
    private val memory = RealServerMemory { store }
    private val id = AccountId(1)

    @Test
    fun graphGivesTheRealServerParts() {
        assertTrue(graph.servers is RealServers)
        assertTrue(graph.serverMemory is RealServerMemory)
        assertTrue(graph.xcApi is RealXcApi)
        assertTrue(graph.addresses is RealAddresses)
        assertTrue(graph.typedAddress is RealTypedAddress)
    }

    @Test
    fun theAddressesAreThoseOfTheAccount() = runTest {
        val addresses = listOf(ServerAddress(ServerNumber(1), "http://one.example"))
        store.calls.set("account", flowOf(Account(id, "a", 0, AccountStatus.entries.first(), null, 1, true, true, false, null, addresses)))
        assertEquals(addresses, memory.servers(id))
        store.calls.set("account", flowOf(null))
        assertEquals(emptyList<ServerAddress>(), memory.servers(id))
    }

    @Test
    fun theAddressThatWorkedIsStored() = runTest {
        store.calls.set("lastWorked", ServerNumber(2))
        assertEquals(ServerNumber(2), memory.lastWorked(id))
        store.calls.set("saveWorked", Written.StorageFull)
        memory.worked(id, ServerNumber(2))
        assertEquals("saveWorked" to listOf<Any?>(id, ServerNumber(2)), store.calls.made.last())
    }
}
