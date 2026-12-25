package app.suprnova.core.common

import app.suprnova.core.screens.Field
import app.suprnova.core.xc.StreamAddress
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Test

/** Can a login or an address reach a log through toString? */
class NoSecretInToStringTest {
    @Test fun login() = assertEquals("Login", Login("viewer", "secret").toString())

    @Test fun serverAddress() = assertEquals("server 2", ServerAddress(ServerNumber(2), "http://provider.example:8080").toString())

    @Test fun streamAddress() = assertEquals(
        "stream",
        StreamAddress("http://provider.example/live/viewer/secret/1.ts".toHttpUrl(), isHls = false).toString(),
    )

    @Test fun passwordField() = assertEquals("Field", Field("secret", error = null, marked = false).toString())
}
