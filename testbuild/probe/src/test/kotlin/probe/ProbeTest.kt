package probe

import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import kotlin.random.Random

private const val USER = "zebrauser"
private const val PASSWORD = "quokkapass"

class ProbeTest {
    @get:Rule
    val folder = TemporaryFolder()

    /** A provider with a few entries, one broken one, an adult one and a guide. */
    private fun provider(): MockWebServer {
        val server = MockWebServer()
        val start = java.time.ZonedDateTime.now(java.time.ZoneOffset.UTC)
        val time = java.time.format.DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.url
                fun ok(body: String) = MockResponse.Builder().body(body).build()
                if (url.queryParameter("password") != PASSWORD && url.encodedPath.endsWith(".php")) {
                    return MockResponse.Builder().code(403).build()
                }
                if (url.encodedPath.endsWith("xmltv.php")) {
                    return ok(
                        """<?xml version="1.0"?><!DOCTYPE tv SYSTEM "http://example.invalid/x.dtd"><tv><channel id="one.de"/>
                        <programme channel="one.de" start="${start.minusHours(1).format(time)}" stop="${start.plusHours(1).format(time)}">
                        <title>Tatort</title><desc>A case</desc></programme><programme channel="one.de" start="bad"/></tv>""",
                    )
                }
                if (url.encodedPath.endsWith(".png")) return MockResponse.Builder().body("x").addHeader("Content-Type", "image/png").build()
                if (url.encodedPath.endsWith(".jpg")) return MockResponse.Builder().code(404).build()
                val icon = server.url("/logo.png")
                return ok(
                    when (url.queryParameter("action")) {
                        null -> """{"user_info":{"auth":1,"status":"Active","max_connections":"1","active_cons":"0",
                            "allowed_output_formats":["ts","m3u8"]},"server_info":{"timezone":"UTC"}}"""
                        "get_live_categories", "get_vod_categories", "get_series_categories" -> """[{"category_id":"1"}]"""
                        "get_live_streams" -> """[{"stream_id":1,"name":"DE - Das Erste HD","category_id":"1","epg_channel_id":"one.de","stream_icon":"$icon"},
                            {"stream_id":2,"name":"DE - Adult","category_id":"1","is_adult":"1"}, {"name":"no id"}, 7]"""
                        "get_vod_streams" -> """[{"stream_id":10,"name":"EN - The Godfather (1972)","category_id":"1","tmdb":"238",
                            "stream_icon":"${server.url("/poster.jpg")}","container_extension":"mkv"},
                            {"stream_id":11,"name":"Interstellar (2014)","category_id":"9","tmdb":""}]"""
                        "get_series" -> """[{"series_id":20,"name":"Breaking Bad","category_id":"1","cover":""}]"""
                        "get_vod_info", "get_series_info" -> """{"info":{}}"""
                        else -> "[]"
                    },
                )
            }
        }
        server.start()
        return server
    }

    @Test
    fun allStepsRunAndTheReportHoldsNoLoginOrAddress() {
        val server = provider()
        val account = Account(server.url("/").toString(), USER, PASSWORD)
        val report = Report().also { account.hideIn(it) }
        val dir = folder.newFolder()
        val http = httpClient()
        CatalogDb(File(dir, "c.db").path).use { db ->
            val xc = Xc(account, http, dir)
            CatalogTest(xc, db, report, dir, {}).run()
            CatalogTest(xc, db, report, dir, {}).run()
            assertEquals(2L, db.count(Kind.LIVE))
            assertEquals(2L, db.count(Kind.MOVIE))
            SearchTest(db, report) {}.run()
            LogoTest(account, http, db, report) {}.run()
            GuideTest(account, http, db, report, dir, {}, publicFiles = emptyList()).run()
        }
        server.close()
        val text = report.render()
        println(text)
        assertTrue(text, "live read and store" in text && "2 entries, 2 unusable" in text)
        assertTrue(text, "same name 5, new name 0, gone 0" in text)
        assertTrue(text, "channel logos: 1 of 1 loaded" in text)
        assertTrue(text, "HTTP 404=1" in text)
        assertTrue(text, "matched by guide ID: 1 of 2" in text)
        assertTrue(text, "1 programs, 1 unusable" in text)
        assertFalse(text, "failed" in text)
        for (secret in listOf(USER, PASSWORD, server.hostName, "http://")) assertFalse(secret, secret in text)
    }

    @Test
    fun aWrongPasswordShowsOnlyACode() {
        val server = provider()
        val account = Account(server.url("/").toString(), USER, "wrongpassword")
        val report = Report().also { account.hideIn(it) }
        val dir = folder.newFolder()
        CatalogDb(File(dir, "c.db").path).use { CatalogTest(Xc(account, httpClient(), dir), it, report, dir, {}).run() }
        server.close()
        val text = report.render()
        assertTrue(text, "HTTP 403" in text)
        assertFalse(text, "wrongpassword" in text || USER in text)
    }

    @Test
    fun reportHidesAccountValuesAndAddresses() {
        val report = Report()
        Account("http://tv.bigprovider.example:8080", USER, "a b&c").hideIn(report)
        report.add("X", "tv.bigprovider.example bigprovider $USER a+b%26c http://other.example/live/u/p/1.ts")
        val text = report.render()
        for (secret in listOf("bigprovider", USER, "a+b%26c", "other.example")) assertFalse(text, secret in text)
    }

    @Test
    fun addressesAreBuiltFromTheServer() {
        val account = Account(" example.com:8080/ ", USER, PASSWORD)
        assertEquals("http://example.com:8080/live/$USER/$PASSWORD/5.ts", account.stream("live", "5", "ts").toString())
    }

    @Test
    fun namesAreCleanedAndFolded() {
        assertEquals("The Godfather", cleanName("EN - The Godfather (1972)"))
        assertEquals("DE", prefixTag("|DE| ZDF"))
        assertNull(prefixTag("Dune - Part Two"))
        assertEquals("amelie s 2", fold("Amélie's (2)"))
    }

    @Test
    fun typingErrorsAreForgiven() {
        assertEquals(1, distance("tatort", "tatrot", 2))
        assertEquals(3, distance("abc", "xyz", 2))
        val dir = folder.newFolder()
        CatalogDb(File(dir, "c.db").path).use { db ->
            db.Writer().use { w ->
                listOf("The Godfather", "Interstellar", "Shrek").forEachIndexed { i, name ->
                    w.add(Entry(Kind.MOVIE, "$i", name, "1", null, null, false, null, null))
                }
            }
            db.index()
            val search = Search(db, Vocabulary.of(db))
            assertEquals(emptyList<String>(), search.exact(Kind.MOVIE, "godfahter"))
            assertEquals(listOf("the godfather"), search.all("godfahter").getValue(Kind.MOVIE))
            assertEquals(listOf("interstellar"), search.all("intersteller").getValue(Kind.MOVIE))
        }
        assertTrue(typo("godfather", Random(1))!! != "godfather")
    }

    @Test
    fun serverNamesHoldNoAddress() {
        fun url(s: String) = Account(s, USER, PASSWORD).base
        val labels = ServerLabels(url("http://tv.provider.example:8080"))
        assertEquals("provider", labels.label(url("http://tv.provider.example:8080")))
        assertEquals("redirect target 1", labels.label(url("http://192.0.2.7:25461")))
        assertEquals("redirect target 2", labels.label(url("http://tv.provider.example:9000")))
        assertEquals("redirect target 1", labels.label(url("http://192.0.2.7:25461")))
        assertEquals("nginx", labels.software("nginx/1.24 (Ubuntu)"))
        assertNull(labels.software("edge7.provider.example"))
        assertNull(labels.software(null))
    }

    @Test
    fun errorPagesLoseAddressesAndLogin() {
        val provider = Account("http://tv.provider.example:8080", USER, PASSWORD)
        val page = "<html><style>p{}</style><h1>511 Network Authentication Required</h1><p>$USER / $PASSWORD denied on " +
            "tv.provider.example (192.0.2.7:80), see http://help.example/x</p><hr>nginx/1.24.0</html>"
        val said = ServerLabels(provider.base).excerpt(page, provider.stream("live", "42", "ts"))
        assertTrue(said, said.startsWith("511 Network Authentication Required"))
        for (hidden in listOf(USER, PASSWORD, "example", "192.0.2.7", "http")) assertFalse(said, hidden in said)
    }

    @Test
    fun parallelRequestsStopAtTheFirstRefusal() {
        val server = MockWebServer()
        val running = java.util.concurrent.atomic.AtomicInteger()
        val list = (1..40).joinToString(",", "[", "]") { """{"stream_id":$it,"name":"Film $it","category_id":"${it % 20}"}""" }
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                fun ok(body: String) = MockResponse.Builder().body(body).build()
                val category = request.url.queryParameter("category_id") ?: return ok(list)
                // Refuses a third request while two are running.
                if (running.incrementAndGet() > 2) {
                    running.decrementAndGet()
                    return MockResponse.Builder().code(429).build()
                }
                Thread.sleep(50)
                running.decrementAndGet()
                return ok("""[{"stream_id":${category.toInt() + 100},"name":"a","category_id":"$category"},
                    {"stream_id":${category.toInt() + 200},"name":"b","category_id":"$category"}]""")
            }
        }
        server.start()
        val dir = folder.newFolder()
        val report = Report()
        CatalogDb(File(dir, "c.db").path).use { db ->
            db.Writer().use { writer -> for (i in 1..40) writer.add(Entry(Kind.MOVIE, "$i", "Film $i", "${i % 20}", null, null, false, null, null)) }
            ParallelTest(Xc(Account(server.url("/").toString(), USER, PASSWORD), httpClient(), dir), db, report, {}, listOf(1, 2, 4, 8), 4).run()
        }
        server.close()
        val text = report.render()
        assertTrue(text, "1 at a time" in text && "8 of 8 entries" in text)
        assertTrue(text, "stopped at 4 at a time" in text)
        assertTrue(text, "movie list at once: 40 entries, 40 stored" in text)
        assertFalse(text, "8 at a time:" in text)
    }

    @Test
    fun guideTimesUseTheirOffset() {
        assertEquals(xmltvTime("20261223100000 +0000"), xmltvTime("20261223110000 +0100"))
        assertNull(xmltvTime("soon"))
    }
}
