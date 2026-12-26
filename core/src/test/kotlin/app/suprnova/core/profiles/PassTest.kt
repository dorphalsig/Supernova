package app.suprnova.core.profiles

import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.VaultResult
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** Is a pass good only for its purpose, and only until it ends? */
class PassTest {
    private val memory = GateMemoryInMemory()
    private val gate = RealGate { memory }

    private suspend fun pass(purpose: Purpose) = (gate.tryPin("1234", purpose) as PinResult.Correct).pass

    @Test
    fun aPassIsGoodOnlyForItsPurpose() = runTest {
        val settings = pass(Purpose.SETTINGS)
        assertTrue(gate.isValid(settings, Purpose.SETTINGS))
        assertFalse(gate.isValid(settings, Purpose.NEW_PIN))
        assertFalse(gate.isValid(settings, Purpose.SETUP))
        assertFalse(gate.setNewPin(settings, "5678"))
        assertFalse(gate.setFirstPin(settings, "5678"))
        assertFalse(gate.finishSetup(settings))
        assertEquals(VaultResult.Ok("1234"), memory.pin)
    }

    @Test
    fun aClosedPassIsRefusedAndTheOthersStay() = runTest {
        val settings = pass(Purpose.SETTINGS)
        val newPin = pass(Purpose.NEW_PIN)
        gate.close(newPin)
        assertFalse(gate.isValid(newPin, Purpose.NEW_PIN))
        assertFalse(gate.setNewPin(newPin, "5678"))
        assertTrue(gate.isValid(settings, Purpose.SETTINGS))
        assertEquals(VaultResult.Ok("1234"), memory.pin)
    }

    @Test
    fun aPassThatTheGateDidNotGiveIsRefusedAndClosesNothing() = runTest {
        val settings = pass(Purpose.SETTINGS)
        val other = Pass(Purpose.SETTINGS)
        assertFalse(gate.isValid(other, Purpose.SETTINGS))
        gate.close(other)
        assertTrue(gate.isValid(settings, Purpose.SETTINGS))
    }

    @Test
    fun hiddenEndsEveryPassExceptThatOfTheSetupAndSaysSo() = runTest {
        memory.finished = false
        val setup = gate.startSetup()!!
        val settings = pass(Purpose.SETTINGS)
        val newPin = pass(Purpose.NEW_PIN)
        // The listener asks for the PIN again, so the passes must have ended before it hears.
        var validWhenHeard: Boolean? = null
        val listener = launch(start = CoroutineStart.UNDISPATCHED) {
            gate.passesEnded.first()
            validWhenHeard = gate.isValid(settings, Purpose.SETTINGS)
        }
        gate.hidden()
        listener.join()
        assertEquals(false, validWhenHeard)
        assertFalse(gate.isValid(newPin, Purpose.NEW_PIN))
        assertTrue(gate.isValid(setup, Purpose.SETUP))
    }

    @Test
    fun aPinThatIsCheckedWhileTheAppIsHiddenOpensNothing() = runTest {
        memory.whileReading = { gate.hidden() }
        assertFalse(gate.isValid(pass(Purpose.SETTINGS), Purpose.SETTINGS))
        memory.whileReading = {}
        assertTrue(gate.isValid(pass(Purpose.SETTINGS), Purpose.SETTINGS))
    }

    @Test
    fun theSetupSavesTheFirstPinAndEndsItsPass() = runTest {
        memory.finished = false
        memory.pin = VaultResult.Ok(null)
        val setup = gate.startSetup()!!
        assertFalse("No PIN is saved yet", gate.finishSetup(setup))
        for (pin in listOf("", "123", "12345", "12a4", "١٢٣٤")) assertFalse(gate.setFirstPin(setup, pin))
        assertEquals(VaultResult.Ok(null), memory.pin)
        assertTrue(gate.setFirstPin(setup, "5678"))
        assertTrue(gate.finishSetup(setup))
        assertFalse(gate.isValid(setup, Purpose.SETUP))
        assertFalse(gate.setFirstPin(setup, "0000"))
        assertNull(gate.startSetup())
        assertEquals(VaultResult.Ok("5678"), memory.pin)
    }

    @Test
    fun aSetupThatCanNotBeSavedCanBeTriedAgain() = runTest {
        memory.finished = false
        val setup = gate.startSetup()!!
        memory.vaultFails = true
        assertFalse(gate.setFirstPin(setup, "5678"))
        memory.vaultFails = false
        assertTrue(gate.setFirstPin(setup, "5678"))
        memory.storageFull = true
        assertFalse(gate.finishSetup(setup))
        memory.storageFull = false
        assertTrue(gate.finishSetup(setup))
    }

    @Test
    fun aPinGivesNoPassForTheSetup() {
        assertThrows(IllegalArgumentException::class.java) { runTest { gate.tryPin("1234", Purpose.SETUP) } }
    }

    @Test
    fun theFilterOfTheFirstVersionShowsNoAdultChannels() = runTest {
        val filter = gate.filter(ProfileId(3))
        assertEquals(listOf(ProfileId(3), false, false, null), listOf(filter.profile, filter.showsAdult, filter.kidsOnly, filter.ageLimit))
    }
}
