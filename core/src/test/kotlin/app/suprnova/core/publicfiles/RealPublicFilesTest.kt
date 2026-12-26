package app.suprnova.core.publicfiles

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealReferenceReader
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.hosts.Clients
import java.io.File
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** The columns that the reader needs, and one row for each table. */
private val TABLES = mapOf(
    "channels" to "id,name,alt_names,country,categories,is_nsfw,closed,replaced_by\nOne.de,One,,DE,news,FALSE,,",
    "feeds" to "channel,id,name,alt_names,is_main,broadcast_area\nOne.de,SD,SD,,TRUE,c/DE",
    "logos" to "channel,feed,in_use,format,url\nOne.de,,TRUE,PNG,https://example.test/one.png",
    "regions" to "code,countries\nEUR,DE",
    "countries" to "name,code\nGermany,DE",
    "cities" to "country,subdivision,code,name\nDE,,DEBER,Berlin",
    "subdivisions" to "country,code,name,parent\nDE,DE-BE,Berlin,",
)

@RunWith(AndroidJUnit4::class)
class RealPublicFilesTest {
    @get:Rule val temporary = TemporaryFolder()

    private val answers = mutableMapOf<String, MockResponse>()
    private val server = MockWebServer().apply {
        dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse =
                answers[request.url.encodedPath.substringAfterLast('/')] ?: MockResponse(code = 404)
        }
        start()
    }
    private var refuse: String? = null
    private val purposes = mutableListOf<ClientPurpose>()
    private val client = OkHttpClient.Builder()
        .callTimeout(10, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .addInterceptor {
            if (refuse?.let(it.request().url.encodedPath::endsWith) == true) {
                throw HostRefusedException(HostRefusedException.Reason.NOT_ALLOWED)
            }
            it.proceed(it.request())
        }
        .build()
    private var sources = ""
    private val files = RealPublicFiles(
        object : Clients {
            override fun client(purpose: ClientPurpose): OkHttpClient = client.also { purposes.add(purpose) }
        },
        RealReferenceReader(),
        { sources.byteInputStream() },
        Dispatchers.IO,
    )
    private val address get() = server.url("/data/").toString()
    private val folder get() = File(temporary.root, "files/reference")

    @After
    fun stop() = server.close()

    private fun serve(name: String = "One") {
        TABLES.forEach { (table, text) -> answers["$table.csv"] = MockResponse(body = text.replace(",One,", ",$name,")) }
    }

    private fun download() = runBlocking { files.download(address, folder) }

    private fun name() = runBlocking { files.channelReference(folder)?.channels?.single()?.name }

    private fun assertOnlyTheFolder() = assertEquals(listOf("reference"), folder.parentFile?.list()?.toList())

    @Test
    fun theSevenTablesArriveTogetherAndKeepTheirVersion() {
        assertNull(name())
        serve()
        assertEquals(FileResult.Saved, download())
        assertEquals(TABLES.keys.map { "db_$it.csv" }.sorted(), folder.list()?.sorted())
        assertEquals(List(7) { ClientPurpose.PUBLIC_FILE }, purposes)
        val first = runBlocking { files.channelReference(folder)!!.version }
        assertTrue(first > 0)
        assertEquals(first, runBlocking { files.channelReference(folder)!!.version })
        serve("Two")
        assertEquals(FileResult.Saved, download())
        assertEquals("Two", name())
        assertOnlyTheFolder()
    }

    @Test
    fun aBrokenOrIncompleteDownloadKeepsTheOldTables() {
        serve()
        download()
        val whole = TABLES.getValue("subdivisions")
        val faults = mapOf(
            MockResponse(code = 404) to SyncProblem.REFUSED,
            MockResponse(code = 429) to SyncProblem.TOO_MANY_REQUESTS,
            MockResponse.Builder().body(whole).onResponseStart(SocketEffect.ShutdownConnection).build() to SyncProblem.NO_ANSWER,
            MockResponse.Builder().body(whole.repeat(1000)).onResponseBody(SocketEffect.ShutdownConnection).build()
                to SyncProblem.BROKEN_OFF,
            MockResponse(body = "country,code,name\nDE,DE-BE,Berlin") to SyncProblem.BAD_FILE,
        )
        for ((answer, problem) in faults) {
            serve("Two")
            answers["subdivisions.csv"] = answer                            // the last table, so the others arrived
            assertEquals(FileResult.Failed(problem), download())
            assertEquals("One", name())
            assertOnlyTheFolder()
        }
    }

    @Test
    fun tablesLeftAsideByAStoppedExchangeAreReadAgain() {
        serve()
        download()
        folder.renameTo(File("${folder.path}.old"))
        assertEquals("One", name())
        assertOnlyTheFolder()
    }

    @Test
    fun aRefusedHostIsTheResultAndNothingElseHappens() {
        refuse = "channels.csv"
        serve()
        assertEquals(FileResult.Failed(SyncProblem.HOST_REFUSED), download())
        assertEquals(0, server.requestCount)
        assertEquals(emptyList<String>(), folder.parentFile?.list().orEmpty().toList())
    }

    @Test
    fun aSingleFileIsReplacedOnlyByACompleteOne() {
        val target = File(temporary.root, "guide/de.xml.gz")
        val file = server.url("/de.xml.gz").toString()
        answers["de.xml.gz"] = MockResponse(body = "first")
        assertEquals(FileResult.Saved, runBlocking { files.download(file, target) })
        answers["de.xml.gz"] = MockResponse.Builder().body("second".repeat(10_000))
            .onResponseBody(SocketEffect.ShutdownConnection).build()
        assertEquals(FileResult.Failed(SyncProblem.BROKEN_OFF), runBlocking { files.download(file, target) })
        assertEquals("first", target.readText())
        assertEquals(listOf("de.xml.gz"), target.parentFile?.list()?.toList())
    }

    @Test
    fun aFullStorageIsReported() {
        val blocked = temporary.newFile("blocked")                         // a file where a folder is needed
        serve()
        assertEquals(FileResult.Failed(SyncProblem.STORAGE_FULL), runBlocking { files.download(address, File(blocked, "reference")) })
    }

    @Test(timeout = 10_000)
    fun aCancelEndsTheDownloadAndKeepsNothing() = runBlocking {
        answers["channels.csv"] = MockResponse.Builder().body("x".repeat(100)).throttleBody(1, 1, TimeUnit.SECONDS).build()
        val job = launch(Dispatchers.IO) { files.download(address, folder) }   // takeRequest blocks this thread
        server.takeRequest()
        job.cancelAndJoin()
        assertEquals(emptyList<String>(), folder.parentFile?.list().orEmpty().toList())
    }

    @Test
    fun theShippedGuideSourcesAreRead() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        sources = context.assets.open("guide-sources.json").bufferedReader().use { it.readText() }
        val read = files.guideSources()
        assertEquals(38, read.size)                                        // 39 lines, one is off
        assertTrue(read.none { it.id == "iptv-epg-us" })
        assertEquals(4, read.count { it.platform != null })
    }

    @Test
    fun faultyLinesOfTheGuideSourcesAreIgnored() = runBlocking {
        fun line(id: String, more: String = "", priority: Int = 2) =
            """{"id":"$id","scope":"c:DE","countries":["DE"],"address":"https://example.test/$id","priority":$priority$more}"""
        sources = """{"format":2,"sources":[${
            listOf(
                line("good", priority = 1),
                line("trusting", ""","clockReference":"good","reserveFor":"good","condition":"SAVED_SCOPE_OR_LOCAL_CHANNEL""""),
                line("off", ""","enabled":false""", priority = 1),
                line("unknownReserve", ""","reserveFor":"nothing""""),
                line("unknownClock", ""","clockReference":"nothing""""),
                line("offClock", ""","clockReference":"off""""),
                line("lateClock", ""","clockReference":"trusting"""", priority = 1),
                line("badCondition", ""","condition":"SOMETIMES""""),
                """{"id":"short"}""",
                "7",
            ).joinToString()
        }]}"""
        val read = files.guideSources()
        assertEquals(listOf("good", "trusting"), read.map { it.id })
        assertEquals(GuideSource.Condition.SAVED_SCOPE_OR_LOCAL_CHANNEL, read.last().condition)
    }
}
