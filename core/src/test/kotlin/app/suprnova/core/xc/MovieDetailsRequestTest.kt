package app.suprnova.core.xc

import app.suprnova.core.common.ListType
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.connections.Permit
import app.suprnova.core.connections.RealConnections
import app.suprnova.core.parts.FakeServers
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread
import kotlinx.coroutines.CompletableDeferred
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The request for the details of a movie, against the fake provider. */
class MovieDetailsRequestTest : ServersTestBase() {
    private val lists = Files.createTempDirectory("lists").toFile()
    private val fakeServers = FakeServers().apply { calls.set("inUse", ServerAddress(ServerNumber(1), provider.address)) }

    private val api = RealXcApi(
        savedLogin = secrets::login,
        client = { client },
        servers = fakeServers,
        marks = { _, _ -> Marks { address -> "marked:" + address.substringAfterLast('/') } },
        allowTyped = { AutoCloseable {} },
        network = Dispatchers.IO,
        files = ListFiles(lists),
        playing = { false },
    )

    private suspend fun details(movie: Long, with: Permit = permit) =
        (api.movieDetails(with, account, movie) as ListResult.Complete).value

    @Test
    fun theMoviesOfTheFakeProvider() = runBlocking {
        val every = details(1015)
        assertTrue(listOf(every.plot, every.cast, every.genre, every.year, every.rating, every.picture, every.backdrop).none { it == null })
        assertEquals(6750, every.seconds)
        assertEquals("mkv", every.extension)
        assertEquals("marked:b15.png", every.backdrop)
        assertTrue(every.plot!!.length > 400)
        assertNull(details(1013).plot)
        assertNotNull(details(1013).cast)
        val none = details(1011)
        assertEquals(listOf(null, null, null, null), listOf(none.plot, none.year, none.seconds, none.extension))
        assertNull(details(1009).cast)
        assertEquals(5160, details(1007).seconds)
        assertNull(details(1005).plot)
        assertNull(details(1005).rating)
        assertNotNull(details(1005).cast)
        assertEquals(none, details(5))
        assertTrue("player_api.php get_vod_info" in provider.requests)
    }

    @Test
    fun anAnswerThatIsNoObjectIsAFault() = runBlocking {
        provider.fail(Fault.Html, Endpoint.DETAILS, times = 1)
        assertEquals(ListResult.Failed(SyncProblem.NOT_A_LIST), api.movieDetails(permit, account, 1015))
        provider.fail(Fault.Truncated, Endpoint.DETAILS, times = 1)
        assertEquals(ListResult.Failed(SyncProblem.BROKEN_OFF), api.movieDetails(permit, account, 1015))
    }

    /** An object with neither `info` nor `movie_data` would otherwise be kept as empty details. */
    @Test
    fun anObjectWithoutDetailsIsAFault() = runBlocking {
        for (fault in listOf(Fault.EmptyObject, Fault.UserInfo, Fault.OtherJson)) {
            provider.fail(fault, Endpoint.DETAILS, times = 1)
            assertEquals("$fault", ListResult.Failed(SyncProblem.NOT_A_LIST), api.movieDetails(permit, account, 1015))
        }
    }

    /** With a provider that counts these requests, the page takes the only connection from the daily list. */
    @Test
    fun itGoesOutOnScreenWhileAListIsRead() = runBlocking {
        val connections = RealConnections().apply { setLimit(account, 1, catalogCounts = false) }
        val list = connections.openForSync(account, onScreen = false)!!
        val reading = CompletableDeferred<Unit>()
        val goOn = CompletableDeferred<Unit>()
        val read = launch {
            api.readList(list, account, ListType.MOVIE, null) {
                reading.complete(Unit)
                goOn.await()
            }
        }
        reading.await()
        val screen = connections.openForSync(account, onScreen = true)!!
        assertNotNull(withTimeout(5_000) { details(1015, screen) }.plot)
        assertTrue(list.isOpen)
        goOn.complete(Unit)
        read.join()

        connections.setLimit(account, 1, catalogCounts = true)
        screen.close()
        val second = connections.openForSync(account, onScreen = false)!!
        val alone = connections.openForSync(account, onScreen = true)!!
        assertTrue(!second.isOpen && alone.isOpen)
        assertNotNull(details(1015, alone).plot)
    }

    @Test
    fun aCancelClosesTheConnection() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val asked = CompletableDeferred<Unit>()
            val closed = CompletableDeferred<Unit>()
            thread {
                server.accept().use { socket ->
                    val input = socket.getInputStream()
                    input.read()
                    asked.complete(Unit)
                    // No answer. The read ends when the client closes.
                    runCatching { while (input.read() >= 0) Unit }
                    closed.complete(Unit)
                }
            }
            client = client.newBuilder().readTimeout(java.time.Duration.ofSeconds(60)).build()
            permit.calls.set("requests", client)
            fakeServers.calls.set("inUse", ServerAddress(ServerNumber(1), "http://127.0.0.1:${server.localPort}"))
            runBlocking {
                val request = launch { api.movieDetails(permit, account, 1015) }
                withTimeout(5_000) { asked.await() }
                request.cancelAndJoin()
                withTimeout(5_000) { closed.await() }
            }
        }
    }
}
