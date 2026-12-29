package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.VaultResult
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeServerMemory
import app.suprnova.core.secrets.SecretReader
import app.suprnova.core.xc.ListResult
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val OLD_USER = "zebrafjord"
private const val OLD_PASSWORD = "quokkamoss"

/** Does the graph give the provider's answers the marks of the login that asked for them? */
@RunWith(AndroidJUnit4::class)
class XcApiPartTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
    private val server = MockWebServer()
    private val account = AccountId(1)

    @Volatile private var saved = Login(OLD_USER, OLD_PASSWORD)

    private val address get() = "http://127.0.0.1:${server.port}"
    private val picture get() = "$address/images/$OLD_USER/$OLD_PASSWORD/1.png"

    @Before fun prepare() {
        graph.useComputerDatabase()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                // A new login is saved while the answer is on its way.
                saved = Login("viewer-two", "secret-two")
                val body = if (request.url.queryParameter("action") == "get_vod_info") {
                    """{"info":{"movie_image":"$picture"},"movie_data":{"stream_id":1}}"""
                } else {
                    """[{"stream_id":1,"name":"Sample","category_id":"1","stream_icon":"$picture"}]"""
                }
                return MockResponse.Builder().body(body).build()
            }
        }
        server.start()
        replacePart("secretReader", object : SecretReader {
            override suspend fun login(account: AccountId) = VaultResult.Ok(saved)
        })
        val addresses = listOf(ServerAddress(ServerNumber(1), address))
        replacePart("serverMemory", FakeServerMemory(Calls().apply {
            set("servers", addresses)
            set("lastWorked", null as ServerNumber?)
        }))
    }

    @After fun end() {
        graph.stopWork()
        graph.database.close()
        server.close()
    }

    @Test fun aListHoldsNoPartOfTheLoginThatItsRequestWasSentWith() = runBlocking<Unit> {
        val pictures = mutableListOf<String?>()
        graph.hostList.allowTyped(address).use {
            graph.connections.openForSync(account, onScreen = true)!!.use { permit ->
                graph.xcApi.readList(permit, account, ListType.MOVIE, null) { batch -> pictures += batch.map { it.picture } }
            }
        }
        assertEquals(listOf("http://{server}/images/{u}/{p}/1.png"), pictures)
    }

    @Test fun theDetailsOfAMovieHoldNoPartOfIt() = runBlocking<Unit> {
        val details = graph.hostList.allowTyped(address).use {
            graph.connections.openForSync(account, onScreen = true)!!.use { permit -> graph.xcApi.movieDetails(permit, account, 1) }
        }
        assertEquals("http://{server}/images/{u}/{p}/1.png", (details as ListResult.Complete).value.picture)
    }

    private fun replacePart(name: String, part: Any) =
        CoreGraph::class.java.getDeclaredField("$name\$delegate").apply { isAccessible = true }.set(graph, lazyOf(part))
}
