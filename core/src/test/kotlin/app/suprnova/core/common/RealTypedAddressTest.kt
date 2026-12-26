package app.suprnova.core.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RealTypedAddressTest {
    private val typed = RealTypedAddress()

    @Test fun spacesAreRemovedAndTheSchemeIsAdded() = assertEquals("http://tv.example:8080", typed.clean("  tv.example:8080 "))

    @Test fun aTypedSchemeStays() {
        assertEquals("https://tv.example", typed.clean("HTTPS://TV.example:443"))
        assertEquals("http://tv.example", typed.clean("http://tv.example/"))
    }

    @Test fun pathQueryAndFragmentAreRemoved() =
        assertEquals("http://tv.example:25461", typed.clean("http://tv.example:25461/get.php?username=a&password=b#c"))

    @Test fun aLoginBeforeTheHostIsNotKept() = assertEquals("http://tv.example", typed.clean("zebra:quartz@tv.example"))

    @Test fun anIpv6HostKeepsItsBrackets() = assertEquals("http://[::1]:8080", typed.clean("[::1]:8080/x"))

    @Test fun whatIsNoWebAddressGivesNull() {
        listOf("", "   ", "tv example", "tv.example:99999", "http://", "ftp://tv.example").forEach {
            assertNull(it, typed.clean(it))
        }
    }
}
