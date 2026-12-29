package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Login
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.VaultResult
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.hosts.ProviderHost
import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.TitleState
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.secrets.PinVault
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import java.net.InetAddress
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fakes of connections, playback, hosts and secrets. */
class ConnectionPlaybackHostFakesTest {
    private val account = AccountId(1)
    private val list = OpenList(ChannelList.All(emptyList()), false)

    @Test
    fun connections() {
        val calls = Calls()
        val fake = FakeConnections(calls)
        val permit = FakePermit()
        calls.set("openForPlayback", permit)
        calls.set("openForSync", null)
        calls.set("openForPicture", null)
        calls.set("pauseCatalog", false)
        calls.set("catalogFree", flowOf(true))
        calls.set("playbackActive", MutableStateFlow(false))
        val ended = MutableSharedFlow<AccountId>()
        calls.set("playbackEnded", ended)
        fake.setLimit(account, 2, true)
        assertSame(permit, fake.openForPlayback(account))
        assertNull(fake.openForSync(account, false))
        assertNull(fake.openForPicture(account))
        assertFalse(fake.pauseCatalog(account))
        fake.resumeCatalog(account)
        assertTrue(runBlocking { fake.catalogFree(account).first() })
        assertFalse(fake.playbackActive.value)
        assertSame(ended, fake.playbackEnded)
        assertEquals(
            listOf("setLimit", "openForPlayback", "openForSync", "openForPicture", "pauseCatalog", "resumeCatalog",
                "catalogFree", "playbackActive", "playbackEnded"),
            calls.names(),
        )
        assertNoAnswer("openForPlayback") { FakeConnections().openForPlayback(account) }
    }

    @Test
    fun permit() {
        val calls = Calls()
        val fake = FakePermit(calls)
        val client = OkHttpClient()
        calls.set("isOpen", true)
        calls.set("requests", client)
        assertTrue(fake.isOpen)
        assertSame(client, fake.requests(client))
        fake.close()
        assertEquals(listOf("isOpen", "requests", "close"), calls.names())
        assertNoAnswer("requests") { FakePermit().requests(client) }
    }

    @Test
    fun tuner() {
        val calls = Calls()
        val fake = FakeTuner(calls)
        calls.set("state", MutableStateFlow<PlayerState>(PlayerState.Idle))
        calls.set("list", MutableStateFlow<OpenList?>(null))
        calls.set("stream", MutableStateFlow(null))
        fake.tune(Filter(ProfileId(1), false, false, null), TitleId(2), list, ListingId(3))
        fake.step(true)
        fake.useList(list)
        fake.retry()
        fake.stopTrying()
        fake.stop()
        fake.selectAudio("en")
        fake.selectSubtitles(null)
        assertEquals(PlayerState.Idle, fake.state.value)
        assertNull(fake.list.value)
        assertNull(fake.stream.value)
        assertEquals(
            listOf("tune", "step", "useList", "retry", "stopTrying", "stop", "selectAudio", "selectSubtitles", "state", "list", "stream"),
            calls.names(),
        )
        assertNoAnswer("state") { FakeTuner().state }
    }

    @Test
    fun titlePlayer() {
        val calls = Calls()
        val fake = FakeTitlePlayer(calls)
        calls.set("state", MutableStateFlow<TitleState>(TitleState.Idle))
        calls.set("progress", MutableStateFlow(Progress(1, 2, canSeek = true, soundNotSupported = false)))
        fake.play(Filter(ProfileId(1), false, false, null), MovieId(2), 3)
        fake.pause()
        fake.goOn()
        fake.seekTo(4)
        fake.retry()
        fake.stopTrying()
        fake.stop()
        assertEquals(TitleState.Idle, fake.state.value)
        assertEquals(1L, fake.progress.value.positionMs)
        assertEquals(listOf("play", "pause", "goOn", "seekTo", "retry", "stopTrying", "stop", "state", "progress"), calls.names())
        assertNoAnswer("state") { FakeTitlePlayer().state }
    }

    @Test
    fun leaving() {
        val calls = Calls()
        val fake = FakeLeaving(calls)
        calls.set("leave", LeaveAction.STOP)
        assertEquals(LeaveAction.STOP, fake.leave(true))
        fake.hidden()
        fake.windowClosed()
        assertEquals(listOf("leave", "hidden", "windowClosed"), calls.names())
        assertNoAnswer("leave") { FakeLeaving().leave(false) }
    }

    @Test
    fun clients() {
        val calls = Calls()
        val client = OkHttpClient()
        calls.set("client", client)
        assertSame(client, FakeClients(calls).client(ClientPurpose.STREAM))
        assertEquals(listOf("client"), calls.names())
        assertNoAnswer("client") { FakeClients().client(ClientPurpose.PICTURE) }
    }

    @Test
    fun hostList() {
        val calls = Calls()
        val fake = FakeHostList(calls)
        val pass = Pass(Purpose.SETTINGS)
        calls.set("allowed", true)
        calls.set("allowedAddress", true)
        calls.set("allowTyped", AutoCloseable { })
        calls.set("pictureHosts", MutableStateFlow(emptyList<String>()))
        calls.set("pictureNoticeNeeded", MutableStateFlow<Boolean?>(null))
        calls.set("publicHosts", listOf("guide.example.test"))
        calls.set("providerHosts", MutableStateFlow(listOf(ProviderHost("p.example.test", ProviderHost.Source.FIRST_ADDRESS))))
        calls.set("setProviderPictures", true)
        calls.set("setPublicGuides", true)
        calls.set("setChannelReference", true)
        assertTrue(fake.allowed("p.example.test", ClientPurpose.PROVIDER))
        assertTrue(fake.allowedAddress("p.example.test", InetAddress.getLoopbackAddress(), ClientPurpose.PROVIDER))
        fake.allowTyped("10.0.0.1").close()
        assertEquals(emptyList<String>(), fake.pictureHosts.value)
        assertNull(fake.pictureNoticeNeeded.value)
        assertEquals(listOf("guide.example.test"), fake.publicHosts)
        assertEquals("p.example.test", fake.providerHosts.value.single().host)
        runBlocking {
            fake.pictureNoticeSeen()
            assertTrue(fake.setProviderPictures(pass, true))
            assertTrue(fake.setPublicGuides(pass, true))
            assertTrue(fake.setChannelReference(pass, true))
        }
        assertEquals(
            listOf("allowed", "allowedAddress", "allowTyped", "pictureHosts", "pictureNoticeNeeded", "publicHosts",
                "providerHosts", "pictureNoticeSeen", "setProviderPictures", "setPublicGuides", "setChannelReference"),
            calls.names(),
        )
        assertNoAnswer("allowed") { FakeHostList().allowed("h", ClientPurpose.PROVIDER) }
    }

    @Test
    fun vault() {
        val calls = Calls()
        val fake = FakeVault(calls)
        val pass = Pass(Purpose.SETTINGS)
        calls.set("saveLogin", VaultResult.Ok(Unit))
        calls.set("username", VaultResult.Ok<String?>("user"))
        calls.set("removeLogin", VaultResult.Ok(Unit))
        runBlocking {
            assertEquals(VaultResult.Ok(Unit), fake.saveLogin(pass, account, Login("user", "pass")))
            assertEquals(VaultResult.Ok<String?>("user"), fake.username(pass, account))
            assertEquals(VaultResult.Ok(Unit), fake.removeLogin(pass, account))
        }
        assertEquals(listOf("saveLogin", "username", "removeLogin"), calls.names())
        assertNoAnswer("username") { runBlocking { FakeVault().username(pass, account) } }
    }

    @Test
    fun secretReader() {
        val calls = Calls()
        calls.set("login", VaultResult.Unreadable)
        runBlocking { assertEquals(VaultResult.Unreadable, FakeSecretReader(calls).login(account)) }
        assertEquals(listOf("login"), calls.names())
        assertNoAnswer("login") { runBlocking { FakeSecretReader().login(account) } }
    }

    @Test
    fun pinVault() {
        val calls = Calls()
        val fake: PinVault = FakePinVault(calls)
        calls.set("readPin", VaultResult.Ok<String?>("1234"))
        calls.set("savePin", true)
        runBlocking {
            assertEquals(VaultResult.Ok<String?>("1234"), fake.readPin())
            assertTrue(fake.savePin("1234", Pair(account, Login("user", "pass"))))
        }
        assertEquals(listOf("readPin", "savePin"), calls.names())
        assertNoAnswer("readPin") { runBlocking { FakePinVault().readPin() } }
    }
}
