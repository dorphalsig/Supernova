package app.suprnova.core.profiles

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.VaultResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

/** Does only the login of the provider replace a forgotten PIN? The memory fails the test if the servers are asked without need. */
class ForgotPinTest {
    private val id = AccountId(1)
    private val login = Login("viewer", "secret")
    private val otherLogin = Login("viewer", "Secret")
    private val memory = GateMemoryInMemory().apply { logins = VaultResult.Ok(mapOf(id to login)) }
    private val gate = RealGate { memory }

    private suspend fun prove(typed: Login = login) = gate.proveOwner(id, typed)

    @Test
    fun theSavedLoginAllowsOneNewPinWithoutTheServers() = runTest {
        repeat(3) { gate.tryPin("0000", Purpose.SETTINGS) }
        val pass = (prove() as OwnerResult.Right).pass
        assertEquals(0, memory.count)
        assertTrue(gate.isValid(pass, Purpose.NEW_PIN))
        assertFalse(gate.setNewPin(pass, "56"))
        memory.vaultFails = true
        assertFalse(gate.setNewPin(pass, "5678"))
        memory.vaultFails = false
        assertTrue("A new try is possible", gate.setNewPin(pass, "5678"))
        assertNull("The saved login stays as it is", memory.savedWithPin)
        assertFalse(gate.setNewPin(pass, "9999"))
        assertTrue(gate.tryPin("5678", Purpose.SETTINGS) is PinResult.Correct)
    }

    @Test
    fun aWrongLoginSharesTheCountAndTheWaitsOfTheWrongPin() = runTest {
        repeat(3) { gate.tryPin("0000", Purpose.SETTINGS) }
        assertEquals(OwnerResult.Wrong, prove(otherLogin))
        assertNull(gate.waiting())
        assertEquals(OwnerResult.Wrong, prove(Login("Viewer", "secret")))
        assertEquals(5, memory.count)
        assertEquals(OwnerResult.WaitUntil(60), prove())
        assertEquals(PinResult.WaitUntil(60), gate.tryPin("1234", Purpose.SETTINGS))
        memory.pass(1.minutes)
        assertTrue(prove() is OwnerResult.Right)
    }

    @Test
    fun anAccountWithoutASavedLoginIsWrong() = runTest {
        assertEquals(OwnerResult.Wrong, gate.proveOwner(AccountId(2), login))
        assertEquals(1, memory.count)
    }

    @Test
    fun aLoginThatAServerConfirmedIsSavedWithTheNewPin() = runTest {
        memory.logins = VaultResult.Unreadable
        memory.count = 2
        memory.servers = {
            assertEquals("Ending the app during the check must not help", 3, memory.count)
            LoginAnswer.RIGHT
        }
        val pass = (prove() as OwnerResult.Right).pass
        assertEquals(0, memory.count)
        assertTrue(gate.setNewPin(pass, "5678"))
        assertEquals(id to login, memory.savedWithPin)
    }

    @Test
    fun aLoginThatAServerRefusedCounts() = runTest {
        memory.logins = VaultResult.Unreadable
        memory.servers = { LoginAnswer.WRONG }
        repeat(5) { assertEquals(OwnerResult.Wrong, prove()) }
        assertEquals(OwnerResult.WaitUntil(60), prove())
    }

    @Test
    fun noAnswerChangesNothing() = runTest {
        memory.logins = VaultResult.Unreadable
        memory.servers = { LoginAnswer.NO_ANSWER }
        repeat(6) { assertEquals(OwnerResult.NoAnswer, prove()) }
        assertEquals(0, memory.count)
        // After a wait that is over, no new one may begin.
        repeat(5) { gate.tryPin("0000", Purpose.SETTINGS) }
        val started = memory.started
        memory.pass(1.minutes)
        assertEquals(OwnerResult.NoAnswer, prove())
        assertEquals(5, memory.count)
        assertEquals(started, memory.started)
        assertNull(gate.waiting())
        assertEquals(VaultResult.Ok("1234"), memory.pin)
    }

    @Test
    fun hidingTheAppEndsTheWayAndTheOldPinStays() = runTest {
        val before = (prove() as OwnerResult.Right).pass
        gate.hidden()
        assertFalse(gate.setNewPin(before, "5678"))
        // Also while the servers are asked.
        memory.logins = VaultResult.Unreadable
        memory.servers = { gate.hidden(); LoginAnswer.RIGHT }
        assertFalse(gate.setNewPin((prove() as OwnerResult.Right).pass, "5678"))
        assertEquals(VaultResult.Ok("1234"), memory.pin)
    }
}
