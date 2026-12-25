package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.VaultResult
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.LoginAnswer
import app.suprnova.core.profiles.OwnerResult
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.PinResult
import app.suprnova.core.profiles.ProfileFacts
import app.suprnova.core.profiles.Purpose
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream

/** Fakes of the profile, device, text and log interfaces. */
class ProfileAndCommonFakesTest {

    @Test
    fun gate() {
        val calls = Calls()
        val fake = FakeGate(calls)
        val pass = Pass(Purpose.SETUP)
        calls.set("startSetup", pass)
        calls.set("setFirstPin", true)
        calls.set("finishSetup", true)
        calls.set("tryPin", PinResult.Wrong)
        calls.set("waiting", null)
        calls.set("proveOwner", OwnerResult.NoAnswer)
        calls.set("setNewPin", true)
        calls.set("isValid", false)
        val ended = MutableSharedFlow<Unit>()
        calls.set("passesEnded", ended)
        calls.set("filter", Filter(ProfileId(1), false, false, null))
        runBlocking {
            assertSame(pass, fake.startSetup())
            assertTrue(fake.setFirstPin(pass, "1234"))
            assertTrue(fake.finishSetup(pass))
            assertEquals(PinResult.Wrong, fake.tryPin("1234", Purpose.SETTINGS))
            assertNull(fake.waiting())
            assertEquals(OwnerResult.NoAnswer, fake.proveOwner(AccountId(1), Login("user", "pass")))
            assertTrue(fake.setNewPin(pass, "1234"))
        }
        assertFalse(fake.isValid(pass, Purpose.SETUP))
        fake.close(pass)
        fake.hidden()
        assertSame(ended, fake.passesEnded)
        runBlocking { fake.filter(ProfileId(1)) }
        assertEquals(
            listOf("startSetup", "setFirstPin", "finishSetup", "tryPin", "waiting", "proveOwner", "setNewPin",
                "isValid", "close", "hidden", "passesEnded", "filter"),
            calls.names(),
        )
        assertNoAnswer("startSetup") { runBlocking { FakeGate().startSetup() } }
    }

    @Test
    fun gateMemory() {
        val calls = Calls()
        val fake = FakeGateMemory(calls)
        calls.set("readPin", VaultResult.Ok<String?>("1234"))
        calls.set("savePin", true)
        calls.set("savedLogin", VaultResult.Unreadable)
        calls.set("checkAtServers", LoginAnswer.RIGHT)
        calls.set("failures", 0)
        calls.set("waitStarted", null)
        calls.set("setupFinished", true)
        calls.set("saveSetupFinished", true)
        calls.set("profile", ProfileFacts(ProfileType.OWNER, null))
        calls.set("elapsedRealtime", 5L)
        runBlocking {
            assertEquals(VaultResult.Ok<String?>("1234"), fake.readPin())
            assertTrue(fake.savePin("1234", null))
            assertEquals(VaultResult.Unreadable, fake.savedLogin(AccountId(1)))
            assertEquals(LoginAnswer.RIGHT, fake.checkAtServers(AccountId(1), Login("user", "pass")))
            assertEquals(0, fake.failures())
            fake.saveFailures(1, null)
            assertNull(fake.waitStarted())
            assertTrue(fake.setupFinished())
            assertTrue(fake.saveSetupFinished())
            assertEquals(ProfileType.OWNER, fake.profile(ProfileId(1)).type)
        }
        assertEquals(5L, fake.elapsedRealtime())
        assertEquals(
            listOf("readPin", "savePin", "savedLogin", "checkAtServers", "failures", "saveFailures", "waitStarted",
                "setupFinished", "saveSetupFinished", "profile", "elapsedRealtime"),
            calls.names(),
        )
        assertNoAnswer("failures") { runBlocking { FakeGateMemory().failures() } }
    }

    @Test
    fun deviceFacts() {
        val calls = Calls()
        val fake = FakeDeviceFacts(calls)
        calls.set("type", DeviceType.TV)
        calls.set("country", "DE")
        calls.set("totalMemory", 2_000_000_000L)
        calls.set("hasNetwork", true)
        calls.set("appVersion", "1.0-test")
        assertEquals(DeviceType.TV, fake.type)
        assertEquals("DE", fake.country)
        assertEquals(2_000_000_000L, fake.totalMemory)
        assertTrue(fake.hasNetwork)
        assertEquals("1.0-test", fake.appVersion)
        assertEquals(listOf("type", "country", "totalMemory", "hasNetwork", "appVersion"), calls.names())
        assertNoAnswer("type") { FakeDeviceFacts().type }
    }

    @Test
    fun typedAddress() {
        val calls = Calls()
        calls.set("clean", "http://example.test")
        assertEquals("http://example.test", FakeTypedAddress(calls).clean("x"))
        assertEquals(listOf("clean"), calls.names())
        assertNoAnswer("clean") { FakeTypedAddress().clean("x") }
    }

    @Test
    fun logFile() {
        val calls = Calls()
        val fake = FakeLogFile(calls)
        val target = ByteArrayOutputStream()
        calls.set("prepare", true)
        calls.set("writeTo", true)
        calls.set("writeToSharedStorage", "/storage/log.txt")
        fake.setDebug(true)
        runBlocking {
            assertTrue(fake.prepare())
            assertTrue(fake.writeTo(target))
            assertEquals("/storage/log.txt", fake.writeToSharedStorage())
        }
        assertEquals(listOf("setDebug", "prepare", "writeTo", "writeToSharedStorage"), calls.names())
        assertEquals(true, calls.made[0].second[0])
        assertNoAnswer("prepare") { runBlocking { FakeLogFile().prepare() } }
    }
}
