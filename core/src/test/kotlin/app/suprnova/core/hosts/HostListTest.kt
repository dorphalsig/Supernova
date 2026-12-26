package app.suprnova.core.hosts

import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.SettingName
import app.suprnova.core.hosts.ClientPurpose.PICTURE
import app.suprnova.core.hosts.ClientPurpose.PROVIDER
import app.suprnova.core.hosts.ClientPurpose.PUBLIC_FILE
import app.suprnova.core.hosts.ClientPurpose.STREAM
import app.suprnova.core.hosts.ProviderHost.Source
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.StoredHost
import java.net.InetAddress
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val SERVER = "provider.example.test"
private const val OTHER = "other.example.test"
private const val REFERENCE = "raw.githubusercontent.com"
private const val GUIDE = "guide.example.test"

class HostListTest {
    private var setup = HostsSetup("http://$SERVER:8080", "https://backup.example.test", addresses = mapOf(SERVER to "203.0.113.1"))

    @After
    fun stop() = setup.scope.cancel()

    private fun <T> await(work: suspend () -> T): T = runBlocking { withTimeout(5_000) { work() } }

    @Test
    fun providerAndStreamReachTheServersOnly() {
        for (purpose in listOf(PROVIDER, STREAM)) {
            assertTrue(setup.list.allowed(SERVER, purpose))
            assertTrue(setup.list.allowed("BACKUP.example.test", purpose))
            assertFalse(setup.list.allowed(OTHER, purpose))
            assertFalse(setup.list.allowed(GUIDE, purpose))
        }
    }

    @Test
    fun aTypedAddressIsOpenForTheProviderUntilItIsClosed() {
        val first = setup.list.allowTyped("http://$OTHER:80")
        val second = setup.list.allowTyped("http://$OTHER:80")
        assertTrue(setup.list.allowed(OTHER, PROVIDER))
        assertTrue(setup.list.plainAllowed(OTHER))
        assertFalse(setup.list.allowed(OTHER, STREAM))
        assertFalse(setup.list.allowed(OTHER, PICTURE))
        first.close()
        first.close()
        assertTrue(setup.list.allowed(OTHER, PROVIDER))
        second.close()
        assertFalse(setup.list.allowed(OTHER, PROVIDER))
        setup.list.allowTyped("not an address").close()
    }

    @Test
    fun plainHttpNeedsAnHttpServerAddress() {
        assertTrue(setup.list.plainAllowed(SERVER))
        assertFalse(setup.list.plainAllowed("backup.example.test"))
    }

    @Test
    fun publicFilesNeedTheirSwitchAndTheNotice() {
        assertTrue(setup.list.allowed(REFERENCE, PUBLIC_FILE))
        assertTrue(setup.list.allowed(GUIDE, PUBLIC_FILE))
        assertFalse(setup.list.allowed(SERVER, PUBLIC_FILE))

        setup.scope.cancel()
        setup = HostsSetup("http://$SERVER").also { it.settings.put(SettingName.PRIVACY_NOTICE_SEEN, "0") }
        assertFalse(setup.list.allowed(REFERENCE, PUBLIC_FILE))
        assertFalse(setup.list.allowed(GUIDE, PUBLIC_FILE))
    }

    @Test
    fun eachSwitchClosesOnlyItsOwnHosts() {
        val pass = Pass(Purpose.SETTINGS)
        assertTrue(setup.list.allowed(GUIDE, PUBLIC_FILE))
        assertTrue(await { setup.list.setPublicGuides(pass, false) })
        assertFalse(setup.list.allowed(GUIDE, PUBLIC_FILE))
        assertTrue(setup.list.allowed(REFERENCE, PUBLIC_FILE))
        assertTrue(await { setup.list.setChannelReference(pass, false) })
        assertFalse(setup.list.allowed(REFERENCE, PUBLIC_FILE))
    }

    @Test
    fun otherPicturesNeedTheNoticeAndTheSwitch() {
        assertTrue(setup.list.allowed(SERVER, PICTURE))
        assertFalse(setup.list.allowed(OTHER, PICTURE))
        await { setup.list.pictureNoticeSeen() }
        assertTrue(setup.list.allowed(OTHER, PICTURE))
        assertTrue(await { setup.list.setProviderPictures(Pass(Purpose.SETTINGS), false) })
        assertFalse(setup.list.allowed(OTHER, PICTURE))
        assertTrue(setup.list.allowed(SERVER, PICTURE))
    }

    @Test
    fun aSwitchStaysWithoutAPassOrSpace() {
        setup.gate.calls.set("isValid", false)
        assertFalse(await { setup.list.setPublicGuides(Pass(Purpose.SETUP), false) })
        assertTrue(setup.list.allowed(GUIDE, PUBLIC_FILE))
        setup.gate.calls.set("isValid", true)
        setup.settings.full = true
        assertFalse(await { setup.list.setPublicGuides(Pass(Purpose.SETTINGS), false) })
        assertTrue(setup.list.allowed(GUIDE, PUBLIC_FILE))
    }

    @Test
    fun theNoticeIsUnknownUntilTheSlowDatabaseAnswers() {
        setup.store.rows.value = listOf(StoredHost(OTHER, HostPurpose.PICTURE, 0))
        val answer = CompletableDeferred<Unit>()
        setup.settings.ready = answer
        val needed = setup.list.pictureNoticeNeeded
        Thread.sleep(100)
        assertNull(needed.value)
        answer.complete(Unit)
        assertEquals(true, await { needed.first { it != null } })
        assertEquals(listOf(OTHER), setup.list.pictureHosts.value)
    }

    @Test
    fun theNoticeFollowsTheStoredHostsAndIsNotNeededAfterItWasSeen() {
        val needed = setup.list.pictureNoticeNeeded
        assertEquals(false, await { needed.first { it != null } })
        // A picture host that is a server of the account needs no notice.
        setup.store.rows.value = listOf(StoredHost(SERVER, HostPurpose.PICTURE, 0), StoredHost(OTHER, HostPurpose.PICTURE, 0))
        await { needed.first { it == true } }
        assertEquals(listOf(OTHER), setup.list.pictureHosts.value)
        await { setup.list.pictureNoticeSeen() }
        assertEquals(false, needed.value)
    }

    @Test
    fun eachProviderHostHasItsSource() {
        setup.store.rows.value = listOf(
            StoredHost("cdn.example.test", HostPurpose.PROVIDER, 0), StoredHost("cdn.example.test", HostPurpose.STREAM, 0),
            StoredHost("video.example.test", HostPurpose.STREAM, 0), StoredHost(SERVER, HostPurpose.PROVIDER, 0),
            StoredHost(OTHER, HostPurpose.PICTURE, 0),
        )
        val hosts = await { setup.list.providerHosts.first { it.isNotEmpty() } }
        assertEquals(
            listOf(
                ProviderHost(SERVER, Source.FIRST_ADDRESS), ProviderHost("backup.example.test", Source.OTHER_ADDRESS),
                ProviderHost("cdn.example.test", Source.REDIRECT), ProviderHost("video.example.test", Source.REDIRECT),
            ),
            hosts,
        )
    }

    @Test
    fun aChangedAccountArrivesAlsoWithoutAFlag() {
        assertFalse(setup.list.allowed(OTHER, PROVIDER))
        setup.account.value = HostsSetup.account("http://$OTHER")
        assertTrue(setup.list.allowed(OTHER, PROVIDER))
    }

    @Test
    fun theHomeNetworkIsRefusedUnlessAServerIsThereToo() {
        val home = listOf("127.0.0.1", "::1", "0.0.0.0", "10.1.2.3", "172.16.0.1", "192.168.1.1", "169.254.1.1", "fe80::1", "fd12::1", "fc00::1")
        for (address in home) assertFalse(address, setup.list.allowedAddress(OTHER, InetAddress.getByName(address), PROVIDER))
        for (address in listOf("203.0.113.5", "2001:db8::1", "172.32.0.1")) {
            assertTrue(address, setup.list.allowedAddress(OTHER, InetAddress.getByName(address), PICTURE))
        }
        val local = InetAddress.getByName("192.168.1.20")
        setup.account.value = HostsSetup.account("http://192.168.1.10")
        for (purpose in ClientPurpose.entries) assertTrue(setup.list.allowedAddress(OTHER, local, purpose))
    }

    @Test
    fun aTypedHomeAddressCountsForTheProviderOnly() {
        val local = InetAddress.getByName("192.168.1.10")
        setup.list.allowTyped("http://192.168.1.10").use {
            assertTrue(setup.list.allowedAddress("192.168.1.10", local, PROVIDER))
            assertFalse(setup.list.allowedAddress("192.168.1.10", local, STREAM))
        }
        assertFalse(setup.list.allowedAddress("192.168.1.10", local, PROVIDER))
    }

    @Test
    fun thePublicHostsAreThoseOfTheGuideSources() = assertEquals(listOf(GUIDE), setup.list.publicHosts)
}
