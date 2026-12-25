package app.suprnova

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.xmlpull.v1.XmlPullParser

/** Android reads `debug-overrides` in a debug build only, so certificates of the user must stand there alone. */
@RunWith(AndroidJUnit4::class)
class NetworkSecurityConfigTest {
    @Test
    fun certificatesOfTheUserCountOnlyInADebugBuild() {
        assertEquals(listOf("network-security-config/debug-overrides/trust-anchors" to "user"), certificates())
    }

    /** Each `certificates` element as the path of its parents and its source. */
    private fun certificates(): List<Pair<String, String>> {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val parser = context.resources.getXml(R.xml.network_security_config)
        val path = mutableListOf<String>()
        val found = mutableListOf<Pair<String, String>>()
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "certificates") {
                        found += path.joinToString("/") to parser.getAttributeValue(null, "src")
                    }
                    path += parser.name
                }
                XmlPullParser.END_TAG -> path.removeAt(path.lastIndex)
            }
        }
        return found
    }
}
