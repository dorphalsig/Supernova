package app.suprnova.fakeprovider

import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test

class LibrariesTest {
    @Test
    fun mockWebServerAnswersOnAComputer() {
        val server = MockWebServer()
        server.enqueue(MockResponse(body = "ok"))
        server.start()
        OkHttpClient().newCall(Request.Builder().url(server.url("/")).build()).execute()
            .use { assertEquals("ok", it.body.string()) }
        server.close()
    }
}
