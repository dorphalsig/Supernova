package app.suprnova.core.connections

import app.suprnova.core.common.AccountId
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.FakeProvider
import app.suprnova.fakeprovider.Fault
import java.io.IOException
import java.io.InterruptedIOException
import java.net.InetAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import kotlin.system.measureTimeMillis
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.SocketEffect
import okhttp3.Call
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.Buffer
import okio.ForwardingSource
import okio.buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Does the provider ever see more connections than permits, and does each one end at once? */
class OneSocketTest {
    private val account = AccountId(1)
    private val connections = RealConnections()
    private val provider = FakeProvider().apply { maxConnections = Int.MAX_VALUE }

    /** No time limits: whatever ends here was ended by its permit. */
    private val plain = OkHttpClient.Builder().protocols(listOf(Protocol.HTTP_1_1)).fastFallback(false).retryOnConnectionFailure(false)
        .connectTimeout(0, TimeUnit.MILLISECONDS).readTimeout(0, TimeUnit.MILLISECONDS).build()

    @After fun stop() = provider.close()

    private fun Call.Factory.get(url: String): Response = newCall(Request.Builder().url(url).build()).execute()
    private fun channel(id: Int) = "${provider.address}/live/${FakeProvider.USER}/${FakeProvider.PASSWORD}/$id.ts"
    private fun list() =
        "${provider.address}/player_api.php?username=${FakeProvider.USER}&password=${FakeProvider.PASSWORD}&action=get_live_streams"

    /** Runs [work] on its own thread, as the player and the load do. */
    private fun <T> later(work: () -> T): CompletableFuture<T> = CompletableFuture<T>().also { result ->
        thread(isDaemon = true) {
            try {
                result.complete(work())
            } catch (e: Throwable) {
                result.completeExceptionally(e)
            }
        }
    }

    private fun assertGone(request: CompletableFuture<*>) {
        val failure = assertThrows(ExecutionException::class.java) { request.get(5, TimeUnit.SECONDS) }
        if (failure.cause !is PermitGoneException) throw failure
    }

    private fun waitUntil(what: String, condition: () -> Boolean) {
        val end = System.nanoTime() + 5_000_000_000
        while (!condition()) {
            assertTrue(what, System.nanoTime() < end)
            Thread.sleep(5)
        }
    }

    /** The sockets that reached the server, in order. */
    private inner class Sockets {
        val seen = CopyOnWriteArrayList<Socket>()
        val mostOpen = AtomicInteger()
        val client: OkHttpClient = plain.newBuilder().addNetworkInterceptor { chain ->
            seen += chain.connection()!!.socket()
            mostOpen.accumulateAndGet(seen.count { !it.isClosed }, ::maxOf)
            chain.proceed(chain.request())
        }.build()
    }

    // The task's own question

    @Test
    fun channelChangesBesideTwoSyncRequestsNeverOpenMoreSocketsThanPermits() {
        connections.setLimit(account, 1, catalogCounts = false)
        assertEquals("one channel and two sync requests", 3, mostOpenDuringChannelChanges())
    }

    @Test
    fun channelChangesTakeTheOnlyConnectionFromTheSync() {
        connections.setLimit(account, 1, catalogCounts = true)
        assertEquals(1, mostOpenDuringChannelChanges())
    }

    /**
     * 500 channel changes, half with a new permit and half with a new sender, while two threads load lists. Every tenth
     * time the channel stops for a moment. Half of the streams are not read further, as by a player with a full buffer.
     */
    private fun mostOpenDuringChannelChanges(): Int {
        val sockets = Sockets()
        val changing = AtomicBoolean(true)
        val wrongEnds = CopyOnWriteArrayList<Throwable>()
        fun ended(e: IOException) {
            if (e !is PermitGoneException) wrongEnds += e
        }
        val stopResting = CountDownLatch(1)
        val listsRead = AtomicInteger()
        val loads = List(2) { number ->
            later {
                while (changing.get()) {
                    connections.openForSync(account, onScreen = number == 0)?.use { permit ->
                        try {
                            permit.requests(sockets.client).get(list()).use { it.body.bytes() }
                            listsRead.incrementAndGet()
                        } catch (e: IOException) {
                            ended(e)
                        }
                    } ?: Thread.sleep(1)
                }
            }
        }
        var permit = connections.openForPlayback(account)
        val streams = List(500) { number ->
            if (number % 10 == 0) {
                permit.close()
                Thread.sleep(20)
            }
            if (number % 2 == 0) permit = connections.openForPlayback(account)
            val sender = permit.requests(sockets.client)
            val stream = later {
                try {
                    sender.get(channel(number % 40 + 1)).use { response ->
                        response.body.source().readByte()
                        if (number % 4 < 2) stopResting.await()
                        while (true) response.body.source().skip(1_000)
                    }
                } catch (e: IOException) {
                    ended(e)
                }
            }
            Thread.sleep(number % 8L)
            stream
        }
        changing.set(false)
        loads.forEach { it.get(10, TimeUnit.SECONDS) }
        val last = permit.requests(sockets.client).get(channel(1))
        assertTrue("the last channel plays", last.body.source().readByteArray(10_000).isNotEmpty())
        stopResting.countDown()
        streams.forEach { it.get(10, TimeUnit.SECONDS) }
        permit.close()
        connections.openForSync(account, onScreen = false)!!.use { it.requests(sockets.client).get(list()).use { list -> list.body.bytes() } }

        assertEquals(emptyList<Throwable>(), wrongEnds)
        assertTrue("every socket is closed at the end", sockets.seen.all { it.isClosed })
        assertTrue("channels reached the server: ${sockets.seen.size}", sockets.seen.size > 250)
        assertTrue("lists were read in between", listsRead.get() > 0)
        return sockets.mostOpen.get()
    }

    // One socket

    @Test
    fun aNewSenderAndANewPermitCloseTheOldSocketFirst() {
        val sockets = Sockets()
        val first = connections.openForPlayback(account)
        first.requests(sockets.client).get(channel(1))
        val sender = first.requests(sockets.client)
        assertTrue(sockets.seen.single().isClosed)
        sender.get(channel(2))
        connections.openForPlayback(account)
        assertTrue(sockets.seen.last().isClosed)
    }

    @Test
    fun theOldSenderEndsWithTheNewOne() {
        val permit = connections.openForPlayback(account)
        val old = permit.requests(plain)
        val response = old.get(channel(1))
        permit.requests(plain).get(channel(2)).use { new ->
            assertThrows(PermitGoneException::class.java) { response.body.source().skip(Long.MAX_VALUE) }
            assertThrows(PermitGoneException::class.java) { old.get(channel(1)) }
            new.body.source().readByte()
        }
        assertTrue(permit.isOpen)
    }

    @Test
    fun aPlaylistAndASegmentOfTheSameStreamTakeTurns() {
        provider.fail(Fault.Slow(500), Endpoint.STREAM, times = 1)
        val sender = connections.openForPlayback(account).requests(plain)
        val segment = later { sender.get("${provider.address}/hls/1/7.ts").use { it.body.bytes().size to System.nanoTime() } }
        waitUntil("the segment loads") { provider.requests.isNotEmpty() }
        val playlist = later {
            sender.get(channel(1).replace(".ts", ".m3u8")).use { response -> System.nanoTime().also { response.body.string() } }
        }
        val (size, segmentDone) = segment.get(5, TimeUnit.SECONDS)
        assertTrue(size > 0)
        assertTrue(playlist.get(5, TimeUnit.SECONDS) > segmentDone)
    }

    @Test
    fun aCancelledRequestStopsWaitingAndTheNextOneGetsThePlace() {
        val sender = connections.openForPlayback(account).requests(plain)
        val first = sender.get(channel(1))
        val waiting = sender.newCall(Request.Builder().url(channel(2)).build())
        val cancelled = later { waiting.execute() }
        Thread.sleep(200)
        waiting.cancel()
        val failure = assertThrows(ExecutionException::class.java) { cancelled.get(5, TimeUnit.SECONDS) }
        assertFalse(failure.cause is PermitGoneException)
        first.close()
        later { sender.get(channel(3)).close() }.get(5, TimeUnit.SECONDS)
        assertEquals(listOf("live/1.ts", "live/3.ts"), provider.requests)
    }

    /** The player interrupts its loading thread when it stops. */
    @Test
    fun anInterruptedRequestStopsWaiting() {
        val sender = connections.openForPlayback(account).requests(plain)
        val first = sender.get(channel(1))
        val ended = CompletableFuture<Throwable>()
        val waiting = thread(isDaemon = true) { ended.complete(runCatching { sender.get(channel(2)) }.exceptionOrNull()) }
        Thread.sleep(200)
        waiting.interrupt()
        assertTrue(ended.get(5, TimeUnit.SECONDS) is InterruptedIOException)
        first.close()
        later { sender.get(channel(3)).close() }.get(5, TimeUnit.SECONDS)
        assertEquals(listOf("live/1.ts", "live/3.ts"), provider.requests)
    }

    @Test
    fun aFailedConnectionLeavesThePlaceFree() {
        val sender = connections.openForPlayback(account).requests(plain)
        val failure = assertThrows(IOException::class.java) { sender.get(provider.refusedAddress) }
        assertFalse(failure is PermitGoneException)
        later { sender.get(channel(1)).close() }.get(5, TimeUnit.SECONDS)
    }

    /** The client keeps idle connections here, as OkHttp does by default. The permit must not let one hold the place. */
    @Test
    fun aFinishedRequestLeavesThePlaceFreeForAnotherHost() {
        provider.fail(Fault.Redirect(), Endpoint.STREAM, times = 1)
        val sender = connections.openForPlayback(account).requests(plain.newBuilder().followRedirects(false).build())
        val target = sender.get(channel(1)).use { it.header("Location")!! }
        later { sender.get(target).use { it.body.source().readByte() } }.get(5, TimeUnit.SECONDS)
    }

    @Test
    fun aSilentRequestHoldsUpTheNextOneOnlyUntilItsOwnTimeLimit() {
        val client = plain.newBuilder().readTimeout(400, TimeUnit.MILLISECONDS).build()
        for (fault in listOf(Fault.Silence, Fault.Stall)) {
            provider.reset()
            provider.fail(fault, Endpoint.LIVE, times = 1)
            val before = provider.requests.size
            val sender = connections.openForPlayback(account).requests(client)
            val silent = later { sender.get(list()).use { it.body.bytes() } }
            waitUntil("the silent request arrives") { provider.requests.size > before }
            assertTrue(later { sender.get(list()).use { it.body.bytes() } }.get(5, TimeUnit.SECONDS).isNotEmpty())
            val failure = assertThrows(ExecutionException::class.java) { silent.get(5, TimeUnit.SECONDS) }
            assertTrue("$failure", failure.cause is SocketTimeoutException)
        }
    }

    // After close()

    private fun assertClosesAtOnce(permit: Permit) {
        val millis = measureTimeMillis(permit::close)
        assertTrue("close took $millis ms", millis < 500)
        assertFalse(permit.isOpen)
    }

    @Test
    fun closeReturnsAtOnceWhileAServerIsSilent() {
        for (fault in listOf(Fault.Silence, Fault.Stall)) {
            provider.reset()
            provider.fail(fault, Endpoint.LIVE)
            val before = provider.requests.size
            val permit = connections.openForSync(account, onScreen = false)!!
            val sender = permit.requests(plain)
            val request = later { sender.get(list()).use { it.body.bytes() } }
            waitUntil("the request arrives") { provider.requests.size > before }
            Thread.sleep(100)
            assertClosesAtOnce(permit)
            assertGone(request)
        }
    }

    @Test
    fun closeReturnsAtOnceOverTls() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val server = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val client = plain.newBuilder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        MockWebServer().use { silent ->
            silent.useHttps(server.sslSocketFactory())
            silent.start()
            silent.enqueue(MockResponse.Builder().body("x").onResponseBody(SocketEffect.Stall).build())
            silent.enqueue(MockResponse(body = "after"))
            val url = "https://localhost:${silent.port}/"
            val permit = connections.openForPlayback(account)
            val sender = permit.requests(client)
            val request = later { sender.get(url).use { it.body.bytes() } }
            silent.takeRequest(5, TimeUnit.SECONDS)
            Thread.sleep(100)
            assertClosesAtOnce(permit)
            assertGone(request)
            assertEquals("after", connections.openForPlayback(account).requests(client).get(url).use { it.body.string() })
        }
    }

    @Test
    fun anAnswerThatEndsWithTheCloseOfThePermitIsNotComplete() {
        val permit = connections.openForSync(account, onScreen = false)!!
        val endsWithClose = object : ForwardingSource(Buffer()) {
            override fun read(sink: Buffer, byteCount: Long): Long {
                permit.close()
                return super.read(sink, byteCount)
            }
        }
        val client = plain.newBuilder().addInterceptor { chain ->
            chain.proceed(chain.request()).newBuilder().body(endsWithClose.buffer().asResponseBody()).build()
        }.build()
        val response = permit.requests(client).get(list())
        assertThrows(PermitGoneException::class.java) { response.body.bytes() }
    }

    @Test
    fun nothingConnectsWhenThePermitClosesDuringTheNameLookup() {
        val asked = CountDownLatch(1)
        val answer = CountDownLatch(1)
        val slowNames = plain.newBuilder().dns(
            Dns {
                asked.countDown()
                answer.await()
                listOf(InetAddress.getByName("127.0.0.1"))
            },
        ).build()
        val permit = connections.openForPlayback(account)
        val sender = permit.requests(slowNames)
        val request = later { sender.get("http://name.invalid:${provider.port}/live") }
        asked.await()
        assertClosesAtOnce(permit)
        answer.countDown()
        assertGone(request)
        assertEquals(emptyList<String>(), provider.requests)
    }

    @Test
    fun closeEndsARequestThatWaitsForItsTurn() {
        val permit = connections.openForPlayback(account)
        val sender = permit.requests(plain)
        sender.get(channel(1))
        val waiting = later { sender.get(channel(2)) }
        Thread.sleep(200)
        assertClosesAtOnce(permit)
        assertGone(waiting)
        assertEquals(listOf("live/1.ts"), provider.requests)
    }

    @Test
    fun everyRequestAfterCloseFailsAlsoWithANewSender() {
        val permit = connections.openForPlayback(account)
        val sender = permit.requests(plain)
        val response = sender.get(channel(1))
        permit.close()
        permit.close()
        assertThrows(PermitGoneException::class.java) { response.body.source().skip(Long.MAX_VALUE) }
        assertThrows(PermitGoneException::class.java) { sender.get(channel(1)) }
        assertThrows(PermitGoneException::class.java) { permit.requests(plain).get(channel(1)) }
        assertEquals(1, provider.requests.size)
    }
}
