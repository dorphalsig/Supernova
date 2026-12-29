package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakePermit
import app.suprnova.core.parts.FakePinVault
import app.suprnova.core.parts.FakeSecretReader
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.profiles.LoginAnswer
import app.suprnova.core.profiles.OwnerResult
import app.suprnova.core.profiles.ProfileFacts
import app.suprnova.core.profiles.RealGate
import app.suprnova.core.secrets.RealVault
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.LoginCheck
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the memory of the PIN guard ask the right parts, and does a wait survive only as long as the device runs? */
@RunWith(AndroidJUnit4::class)
class GateMemoryTest {
    /** [FakeSettings][app.suprnova.core.parts.FakeSettings] has one answer for all names, but here three belong together. */
    private class SettingsInMemory : Settings {
        val values = mutableMapOf<SettingName, String>()
        var full = false
        override fun flag(name: SettingName): StateFlow<Boolean> = error("not used")
        override suspend fun get(name: SettingName): String? = values[name]
        override suspend fun set(name: SettingName, value: String): Written<Unit> =
            if (full) Written.StorageFull else Written.Ok(Unit).also { values[name] = value }
    }

    private val pins = FakePinVault()
    private val secrets = FakeSecretReader()
    private val settings = SettingsInMemory()
    private val users = FakeUserStore()
    private val connections = FakeConnections()
    private val servers = FakeServers()
    private val sync = FakeSyncQueue()
    private var boots = 7
    private val memory = RealGateMemory(
        pins, secrets, { settings }, { users }, { connections }, { servers }, { sync }, { 5_000 }, { boots },
    )
    private val id = AccountId(1)
    private val login = Login("viewer", "secret")

    @Test
    fun graphGivesOneVaultAndTheRealMemory() {
        val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())
        assertTrue(graph.vault is RealVault)
        assertSame(graph.vault, graph.secretReader)
        assertSame(graph.vault, graph.pinVault)
        assertTrue(graph.gateMemory is RealGateMemory)
        assertTrue(graph.gateMemory.elapsedRealtime() > 0)
    }

    @Test
    fun pinAndLoginComeFromTheVault() = runTest {
        pins.calls.set("readPin", VaultResult.Ok("1234"))
        pins.calls.set("savePin", false)
        secrets.calls.set("login", VaultResult.Unreadable)
        assertEquals(VaultResult.Ok("1234"), memory.readPin())
        assertFalse(memory.savePin("5678", id to login))
        assertEquals("savePin" to listOf("5678", id to login), pins.calls.made.last())
        assertEquals(VaultResult.Unreadable, memory.savedLogin(id))
        assertEquals("login" to listOf<Any?>(id), secrets.calls.made.single())
    }

    /** No PIN was typed, so only this memory learns that the stored login couldn't be read. */
    @Test
    fun aResetThatSavesAnUnreadableLoginAgainLoadsTheListsAgain() = runTest {
        secrets.calls.set("login", VaultResult.Unreadable)
        connections.calls.set("openForSync", FakePermit())
        servers.calls.set("checkTyped", LoginCheck.Expired(null))
        val gate = RealGate { memory }
        val pass = (gate.proveOwner(id, login) as OwnerResult.Right).pass
        pins.calls.set("savePin", false)
        assertFalse(gate.setNewPin(pass, "5678"))
        assertEquals(emptyList<String>(), sync.calls.names())
        pins.calls.set("savePin", true)
        assertTrue(gate.setNewPin(pass, "5678"))
        assertEquals(listOf("start" to listOf<Any?>(id, SyncQueue.Reason.MANUAL)), sync.calls.made)
    }

    @Test
    fun aPinSavedWithoutALoginLoadsNothing() = runTest {
        pins.calls.set("savePin", true)
        assertTrue(memory.savePin("5678", null))
        assertEquals(emptyList<String>(), sync.calls.names())
    }

    @Test
    fun eachAnswerOfTheServersHasItsMeaningAndThePermitIsClosed() = runTest {
        val facts = AccountFacts(null, 1, 0, allowsTs = true, allowsHls = true)
        val meanings = mapOf(
            LoginCheck.Right(null, facts) to LoginAnswer.RIGHT, LoginCheck.Expired(null) to LoginAnswer.RIGHT,
            LoginCheck.WrongLogin to LoginAnswer.WRONG, LoginCheck.TooManyRequests to LoginAnswer.NO_ANSWER,
            LoginCheck.NoAnswer to LoginAnswer.NO_ANSWER, LoginCheck.NotNow to LoginAnswer.NO_ANSWER,
            LoginCheck.LoginUnreadable to LoginAnswer.NO_ANSWER, LoginCheck.OtherCode(511) to LoginAnswer.NO_ANSWER,
        )
        for ((check, answer) in meanings) {
            val permit = FakePermit()
            connections.calls.set("openForSync", permit)
            servers.calls.set("checkTyped", check)
            assertEquals(answer, memory.checkAtServers(id, login))
            assertEquals("openForSync" to listOf<Any?>(id, true), connections.calls.made.last())
            assertEquals("checkTyped" to listOf(permit, id, login), servers.calls.made.last())
            assertEquals(listOf("close"), permit.calls.names())
        }
    }

    @Test
    fun withoutAPermitNoServerIsAsked() = runTest {
        connections.calls.set("openForSync", null)
        assertEquals(LoginAnswer.NO_ANSWER, memory.checkAtServers(id, login))
        assertEquals(emptyList<String>(), servers.calls.names())
    }

    @Test
    fun theCountAndTheWaitAreKept() = runTest {
        assertEquals(0, memory.failures())
        assertEquals(null, memory.waitStarted())
        memory.saveFailures(5, 4_000)
        assertEquals(5, memory.failures())
        assertEquals(4_000L, memory.waitStarted())
        assertEquals(5_000L, memory.elapsedRealtime())
        memory.saveFailures(0, null)
        assertEquals(0, memory.failures())
        assertEquals(null, memory.waitStarted())
    }

    @Test
    fun afterARestartOfTheDeviceTheWaitIsUnknownAndTheCountStays() = runTest {
        memory.saveFailures(5, 4_000)
        boots++
        assertEquals(null, memory.waitStarted())
        assertEquals(5, memory.failures())
    }

    @Test
    fun theEndOfTheSetupIsSavedUnlessTheStorageIsFull() = runTest {
        assertFalse(memory.setupFinished())
        settings.full = true
        assertFalse(memory.saveSetupFinished())
        memory.saveFailures(1, null)
        assertFalse(memory.setupFinished())
        assertEquals(0, memory.failures())
        settings.full = false
        assertTrue(memory.saveSetupFinished())
        assertTrue(memory.setupFinished())
        assertEquals("1", settings.values[SettingName.SETUP_FINISHED])
    }

    @Test
    fun theProfileGivesItsTypeAndAge() = runTest {
        val type = ProfileType.entries.first()
        users.calls.set("profile", flowOf(Profile(ProfileId(3), type, "", 0, false, 12, null, null, null, null, null, emptyList())))
        assertEquals(ProfileFacts(type, 12), memory.profile(ProfileId(3)))
        assertEquals("profile" to listOf<Any?>(ProfileId(3)), users.calls.made.single())
    }
}
