package app.suprnova.core

import android.content.Context
import androidx.core.content.getSystemService
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.suprnova.core.testing.FakeClock
import com.tngtech.archunit.core.importer.ClassFileImporter
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.slf4j.LoggerFactory

/** Calls one function of each library that runs without a device, so that a version conflict shows. */
@RunWith(AndroidJUnit4::class)
class LibrariesTest {
    @Test
    fun coroutinesAndTurbine() = runTest {
        flowOf(1).test {
            assertEquals(1, awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun serialization() {
        assertEquals(1, Json.parseToJsonElement("""{"a":1}""").jsonObject.getValue("a").jsonPrimitive.int)
    }

    @Test
    fun okHttpWithTlsAgainstMockWebServer() {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        val server = MockWebServer()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(certificate).build().sslSocketFactory())
        server.enqueue(MockResponse(body = "ok"))
        server.start()
        val trust = HandshakeCertificates.Builder().addTrustedCertificate(certificate.certificate).build()
        val client = OkHttpClient.Builder().sslSocketFactory(trust.sslSocketFactory(), trust.trustManager).build()
        val url = server.url("/").newBuilder().host("localhost").build()
        client.newCall(Request.Builder().url(url).build()).execute().use { assertEquals("ok", it.body.string()) }
        server.close()
    }

    @Test
    fun archUnit() {
        assertTrue(ClassFileImporter().importClasses(FakeClock::class.java).contain(FakeClock::class.java))
    }

    @Test
    fun coreKtxAndLog() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertNotNull(context.getSystemService<android.app.UiModeManager>())
        LoggerFactory.getLogger("test").info("The log interface is there")
    }

    @Test
    fun guideSourcesAndTexts() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val text = context.assets.open("guide-sources.json").bufferedReader().use { it.readText() }
        assertTrue(Json.parseToJsonElement(text).jsonObject.isNotEmpty())
        assertEquals("Today", context.getString(R.string.common_today))
        assertEquals("Tomorrow", context.getString(R.string.common_tomorrow))
    }
}
