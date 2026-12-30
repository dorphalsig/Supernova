package app.suprnova.fakeprovider

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.ConnectException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLException
import kotlin.concurrent.thread
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class FakeProviderTest {
    private val fake = FakeProvider()
    private val http = OkHttpClient.Builder()
        .followRedirects(false).retryOnConnectionFailure(false)
        .readTimeout(1500, TimeUnit.MILLISECONDS)
        .build()

    @After
    fun stop() = fake.close()

    private fun api(action: String? = null, more: String = "") =
        "${fake.address}/player_api.php?username=testuser&password=testpass" + (action?.let { "&action=$it" } ?: "") + more

    private val guide get() = "${fake.address}/xmltv.php?username=testuser&password=testpass"
    private fun live(id: Int = 1, type: String = "ts") = "${fake.address}/live/testuser/testpass/$id.$type"

    private fun call(url: String): Response = http.newCall(Request.Builder().url(url).build()).execute()
    private fun code(url: String) = call(url).use { it.code }
    private fun body(url: String) = call(url).use { it.body.string() }
    private fun list(action: String, more: String = "") = Json.parseToJsonElement(body(api(action, more))).jsonArray
    private fun userInfo() = Json.parseToJsonElement(body(api())).jsonObject.getValue("user_info").jsonObject
    private fun JsonObject.text(name: String) = get(name)?.jsonPrimitive?.content
    private fun JsonArray.objects() = filterIsInstance<JsonObject>()

    /** Reads up to [bytes] of a stream and closes it. */
    private fun read(url: String, bytes: Long): ByteArray = call(url).use { response ->
        val got = Buffer()
        val source = response.body.source()
        while (got.size < bytes && source.read(got, bytes - got.size) != -1L) Unit
        got.readByteArray()
    }

    // The good answers.

    @Test
    fun answersTheDetailsOfMovies() {
        fun details(id: Int) = Json.parseToJsonElement(body(api("get_vod_info", "&vod_id=$id"))).jsonObject
        fun info(id: Int) = details(id).getValue("info").jsonObject
        assertEquals("01:52:30", info(1015).text("duration"))
        assertFalse("plot" in info(1013) || "description" in info(1013))
        assertTrue(details(1011).getValue("info").jsonArray.isEmpty())
        assertFalse("cast" in info(1009) || "actors" in info(1009))
        assertEquals("86", info(1007).text("duration_secs"))
        assertTrue(info(1005).getValue("plot") is JsonArray)
        val ids = list("get_vod_streams").objects().filter { it.text("category_id") == "2" }.map { it.text("stream_id") }
        assertTrue(ids.containsAll(listOf("1015", "1013", "1011", "1009", "1007", "1005")))
        fake.fail(Fault.Status(503), Endpoint.DETAILS, id = "1015")
        assertEquals(503, code(api("get_vod_info", "&vod_id=1015")))
        assertEquals(200, code(api("get_vod_info", "&vod_id=1013")))
    }

    @Test
    fun answersLoginListsAndGuides() {
        assertEquals("Active", userInfo().text("status"))
        assertEquals(4, list("get_live_categories").size)
        assertEquals(2, list("get_vod_categories").size)
        assertEquals(1, list("get_series_categories").size)
        assertEquals(40, list("get_live_streams").size)
        assertEquals(16, list("get_vod_streams").size)
        assertEquals(8, list("get_series").size)
        assertTrue(list("get_live_streams", "&category_id=2").objects().all { it.text("category_id") == "2" })
        assertTrue("start_timestamp" in body(api("get_short_epg", "&stream_id=3&limit=2")))
        assertTrue(body(guide).endsWith("</tv>"))
        assertEquals(200, code("${fake.address}/logo/1.png"))
        assertTrue(fake.requests.none { "testpass" in it })
    }

    @Test
    fun streamsTsPastTheEndOfTheClip() {
        val expected = Buffer()
        for (i in 0L..Media.SEGMENTS) expected.write(Media.segment(false, i))
        val length = expected.size
        val patient = http.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
        patient.newCall(Request.Builder().url(live()).build()).execute().use {
            assertArrayEquals(expected.readByteArray(), it.body.source().readByteArray(length))
        }
    }

    @Test
    fun laterRepeatsOfTheClipHaveLaterTimestamps() {
        for (radio in listOf(false, true)) {
            val stamps = (0L until Media.SEGMENTS * 3).map { firstPts(Media.segment(radio, it)) }
            assertEquals("radio $radio", stamps.sorted().distinct(), stamps)
        }
    }

    @Test
    fun continuityCountersRunOnAcrossSegmentsAndRepeats() {
        for (radio in listOf(false, true)) {
            val last = HashMap<Int, Int>()
            for (i in 0L until Media.SEGMENTS * 3) {
                val data = Media.segment(radio, i)
                for (at in data.indices step 188) {
                    if (data[at + 3].toInt() and 0x10 == 0) continue
                    val pid = (data[at + 1].toInt() and 0x1f shl 8) or (data[at + 2].toInt() and 0xff)
                    val counter = data[at + 3].toInt() and 0x0f
                    last[pid]?.let { assertEquals("segment $i pid $pid", it + 1 and 0x0f, counter) }
                    last[pid] = counter
                }
            }
        }
    }

    private fun firstPts(data: ByteArray): Long {
        for (at in data.indices step 188) {
            if (data[at + 1].toInt() and 0x40 == 0) continue
            var p = at + 4
            if (data[at + 3].toInt() and 0x20 != 0) p += 1 + (data[at + 4].toInt() and 0xff)
            if (data[p].toInt() != 0 || data[p + 1].toInt() != 0 || data[p + 2].toInt() != 1) continue
            fun b(i: Int) = data[p + 9 + i].toLong() and 0xff
            return (b(0) and 0x0e shl 29) or (b(1) shl 22) or (b(2) and 0xfe shl 14) or (b(3) shl 7) or (b(4) shr 1)
        }
        error("no timestamp")
    }

    @Test
    fun streamsHlsAsALiveList() {
        val playlist = body(live(type = "m3u8"))
        assertFalse("#EXT-X-ENDLIST" in playlist)
        val segments = playlist.lines().filter { it.startsWith("/hls/") }
        assertEquals(3, segments.size)
        assertArrayEquals(
            Media.segment(false, segments[0].substringAfterLast('/').removeSuffix(".ts").toLong()),
            call(fake.address + segments[0]).use { it.body.bytes() },
        )
    }

    // What the answer of a request means: one test per row.

    @Test
    fun noSuchNameRefusedConnectionAndTlsError() {
        assertThrows(UnknownHostException::class.java) { code(fake.unknownNameAddress) }
        assertThrows(ConnectException::class.java) { code(fake.refusedAddress) }
        assertThrows(SSLException::class.java) { code(fake.untrustedAddress) }
    }

    @Test
    fun silenceBeforeTheAnswer() {
        fake.fail(Fault.Silence)
        assertThrows(SocketTimeoutException::class.java) { code(api("get_live_streams")) }
    }

    @Test
    fun refusalAndOtherCodes() {
        for (status in listOf(401, 403, 404, 429, 500, 503, 599)) {
            fake.reset()
            fake.fail(Fault.Status(status))
            assertEquals(status, code(api()))
            assertEquals(status, code(api("get_vod_streams")))
            assertEquals(status, code(guide))
        }
    }

    @Test
    fun webPageOrOtherJson() {
        fake.fail(Fault.Html, Endpoint.LIVE)
        assertTrue(body(api("get_live_streams")).startsWith("<html>"))
        fake.fail(Fault.OtherJson, Endpoint.LIVE)
        assertEquals("""{"message":"something else"}""", body(api("get_live_streams")))
    }

    @Test
    fun emptyObjectAndUserInfoInPlaceOfAList() {
        fake.fail(Fault.EmptyObject, Endpoint.MOVIES)
        fake.fail(Fault.UserInfo, Endpoint.SERIES)
        assertEquals("{}", body(api("get_vod_streams")))
        assertTrue(body(api("get_series")).startsWith("""{"user_info""""))
    }

    @Test
    fun answerStopsInTheMiddle() {
        fake.fail(Fault.BreakOff)
        assertThrows(IOException::class.java) { body(api("get_live_streams")) }
    }

    @Test
    fun answerGoesSilentInTheMiddle() {
        fake.fail(Fault.Stall)
        call(api("get_live_streams")).use {
            assertEquals(200, it.code)
            assertThrows(SocketTimeoutException::class.java) { it.body.string() }
        }
    }

    @Test
    fun redirectToAnotherHost() {
        fake.fail(Fault.Redirect())
        val location = call(api("get_live_streams")).use {
            assertEquals(302, it.code)
            it.header("Location")!!
        }
        assertTrue(location, location.startsWith("http://localhost:") && !location.startsWith("http://localhost:${fake.port}/"))
        assertEquals(40, Json.parseToJsonElement(body(location)).jsonArray.size)
    }

    @Test
    fun redirectToAGivenAddress() {
        fake.fail(Fault.Redirect("http://192.168.0.1/x"), Endpoint.GUIDE)
        assertEquals("http://192.168.0.1/x", call(guide).use { it.header("Location") })
    }

    @Test
    fun slowAnswer() {
        fake.fail(Fault.Slow(400), Endpoint.LOGIN)
        val start = System.nanoTime()
        assertTrue(body(api()).startsWith("""{"user_info""""))
        assertTrue(System.nanoTime() - start >= 400_000_000)
    }

    // Login check.

    @Test
    fun loginFieldsCanBeChanged() {
        fake.login("auth", 0)
        fake.login("status", "Banned")
        fake.login("exp_date", null)
        fake.login("active_cons", "3")
        fake.loginWithout("max_connections")
        val info = userInfo()
        assertEquals("0", info.text("auth"))
        assertEquals("Banned", info.text("status"))
        assertEquals("null", info.getValue("exp_date").toString())
        assertEquals("3", info.text("active_cons"))
        assertFalse("max_connections" in info)
        fake.loginWithout("user_info")
        assertFalse("user_info" in body(api()))
    }

    @Test
    fun wrongLogin() {
        assertEquals("""{"user_info":{"auth":0}}""", body("${fake.address}/player_api.php?username=testuser&password=no"))
        assertEquals(401, code("${fake.address}/xmltv.php?username=no&password=testpass"))
        assertEquals(401, code("${fake.address}/live/testuser/no/1.ts"))
    }

    // Lists, short guide and guide file.

    @Test
    fun brokenEntriesInListsAndCategories() {
        fake.brokenEntries = true
        val channels = list("get_live_streams")
        assertEquals(40 + 11, channels.size)
        val ids = channels.objects().map { it.text("stream_id") }
        assertTrue("abc" in ids && "9001" in ids && ids.count { it == "9005" } == 2)
        assertTrue(channels.objects().any { it.text("is_adult") == "maybe" })
        assertTrue(channels.objects().any { it.text("category_id") == "99" })
        assertEquals(4 + 2, list("get_live_categories").size)
    }

    @Test
    fun brokenEntriesInBothGuides() {
        fake.brokenEntries = true
        assertTrue("\"%%%\"" in body(api("get_short_epg", "&stream_id=3&limit=1")))
        val xml = body(guide)
        for (title in listOf("No start", "No stop", "Stop before start", "No title", "No offset")) assertTrue(title, title in xml)
    }

    @Test
    fun guideFileCanBePacked() {
        fake.gzipGuide = true
        val bytes = call(guide).use { it.body.bytes() }
        assertTrue(GZIPInputStream(ByteArrayInputStream(bytes)).readBytes().decodeToString().endsWith("</tv>"))
    }

    @Test
    fun xmlThatBreaksOff() {
        fake.fail(Fault.Truncated, Endpoint.GUIDE)
        val xml = body(guide)
        assertTrue("<programme" in xml && !xml.endsWith("</tv>"))
    }

    // Streams.

    @Test
    fun code511ForStreamsOnly() {
        fake.fail(Fault.Status(511), Endpoint.STREAM)
        assertEquals(511, code(live()))
        assertEquals(511, code(live(type = "m3u8")))
        assertEquals(200, code(api()))
    }

    @Test
    fun oneDeadChannelForSomeTries() {
        fake.fail(Fault.Status(404), Endpoint.STREAM, id = "1", times = 2)
        assertEquals(404, code(live(1)))
        read(live(2), 188)
        assertEquals(404, code(live(1)))
        read(live(1), 188)
    }

    @Test
    fun streamBreaksStallsOrEnds() {
        val head = (Media.segment(false, 0).size + Media.segment(false, 1).size).toLong()
        fake.fail(Fault.BreakOff, Endpoint.STREAM)
        // Without a length, a closed connection looks like a clean end: the app counts both as a drop.
        assertEquals(head, read(live(), 10 * head).size.toLong())
        fake.fail(Fault.Stall, Endpoint.STREAM)
        assertThrows(SocketTimeoutException::class.java) { read(live(), head + 188) }
    }

    @Test
    fun truncatedStreamEndsCleanly() {
        fake.fail(Fault.Truncated, Endpoint.STREAM)
        val clip = (0L until Media.SEGMENTS).sumOf { Media.segment(false, it).size }
        val patient = http.newBuilder().readTimeout(20, TimeUnit.SECONDS).build()
        patient.newCall(Request.Builder().url(live()).build()).execute().use { assertEquals(clip, it.body.bytes().size) }
    }

    @Test
    fun limitOfConnections() {
        call(live(1)).use { first ->
            first.body.source().require(188)
            assertEquals("1", userInfo().text("active_cons"))
            assertEquals(403, code(live(2)))
        }
        // The closed stream frees its connection.
        read(live(2), 188)
    }

    private fun movie(range: String?, id: Int = 1000, extension: String = "mp4") = http.newCall(
        Request.Builder().url("${fake.address}/movie/testuser/testpass/$id.$extension").apply { range?.let { header("Range", it) } }.build(),
    ).execute()

    @Test
    fun aMovieAnswersARange() {
        val file = Media.file("movie.mp4")
        movie(null).use {
            assertEquals(200, it.code)
            assertEquals(file.size.toLong(), it.body.contentLength())
        }
        movie("bytes=2500000-", extension = "mkv").use {
            assertEquals(206, it.code)
            assertEquals("bytes 2500000-${file.size - 1}/${file.size}", it.header("Content-Range"))
            assertArrayEquals(file.copyOfRange(2_500_000, file.size), it.body.bytes())
        }
        assertEquals(416, movie("bytes=${file.size}-").use { it.code })
        assertEquals(404, movie(null, id = 1016).use { it.code })
        // The login is in no line.
        assertEquals("movie/1000.mkv bytes=2500000-", fake.requests[1])
    }

    @Test
    fun aMovieBreaksStallsOrEnds() {
        val file = Media.file("movie.mp4")
        fake.fail(Fault.BreakOff, Endpoint.STREAM)
        // The length was promised, so this is no clean end.
        movie("bytes=1000000-").use { assertThrows(ProtocolException::class.java) { it.body.bytes() } }
        fake.fail(Fault.Stall, Endpoint.STREAM)
        movie("bytes=1000000-").use { assertThrows(SocketTimeoutException::class.java) { it.body.bytes() } }
        fake.fail(Fault.Truncated, Endpoint.STREAM)
        movie("bytes=1000000-").use { assertArrayEquals(file.copyOfRange(1_000_000, file.size / 2), it.body.bytes()) }
        fake.movieCut = 1_000_010
        movie("bytes=1000000-").use { assertEquals(10, it.body.bytes().size) }
        // None of them holds the connection.
        fake.reset()
        movie("bytes=2700000-").use { assertEquals(206, it.code) }
    }

    @Test
    fun aStalledStreamBreaksOffWhenTheTestSaysSo() {
        fake.fail(Fault.Stall, Endpoint.STREAM)
        movie("bytes=1000000-").use {
            val source = it.body.source()
            source.readByteArray(50_000)
            assertThrows(SocketTimeoutException::class.java) { source.readByteArray() }
        }
        movie("bytes=1000000-").use {
            val source = it.body.source()
            source.readByteArray(50_000)
            fake.breakOffStalled()
            assertThrows(ProtocolException::class.java) { source.readByteArray() }
        }
        // Only the streams that ran. The next one is held again.
        movie("bytes=1000000-").use { assertThrows(SocketTimeoutException::class.java) { it.body.bytes() } }
        // A live stream names no length, so its reader sees an end. Without the break it would wait in vain.
        call(live()).use {
            it.body.source().readByteArray(188)
            fake.breakOffStalled()
            it.body.bytes()
        }
    }

    @Test
    fun aMovieUsesAConnectionUntilItIsClosed() {
        movie(null).use {
            it.body.source().readByte()
            assertEquals("1", userInfo().text("active_cons"))
            assertEquals(403, code(live()))
        }
        assertEquals(200, code(live()))
    }

    @Test
    fun anHlsViewerHoldsNoConnection() {
        assertEquals(200, code(live(type = "m3u8")))
        assertEquals(404, code(live(type = "avi")))
        read(live(), 188)
    }

    @Test
    fun streamsAskedForAtTheSameInstantCannotPassTheLimit() {
        repeat(3) {
            val together = CyclicBarrier(8)
            val responses = CopyOnWriteArrayList<Response>()
            val threads = (1..8).map { id ->
                thread {
                    together.await()
                    responses.add(call(live(id)))
                }
            }
            threads.forEach { it.join() }
            assertEquals(listOf(200) + List(7) { 403 }, responses.map { it.code }.sorted())
            responses.forEach { it.close() }
        }
    }

    @Test
    fun otherDevicesUseTheConnections() {
        fake.otherDevices = 1
        assertEquals("1", userInfo().text("active_cons"))
        assertEquals(403, code(live()))
        fake.maxConnections = 2
        read(live(), 188)
    }

    private val catalogAddresses get() = listOf(
        api("get_live_categories"), api("get_live_streams"), api("get_vod_streams"), api("get_series"),
        api("get_short_epg", "&stream_id=3"), guide,
    )

    @Test
    fun byDefaultOnlyStreamsUseConnections() {
        call(live()).use {
            it.body.source().require(188)
            for (address in catalogAddresses) assertEquals(address, 200, code(address))
            assertEquals("1", userInfo().text("active_cons"))
        }
    }

    @Test
    fun countedCatalogRequestsAreRefusedWhileAStreamPlays() {
        fake.catalogCounts = true
        call(live()).use {
            it.body.source().require(188)
            for (address in catalogAddresses) assertEquals(address, 403, code(address))
            // The login check is how the app learns why.
            assertEquals("1", userInfo().text("active_cons"))
        }
        for (address in catalogAddresses) assertEquals(address, 200, code(address))
    }

    @Test
    fun countedCatalogRequestsShowAsActiveAndUseTheLimit() {
        fake.catalogCounts = true
        for ((endpoint, address) in listOf(Endpoint.LIVE to api("get_live_streams"), Endpoint.GUIDE to guide)) {
            fake.fail(Fault.Slow(2_000), endpoint, times = 1)
            call(address).use {
                assertEquals("1", userInfo().text("active_cons"))
                assertEquals(403, code(live()))
                assertEquals(403, code(api("get_vod_streams")))
                it.body.bytes()
            }
            read(live(), 188)
        }
    }

    @Test
    fun aListThatTheClientGivesUpFreesItsConnection() {
        fake.catalogCounts = true
        fake.fail(Fault.Slow(30_000), Endpoint.LIVE)
        val call = http.newCall(Request.Builder().url(api("get_live_streams")).build())
        call.execute().use {
            assertEquals(403, code(live()))
            call.cancel()
        }
        read(live(), 188)
    }

    @Test
    fun aStalledStreamHoldsNoConnection() {
        fake.fail(Fault.Stall, Endpoint.STREAM, times = 1)
        val head = (Media.segment(false, 0).size + Media.segment(false, 1).size).toLong()
        assertThrows(SocketTimeoutException::class.java) { read(live(), head + 188) }
        read(live(), 188)
    }

    // Control while it runs.

    @Test
    fun controlSwitchesFaultsAndResets() {
        assertEquals(200, code("${fake.address}/fake?fault=511&on=stream&id=3&times=1"))
        assertEquals(511, code(live(3)))
        read(live(3), 188)
        code("${fake.address}/fake?otherDevices=1&login.status=Expired&login.exp_date=missing")
        assertEquals("Expired", userInfo().text("status"))
        code("${fake.address}/fake?reset")
        assertEquals("Active", userInfo().text("status"))
        assertEquals("0", userInfo().text("active_cons"))
        assertEquals(400, code("${fake.address}/fake?fault=nonsense"))
    }

    @Test
    fun controlChangesTheAcceptedLogin() {
        code("${fake.address}/fake?username=other&password=newpass")
        assertEquals(401, code(live(3)))
        assertEquals("other" to "newpass", fake.username to fake.password)
        code("${fake.address}/fake?reset")
        read(live(3), 188)
    }
}
