package app.suprnova.core.xc

import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.StartLimit
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Login
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.VaultResult
import app.suprnova.core.parts.FakeServers
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import java.io.File
import java.nio.file.Files
import java.util.zip.GZIPInputStream
import kotlin.time.Duration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** [RealXcApi] against the fake provider, with fakes for everything else. */
class RealXcApiTest : ServersTestBase() {
    @get:Rule val folder = TemporaryFolder()

    private val fakeServers = FakeServers()
    private val entries = mutableListOf<ProviderEntry>()
    private var marksMade = 0
    private val lists = Files.createTempDirectory("lists").toFile()
    @Volatile private var playing = false

    init {
        use(provider.address)
    }

    private val api = RealXcApi(
        savedLogin = secrets::login,
        client = { client },
        servers = fakeServers,
        marks = { _, _ ->
            marksMade++
            Marks { address -> "marked:" + address.substringAfterLast('/') }
        },
        allowTyped = { address ->
            typed += "open $address"
            AutoCloseable { typed += "close $address" }
        },
        network = Dispatchers.IO,
        files = ListFiles(lists),
        playing = { playing },
    )

    private fun use(url: String) = fakeServers.calls.set("inUse", ServerAddress(ServerNumber(1), url))

    private fun doubts() = fakeServers.calls.made.filter { it.first == "noAnswer" }.map { it.second[2] as Boolean }

    private suspend fun read(type: ListType = ListType.LIVE, category: String? = null) =
        api.readList(permit, account, type, category) { entries += it }

    private fun <T> value(result: ListResult<T>): T = (result as ListResult.Complete).value

    private suspend fun problem() = (read() as ListResult.Failed).problem

    @Test
    fun theListsOfTheThreeTypes() = runBlocking {
        val live = value(read())
        assertEquals(40, live.delivered)
        assertEquals((1L..40L).toList(), live.ids.toList())
        assertEquals("marked:1.png", entries.first().picture)
        assertTrue(entries.last().isRadio)
        assertEquals("prepared once for 40 pictures", 1, marksMade)
        entries.clear()
        assertEquals(16, value(read(ListType.MOVIE)).delivered)
        assertEquals("mp4", entries.first().extension)
        entries.clear()
        assertEquals(8, value(read(ListType.SERIES)).delivered)
        assertEquals(1740596715L, entries.first().added)
    }

    @Test
    fun oneCategory() = runBlocking {
        val summary = value(read(category = "4"))
        assertEquals(listOf(39L), summary.ids.toList())
        assertEquals(listOf("4"), entries.single().categories)
    }

    @Test
    fun brokenEntriesAreSkippedOrReadAsTheTableSays() = runBlocking {
        provider.brokenEntries = true
        val summary = value(read())
        // Without ID, with an unreadable one and no object.
        assertEquals(4, summary.skipped)
        assertTrue(summary.hadUnreadableId)
        assertTrue(9002L in summary.ids)
        assertFalse(entries.any { it.id == 9002L })
        assertEquals(listOf("Broken first of a double ID", "Broken second of a double ID"), entries.filter { it.id == 9005L }.map { it.name })
    }

    @Test
    fun categories() = runBlocking {
        provider.brokenEntries = true
        val categories = value(api.categories(permit, account, ListType.LIVE))
        assertEquals(CategoryEntry("1", "DE | General"), categories.first())
        assertEquals(CategoryEntry("98", "98"), categories.last())
        assertEquals(5, categories.size)
    }

    @Test
    fun categoriesAtATypedAddress() = runBlocking {
        val typedLogin = LoginSource.Typed(login)
        assertEquals(2, value(api.categoriesAt(permit, provider.address, typedLogin, ListType.MOVIE)).size)
        assertEquals(1, value(api.categoriesAt(permit, provider.address, LoginSource.Saved(account), ListType.SERIES)).size)
        assertEquals("close ${provider.address}", typed.last())
        assertEquals(4, typed.size)
        provider.fail(Fault.Status(500))
        assertEquals(ListResult.Failed(SyncProblem.REFUSED), api.categoriesAt(permit, provider.address, typedLogin, ListType.LIVE))
        assertEquals(emptyList<Boolean>(), doubts())
    }

    @Test
    fun anUnreadableLogin() = runBlocking {
        secrets.calls.set("login", VaultResult.Unreadable)
        assertEquals(SyncProblem.LOGIN_UNREADABLE, problem())
        assertNull(api.liveAddress(account, 1, address(1, provider.address), StreamFormat.TS))
        assertNull(api.movieAddress(account, 1, address(1, provider.address), "mkv"))
    }

    @Test
    fun codes() = runBlocking {
        val expected = mapOf(
            401 to SyncProblem.REFUSED, 403 to SyncProblem.REFUSED, 404 to SyncProblem.REFUSED,
            429 to SyncProblem.TOO_MANY_REQUESTS, 503 to SyncProblem.REFUSED,
        )
        for ((code, result) in expected) {
            provider.fail(Fault.Status(code), times = 1)
            assertEquals("$code", result, problem())
        }
        // Only the server error puts the address in doubt.
        assertEquals(listOf(true), doubts())
    }

    @Test
    fun answersOfAnotherForm() = runBlocking {
        for (fault in listOf(Fault.Html, Fault.OtherJson, Fault.UserInfo)) {
            provider.fail(fault, times = 1)
            assertEquals("$fault", SyncProblem.NOT_A_LIST, problem())
        }
        assertEquals(listOf(true, true, true), doubts())
        provider.fail(Fault.EmptyObject, times = 1)
        assertEquals(0, value(read()).delivered)
    }

    @Test
    fun aWholeListGivesItsTotalAndLeavesNoFile() = runBlocking {
        val found = mutableListOf<Pair<Int, Boolean>>()
        api.readList(permit, account, ListType.LIVE, null, { count, complete -> found += count to complete }) {}
        assertEquals(40 to true, found.last())
        assertEquals(1, found.count { it.second })
        provider.fail(Fault.BreakOff, Endpoint.LIVE, times = 1)
        found.clear()
        api.readList(permit, account, ListType.LIVE, null, { count, complete -> found += count to complete }) {}
        assertTrue("no total of half a list", found.none { it.second })
        runCatching { api.readList(permit, account, ListType.LIVE, null) { throw IllegalStateException("full") } }
        assertEquals(0, lists.list()!!.size)
    }

    @Test
    fun withoutRoomForTheFileTheStorageIsFull() = runBlocking {
        lists.delete()
        lists.writeText("no folder")
        assertEquals(SyncProblem.STORAGE_FULL, problem())
        assertEquals("no fault of the server", emptyList<Boolean>(), doubts())
    }

    @Test
    fun onlyTheBeginOfAWholeListMayTakeLong() = runBlocking {
        val startLimits = mutableListOf<Duration?>()
        permit.calls.set("requests", Call.Factory { request ->
            startLimits += request.tag(StartLimit::class.java)?.time
            client.newCall(request)
        })
        read()
        read(category = "1")
        assertEquals(listOf(Tunables.LIST_START_LIMIT, null), startLimits)
    }

    @Test
    fun answersThatStopInTheMiddle() = runBlocking {
        for (fault in listOf(Fault.Truncated, Fault.BreakOff, Fault.Stall)) {
            provider.fail(fault, Endpoint.LIVE, times = 1)
            assertEquals("$fault", SyncProblem.BROKEN_OFF, problem())
        }
        assertEquals(emptyList<Boolean>(), doubts())
    }

    @Test
    fun noAnswerWithAndWithoutAConnection() = runBlocking {
        for (url in listOf(provider.refusedAddress, provider.unknownNameAddress, provider.untrustedAddress)) {
            use(url)
            assertEquals(url, SyncProblem.NO_ANSWER, problem())
        }
        use(provider.address)
        provider.fail(Fault.Silence, times = 1)
        assertEquals(SyncProblem.NO_ANSWER, problem())
        assertEquals(listOf(false, false, false, true), doubts())
    }

    @Test
    fun aRefusedHost() = runBlocking {
        refusedHost = "localhost"
        provider.fail(Fault.Redirect())
        assertEquals(SyncProblem.HOST_REFUSED, problem())
        refusedHost = "127.0.0.1"
        assertEquals(SyncProblem.HOST_REFUSED, problem())
    }

    @Test
    fun aClosedPermit() = runBlocking {
        permit.calls.set("isOpen", false)
        provider.fail(Fault.BreakOff)
        assertEquals(SyncProblem.INTERRUPTED, problem())
    }

    @Test
    fun aCancelEndsAStalledReadAtOnce() = runBlocking {
        client = client.newBuilder().readTimeout(java.time.Duration.ofSeconds(60)).build()
        permit.calls.set("requests", client)
        provider.fail(Fault.Stall, Endpoint.LIVE)
        val started = System.nanoTime()
        val job = launch { read() }
        delay(500)
        job.cancelAndJoin()
        assertTrue((System.nanoTime() - started) / 1_000_000 < 10_000)
    }

    @Test
    fun anErrorOfTheReceiverIsNotCaught() = runBlocking {
        val error = runCatching { api.readList(permit, account, ListType.LIVE, null) { throw IllegalStateException("full") } }
        assertEquals("full", error.exceptionOrNull()?.message)
    }

    @Test
    fun theShortGuide() = runBlocking {
        provider.brokenEntries = true
        val guide = value(api.shortGuide(permit, account, 3, 4))
        assertEquals(4, guide.size)
        assertEquals("stream:3", guide.first().xmltvId)
        assertEquals("An invented program.", guide.first().description)
        assertEquals(3600, guide.first().stop - guide.first().start)
        provider.fail(Fault.OtherJson, times = 1)
        assertEquals(ListResult.Failed(SyncProblem.NOT_A_LIST), api.shortGuide(permit, account, 3, 4))
        provider.fail(Fault.Truncated, times = 1)
        assertEquals(ListResult.Failed(SyncProblem.BROKEN_OFF), api.shortGuide(permit, account, 3, 4))
    }

    @Test
    fun theGuideFile() = runBlocking {
        val target = File(folder.root, "guide/file")
        value(api.guideFile(permit, account, target))
        assertTrue(target.readText().endsWith("</tv>"))
        provider.gzipGuide = true
        value(api.guideFile(permit, account, target))
        assertTrue(GZIPInputStream(target.inputStream()).reader().readText().endsWith("</tv>"))
        for ((fault, result) in listOf(Fault.Html to SyncProblem.NOT_A_LIST, Fault.BreakOff to SyncProblem.BROKEN_OFF)) {
            provider.fail(fault, times = 1)
            assertEquals(ListResult.Failed(result), api.guideFile(permit, account, target))
            assertFalse(target.exists())
        }
        // A folder can't be written as a file.
        assertEquals(ListResult.Failed(SyncProblem.STORAGE_FULL), api.guideFile(permit, account, folder.newFolder()))
    }

    @Test
    fun theLiveAddress() = runBlocking {
        secrets.calls.set("login", VaultResult.Ok(Login("a b", "c/d?")))
        val server = address(1, "http://provider.example:8080")
        val ts = api.liveAddress(account, 7, server, StreamFormat.TS)!!
        assertEquals("http://provider.example:8080/live/a%20b/c%2Fd%3F/7.ts", ts.url.toString())
        assertFalse(ts.isHls)
        val hls = api.liveAddress(account, 7, server, StreamFormat.HLS)!!
        assertTrue(hls.isHls && hls.url.toString().endsWith("/7.m3u8"))
    }

    @Test
    fun theAddressOfAMovie() = runBlocking {
        secrets.calls.set("login", VaultResult.Ok(Login("a b", "c/d?")))
        val server = address(1, "http://provider.example:8080")
        val movie = api.movieAddress(account, 7, server, "mkv")!!
        assertEquals("http://provider.example:8080/movie/a%20b/c%2Fd%3F/7.mkv", movie.url.toString())
        assertFalse(movie.isHls)
        assertEquals("stream", "$movie")
        assertTrue(api.movieAddress(account, 7, server, null)!!.url.toString().endsWith("/7.mp4"))
    }
}
