package app.suprnova.core.hosts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.HostRefusedException.Reason
import app.suprnova.core.common.StartLimit
import app.suprnova.core.connections.RealConnections
import app.suprnova.core.hosts.ClientPurpose.PICTURE
import app.suprnova.core.hosts.ClientPurpose.PROVIDER
import app.suprnova.core.hosts.ClientPurpose.PUBLIC_FILE
import app.suprnova.core.hosts.ClientPurpose.STREAM
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import java.net.InetAddress
import java.net.ProtocolException
import java.util.concurrent.TimeUnit
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "provider.example.test"
private const val OTHER = "other.example.test"
private const val THIRD = "third.example.test"
private const val REFERENCE = "raw.githubusercontent.com"

/** Every name leads to this machine. The HostList sees [SERVER] at a public address unless a test says otherwise. */
class ClientsTest {
    private val certificate = HeldCertificate.Builder()
        .apply { listOf(SERVER, OTHER, THIRD, REFERENCE).forEach { addSubjectAlternativeName(it) } }
        .build()
    private val trusted = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
    private val plain = MockWebServer().apply { start() }
    private val secure = MockWebServer().apply {
        useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        start()
    }
    private val base = OkHttpClient.Builder()
        .dns { listOf(InetAddress.getByName("127.0.0.1")) }
        .sslSocketFactory(trusted.sslSocketFactory(), trusted.trustManager)
        .callTimeout(10, TimeUnit.SECONDS)
        .build()
    private var setup = HostsSetup(url(plain, SERVER), url(secure, SERVER), addresses = mapOf(SERVER to "192.168.0.2"))
    private var clients = RealClients(setup.list, base)

    @After
    fun stop() {
        setup.scope.cancel()
        plain.close()
        secure.close()
    }

    private fun url(server: MockWebServer, host: String, path: String = "/") =
        server.url(path).newBuilder().host(host).build().toString()

    private fun use(vararg servers: String, addresses: Map<String, String> = mapOf(SERVER to "192.168.0.2")) {
        setup.scope.cancel()
        setup = HostsSetup(*servers, public = listOf(OTHER), addresses = addresses)
        clients = RealClients(setup.list, base)
    }

    @Test
    fun aRequestMayAskForMoreTimeUntilItsAnswerBegins() {
        val limits = mutableListOf<Int>()
        clients = RealClients(setup.list, base.newBuilder().addNetworkInterceptor { limits += it.readTimeoutMillis(); it.proceed(it.request()) }.build())
        repeat(2) { plain.enqueue(MockResponse()) }
        val request = Request.Builder().url(url(plain, SERVER))
        for (tagged in listOf(request.build(), request.tag(StartLimit::class.java, StartLimit(30.seconds)).build())) {
            clients.client(PROVIDER).newCall(tagged).execute().close()
        }
        assertEquals(listOf(8_000, 30_000), limits)
    }

    private fun get(purpose: ClientPurpose, address: String): String =
        clients.client(purpose).newCall(Request.Builder().url(address).build()).execute().use { it.body.string() }

    private fun refusal(purpose: ClientPurpose, address: String): Reason =
        assertThrows(HostRefusedException::class.java) { get(purpose, address) }.reason

    /** The hosts of redirects are saved in the background. */
    private fun savedHosts(purpose: HostPurpose): List<String> = runBlocking {
        withTimeout(5_000) { setup.store.rows.first { rows -> rows.any { it.purpose == purpose } } }
    }.filter { it.purpose == purpose }.map { it.name }

    private fun redirect(to: String, code: Int = 302) = MockResponse.Builder().code(code).addHeader("Location", to).build()

    @Test
    fun providerAndStreamAreRedirectedAnywhereAndTheHostIsKept() {
        for ((purpose, kept) in listOf(PROVIDER to HostPurpose.PROVIDER, STREAM to HostPurpose.STREAM)) {
            plain.enqueue(redirect(url(plain, OTHER, "/next")))
            plain.enqueue(MockResponse(body = "ok"))
            assertEquals("ok", get(purpose, url(plain, SERVER)))
            assertEquals(listOf(OTHER), savedHosts(kept))
        }
    }

    /** As Settings does it, so that the next request sees the value. */
    private fun providerPictures(on: Boolean) = assertTrue(runBlocking { setup.list.setProviderPictures(Pass(Purpose.SETTINGS), on) })

    @Test(timeout = 10_000)
    fun aRedirectDoesNotWaitForTheSave() {
        setup.store.busy = true
        for (purpose in listOf(PROVIDER, STREAM, PICTURE)) {
            plain.enqueue(redirect(url(plain, OTHER, "/next")))
            plain.enqueue(MockResponse(body = "ok"))
            assertEquals("ok", get(purpose, url(plain, SERVER)))
        }
    }

    @Test
    fun aRefusedHostGetsNoRequest() {
        // With the switch off, a picture from another host is refused too.
        providerPictures(false)
        for (purpose in ClientPurpose.entries) assertEquals(Reason.NOT_ALLOWED, refusal(purpose, url(plain, THIRD)))
        assertEquals(0, plain.requestCount)
    }

    @Test
    fun aRequestOfAProviderToARedirectHostIsRefused() {
        plain.enqueue(redirect(url(plain, OTHER)))
        plain.enqueue(MockResponse(body = "ok"))
        get(PROVIDER, url(plain, SERVER))
        assertEquals(Reason.NOT_ALLOWED, refusal(PROVIDER, url(plain, OTHER)))
    }

    @Test
    fun thePartsOfAnHlsStreamMayBeAnywhere() {
        val playlist = """
            #EXTM3U
            #EXT-X-KEY:METHOD=AES-128,URI="${url(plain, THIRD, "/key")}"
            #EXTINF:4,
            ${url(plain, OTHER, "/part.ts")}
        """.trimIndent()
        plain.enqueue(MockResponse(body = playlist))
        repeat(2) { plain.enqueue(MockResponse(body = "video")) }
        assertEquals(playlist, get(STREAM, url(plain, SERVER, "/live.m3u8")))
        assertEquals("video", get(STREAM, url(plain, OTHER, "/part.ts")))
        assertEquals("video", get(STREAM, url(plain, THIRD, "/key")))
        // Only the player may go there, and a picture while the switch is on.
        providerPictures(false)
        assertEquals(Reason.NOT_ALLOWED, refusal(PROVIDER, url(plain, OTHER)))
        assertEquals(Reason.NOT_ALLOWED, refusal(PICTURE, url(plain, OTHER)))
    }

    @Test
    fun aRedirectedStreamAsksItsNewHostForTheParts() {
        plain.enqueue(redirect(url(plain, OTHER, "/live.m3u8")))
        plain.enqueue(MockResponse(body = "#EXTM3U\npart.ts"))
        plain.enqueue(MockResponse(body = "video"))
        get(STREAM, url(plain, SERVER))
        assertEquals("video", get(STREAM, url(plain, OTHER, "/part.ts")))
    }

    @Test
    fun onlyAnHttpServerAddressAllowsPlainHttp() {
        use(url(secure, SERVER))
        assertEquals(Reason.NOT_ALLOWED, refusal(PROVIDER, url(plain, SERVER)))
        plain.enqueue(MockResponse(body = "video"))
        assertEquals("video", get(STREAM, url(plain, SERVER)))
        plain.enqueue(MockResponse(body = "picture"))
        assertEquals("picture", get(PICTURE, url(plain, SERVER)))
    }

    @Test
    fun publicFilesUseHttpsOnly() {
        use(url(plain, "localhost"))
        assertEquals(Reason.NOT_ALLOWED, refusal(PUBLIC_FILE, url(plain, REFERENCE)))
        secure.enqueue(MockResponse(body = "file"))
        assertEquals("file", get(PUBLIC_FILE, url(secure, REFERENCE)))
    }

    @Test
    fun providerAndPublicFilesStayOnHttps() {
        use(url(secure, SERVER), url(plain, "localhost"))
        for ((purpose, host) in listOf(PROVIDER to SERVER, PUBLIC_FILE to REFERENCE)) {
            secure.enqueue(redirect(url(plain, OTHER)))
            assertEquals(Reason.HTTPS_TO_HTTP, refusal(purpose, url(secure, host)))
        }
        assertEquals(0, plain.requestCount)
    }

    @Test
    fun streamsAndPicturesMayLeaveHttps() {
        use(url(secure, SERVER), url(plain, "localhost"))
        for (purpose in listOf(STREAM, PICTURE)) {
            secure.enqueue(redirect(url(plain, "localhost")))
            plain.enqueue(MockResponse(body = "ok"))
            assertEquals("ok", get(purpose, url(secure, SERVER)))
        }
    }

    @Test
    fun publicFilesAndPicturesAreRedirectedToAllowedHostsOnly() {
        use(url(plain, "localhost"))
        secure.enqueue(redirect(url(secure, THIRD)))
        assertEquals(Reason.NOT_ALLOWED, refusal(PUBLIC_FILE, url(secure, REFERENCE)))
        providerPictures(false)
        plain.enqueue(redirect(url(plain, THIRD)))
        assertEquals(Reason.NOT_ALLOWED, refusal(PICTURE, url(plain, "localhost")))

        secure.enqueue(redirect(url(secure, OTHER)))
        secure.enqueue(MockResponse(body = "file"))
        assertEquals("file", get(PUBLIC_FILE, url(secure, REFERENCE)))

        providerPictures(true)
        plain.enqueue(redirect(url(plain, THIRD)))
        plain.enqueue(MockResponse(body = "picture"))
        assertEquals("picture", get(PICTURE, url(plain, "localhost")))
        assertEquals(listOf(THIRD), savedHosts(HostPurpose.PICTURE))
    }

    @Test
    fun theSixthRedirectInARowIsAnError() {
        repeat(5) { plain.enqueue(redirect("/again", listOf(301, 302, 303, 307, 308)[it])) }
        plain.enqueue(MockResponse(body = "ok"))
        assertEquals("ok", get(PROVIDER, url(plain, SERVER)))
        repeat(6) { plain.enqueue(redirect("/again")) }
        assertThrows(ProtocolException::class.java) { get(PROVIDER, url(plain, SERVER)) }
        assertEquals(12, plain.requestCount)
    }

    @Test
    fun aRedirectIntoTheHomeNetworkIsRefused() {
        use(url(plain, SERVER), addresses = mapOf(SERVER to "203.0.113.1"))
        // The server itself resolves to a public address for the HostList, the redirect goes to this machine.
        for (target in listOf(url(plain, OTHER), url(plain, "127.0.0.1"))) {
            plain.enqueue(redirect(target))
            assertEquals(Reason.HOME_NETWORK, refusal(PROVIDER, url(plain, SERVER)))
        }
        assertEquals(2, plain.requestCount)
    }

    @Test
    fun redirectsWorkWithTheOneSocketOfAPermit() {
        val connections = RealConnections()
        connections.setLimit(AccountId(1), 1, catalogCounts = true)
        val requests = connections.openForSync(AccountId(1), onScreen = true)!!.requests(clients.client(PROVIDER))
        plain.enqueue(redirect("/next"))
        plain.enqueue(MockResponse(body = "ok"))
        val request = Request.Builder().url(url(plain, SERVER)).build()
        assertEquals("ok", requests.newCall(request).execute().use { it.body.string() })
    }

    @Test
    fun requestsHoldNothingAboutDeviceAccountOrProfile() {
        plain.enqueue(redirect(url(plain, OTHER)))
        plain.enqueue(MockResponse(body = "ok"))
        val request = Request.Builder().url(url(plain, SERVER)).header("User-Agent", "a player on a device").build()
        clients.client(PROVIDER).newCall(request).execute().close()
        repeat(2) {
            val headers = plain.takeRequest().headers
            assertEquals("Suprnova", headers["User-Agent"])
            assertNull(headers["Cookie"])
            assertEquals(emptySet<String>(), headers.names().map { it.lowercase() }.toSet() - setOf("user-agent", "host", "connection", "accept-encoding"))
        }
    }
}
