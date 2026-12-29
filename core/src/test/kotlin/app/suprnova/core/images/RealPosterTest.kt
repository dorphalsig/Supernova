package app.suprnova.core.images

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.Written
import app.suprnova.core.connections.RealConnections
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.hosts.Clients
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeHostList
import app.suprnova.core.storage.PictureFacts
import app.suprnova.core.storage.PictureStore
import app.suprnova.core.xc.Addresses
import app.suprnova.core.xc.Marks
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Call
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.GraphicsMode

private const val TITLE = "Paper Harbor"

/** Does a poster show its picture or its title, and does it ever keep a connection that a channel needs? */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class RealPosterTest {
    @get:Rule val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val account = AccountId(1)
    private val server = MockWebServer()
    private val connections = RealConnections()
    private val background = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private val hostCalls = Calls().apply { set("allowed", true) }
    private val cancelled = AtomicInteger()
    private val answered = AtomicInteger()
    private val client = OkHttpClient.Builder()
        .eventListener(object : EventListener() {
            override fun responseHeadersEnd(call: Call, response: okhttp3.Response) {
                answered.incrementAndGet()
            }

            override fun canceled(call: Call) {
                cancelled.incrementAndGet()
            }
        })
        .build()
    private var online = true
    private var now = 1_000_000L
    private val facts = mutableMapOf<String, Long>()
    private val loader = pictureLoader(context)

    private val pictures = object : PictureStore {
        override suspend fun facts(address: String) = facts[address]?.let { PictureFacts(it, null) }
        override suspend fun failed(address: String, at: Long): Written<Unit> = Written.Ok(Unit).also { facts[address] = at }
        override suspend fun saveDarkPlate(address: String, dark: Boolean): Written<Unit> = Written.Ok(Unit)
    }

    private val addresses = object : Addresses {
        override suspend fun marks(account: AccountId) = Marks { null }
        override suspend fun toRequest(account: AccountId, stored: String): HttpUrl? =
            stored.replace("http://{server}", server.url("").toString().trimEnd('/')).toHttpUrlOrNull()
    }

    private val device = object : DeviceFacts {
        override val type = DeviceType.TV
        override val languages: List<String> get() = listOf("en")
        override val country = "DE"
        override val totalMemory = 1L
        override val hasNetwork get() = online
        override val appVersion = "1"
    }

    private val poster = RealPoster(
        loader, addresses, FakeHostList(hostCalls),
        object : Clients {
            override fun client(purpose: ClientPurpose) = client.also { assertEquals(ClientPurpose.PICTURE, purpose) }
        },
        connections, pictures, device, { now }, Dispatchers.IO, background,
    )

    private val backdrop = RealBackdrop(poster)
    private var wide = false

    /** Null: the poster is not on the screen. */
    private var source by mutableStateOf<PosterSource?>(null)

    @Before
    fun start() {
        server.start()
        loader.empty()
        compose.setContent {
            source?.let {
                val size = Modifier.size(124.dp, 186.dp)
                if (wide) backdrop.Show(it, size) else poster.Show(it, size)
            }
        }
    }

    @After
    fun stop() {
        source = null
        compose.waitForIdle()
        background.cancel()
        loader.shutdown()
        server.close()
    }

    private fun show(address: String?) {
        source = PosterSource(account, address, TITLE)
        compose.waitForIdle()
    }

    private fun leave() {
        source = null
        compose.waitForIdle()
    }

    private fun outside(path: String = "/1.png") = server.url(path).toString()
    private val own = "http://{server}/own.png"

    private fun png(): MockResponse {
        val bytes = ByteArrayOutputStream()
        Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888).compress(Bitmap.CompressFormat.PNG, 100, bytes)
        return MockResponse.Builder().body(Buffer().write(bytes.toByteArray())).build()
    }

    /** An answer whose body never ends on its own. */
    private fun slow() = MockResponse.Builder().body("x".repeat(100)).throttleBody(1, 1, java.util.concurrent.TimeUnit.SECONDS).build()

    private fun answer(response: () -> MockResponse) {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = response()
        }
    }

    private fun waitFor(what: () -> Boolean) = compose.waitUntil(10_000, what)

    private fun titleShows() = compose.onNodeWithText(TITLE).assertExists()

    private fun pictureShows() = waitFor { compose.onAllNodes(androidx.compose.ui.test.hasText(TITLE)).fetchSemanticsNodes().isEmpty() }

    private fun requested() = waitFor { server.requestCount == 1 }

    /** True if a picture would get a connection now. */
    private fun free(): Boolean = connections.openForPicture(account)?.also { it.close() } != null

    @Test
    fun aPictureCoversTheTitle() {
        answer(::png)
        show(outside())
        pictureShows()
    }

    @Test
    fun aBackdropShowsItsPictureOrNothingByTheRulesOfThePoster() {
        wide = true
        show(null)
        compose.onNodeWithText(TITLE).assertDoesNotExist()
        assertEquals(0, server.requestCount)
        answer { MockResponse(code = 404) }
        val address = outside("/wide.png")
        show(address)
        waitFor { address in facts }
        compose.onNodeWithText(TITLE).assertDoesNotExist()
        leave()
        show(address)
        assertEquals(1, server.requestCount)
        answer(::png)
        show(own)
        waitFor { server.requestCount == 2 && loaderIsDone() }
        compose.onNodeWithText(TITLE).assertDoesNotExist()
        waitFor { free() }
    }

    @Test
    fun withoutAnAddressTheTitleShows() {
        show(null)
        titleShows()
        assertEquals(0, server.requestCount)
    }

    @Test
    fun after404TheTitleShowsAndTheAddressRests() {
        answer { MockResponse(code = 404) }
        val address = outside()
        show(address)
        waitFor { address in facts }
        titleShows()
        leave()
        show(address)
        titleShows()
        assertEquals(1, server.requestCount)
        // After its rest it is tried again.
        now += 7 * 24 * 60 * 60
        leave()
        show(address)
        waitFor { server.requestCount == 2 }
    }

    @Test
    fun whatIsNoPictureShowsTheTitleAndDoesNotStayInTheCache() {
        answer { MockResponse(body = "<html>not a picture</html>") }
        val address = outside()
        show(address)
        waitFor { address in facts }
        titleShows()
        facts.clear()
        answer(::png)
        leave()
        show(address)
        pictureShows()
    }

    @Test
    fun aHostThatIsNotAllowedIsNotAskedAndNothingIsSaved() {
        hostCalls.set("allowed", false)
        show(outside())
        waitFor { "allowed" in hostCalls.names() }
        titleShows()
        assertEquals(0, server.requestCount)
        assertEquals(emptyMap<String, Long>(), facts)
    }

    @Test
    fun switchedOffPicturesAlsoHideACachedOne() {
        answer(::png)
        show(outside())
        pictureShows()
        leave()
        hostCalls.set("allowed", false)
        show(outside())
        titleShows()
    }

    @Test
    fun aFailureWithoutNetworkIsNotSaved() {
        online = false
        answer { MockResponse(code = 500) }
        show(outside())
        requested()
        compose.waitForIdle()
        titleShows()
        assertEquals(emptyMap<String, Long>(), facts)
    }

    @Test
    fun aPictureOfTheOwnServerTakesAConnectionAndGivesItBack() {
        connections.setLimit(account, 1, catalogCounts = true)
        answer { MockResponse.Builder().body("x".repeat(100)).bodyDelay(1, java.util.concurrent.TimeUnit.SECONDS).build() }
        show(own)
        requested()
        assertEquals("one picture at a time", false, free())
        waitFor { own in facts }
        assertEquals(true, free())
    }

    @Test
    fun aStartingChannelTakesTheConnectionOfAPoster() {
        connections.setLimit(account, 1, catalogCounts = true)
        answer(::slow)
        show(own)
        requested()
        val playback = connections.openForPlayback(account)
        // The download ends long before the slow body would.
        waitFor { loaderIsDone() }
        titleShows()
        assertEquals("a lost connection is no fault of the picture", emptyMap<String, Long>(), facts)
        playback.close()
    }

    @Test
    fun whileAChannelHasTheOnlyConnectionNoPosterOfTheOwnServerAsks() {
        connections.setLimit(account, 1, catalogCounts = true)
        val playback = connections.openForPlayback(account)
        answer(::png)
        show(own)
        waitFor { "allowed" in hostCalls.names() }
        compose.waitForIdle()
        titleShows()
        assertEquals(0, server.requestCount)
        assertEquals(emptyMap<String, Long>(), facts)
        // It is tried again when it comes into view again.
        playback.close()
        leave()
        show(own)
        pictureShows()
    }

    @Test
    fun aPauseForAChannelThatDoesNotStartStopsPosters() {
        answer(::slow)
        show(own)
        requested()
        assertEquals(true, connections.pauseCatalog(account))
        waitFor { loaderIsDone() }
        leave()
        show(own)
        compose.waitForIdle()
        titleShows()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun aCachedPictureOfTheOwnServerNeedsNoConnection() {
        connections.setLimit(account, 1, catalogCounts = true)
        answer(::png)
        show(own)
        pictureShows()
        leave()
        connections.openForPlayback(account)
        show(own)
        pictureShows()
        assertEquals(1, server.requestCount)
    }

    @Test
    fun leavingTheScreenEndsTheRequest() {
        answer(::slow)
        show(outside())
        // The body is being read, which a cancel of the coroutine alone would not stop.
        waitFor { answered.get() == 1 }
        leave()
        waitFor { cancelled.get() > 0 && loaderIsDone() }
        assertEquals(emptyMap<String, Long>(), facts)
    }

    private fun loaderIsDone() = client.dispatcher.runningCallsCount() == 0
}
