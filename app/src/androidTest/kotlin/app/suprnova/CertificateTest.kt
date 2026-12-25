package app.suprnova

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A certificate that the user added is accepted by a debug build and refused by any other.
 * scripts/certificate-test.sh installs the certificate, starts the server and passes its address.
 */
@RunWith(AndroidJUnit4::class)
class CertificateTest {
    @Test
    fun aCertificateOfTheUserCountsOnlyInADebugBuild() {
        val address = InstrumentationRegistry.getArguments().getString("certificateServer")
        assumeTrue("needs scripts/certificate-test.sh", address != null)
        val context = ApplicationProvider.getApplicationContext<Context>()
        val debuggable = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0
        val connection = URL(address).openConnection() as HttpsURLConnection
        val accepted = try {
            connection.responseCode == 200
        } catch (refused: SSLHandshakeException) {
            Log.i("CertificateTest", "Refused: ${refused.message}")
            false
        } finally {
            connection.disconnect()
        }
        assertEquals("debuggable=$debuggable", debuggable, accepted)
    }
}
