package app.suprnova.core.xc

import app.suprnova.core.common.ListType
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.parts.FakeServers
import java.time.Duration
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import okio.BufferedSink
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

private const val CHANNELS = 60_000
private const val LIMIT = 30L * 1024 * 1024

/** Does reading a long list keep it out of the memory? The server writes it while it is read. */
class ListMemoryTest : ServersTestBase() {
    @get:Rule val folder = TemporaryFolder()

    // Long names, so that a list that is held as a whole needs far more than the limit.
    private val padding = "x".repeat(1_000)

    private val long = object : MockResponseBody {
        override val contentLength = -1L
        override fun writeTo(sink: BufferedSink) {
            sink.writeUtf8("[")
            for (id in 1..CHANNELS) {
                if (id > 1) sink.writeUtf8(",")
                sink.writeUtf8("""{"stream_id":$id,"num":$id,"name":"Invented $id $padding","category_id":"1","is_adult":"0"}""")
            }
            sink.writeUtf8("]")
        }
    }

    private fun used(): Long {
        repeat(2) { System.gc() }
        return Runtime.getRuntime().run { totalMemory() - freeMemory() }
    }

    @Test
    fun aListOf60000ChannelsNeedsAtMost30MegabytesMore() = runBlocking {
        MockWebServer().use { server ->
            server.dispatcher = object : Dispatcher() {
                // Without a length the answer ends with the connection.
                override fun dispatch(request: RecordedRequest) = MockResponse.Builder().body(long)
                    .removeHeader("Content-Length").removeHeader("Transfer-Encoding")
                    .onResponseEnd(SocketEffect.ShutdownConnection).build()
            }
            server.start()
            // Longer than in the other tests, because the collector runs between the batches.
            client = client.newBuilder().readTimeout(Duration.ofSeconds(30)).build()
            permit.calls.set("requests", client)
            val fakeServers = FakeServers()
            fakeServers.calls.set("inUse", ServerAddress(ServerNumber(1), server.url("/").toString()))
            val api = RealXcApi(
                secrets::login, { client }, fakeServers, { _, _ -> Marks { it } }, { AutoCloseable {} }, Dispatchers.IO,
                ListFiles(folder.root), { false },
            )
            val before = used()
            var most = 0L
            var read = 0
            val result = api.readList(permit, account, ListType.LIVE, null) {
                read += it.size
                most = maxOf(most, used() - before)
            }
            assertEquals("$result", CHANNELS, (result as? ListResult.Complete)?.value?.delivered)
            assertEquals(CHANNELS, read)
            assertTrue("$most bytes more", most < LIMIT)
        }
    }
}
