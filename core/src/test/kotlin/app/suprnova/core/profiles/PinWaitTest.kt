package app.suprnova.core.profiles

import app.suprnova.core.common.VaultResult
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

/** Does a wrong PIN count and wait as it should, also when the app or the device restarts or the storage is full? */
class PinWaitTest {
    private val memory = GateMemoryInMemory()
    private var gate = RealGate { memory }

    /** The waits after wrong PIN 5, 6, 7, 8, 9 and 10, as the build spec gives them. */
    private val waits = listOf(1, 5, 15, 30, 60, 60).map { it.minutes }

    private suspend fun wrong(): PinResult = gate.tryPin("0000", Purpose.SETTINGS)
    private suspend fun right(): PinResult = gate.tryPin("1234", Purpose.SETTINGS)
    private fun restartApp() { gate = RealGate { memory } }

    @Test
    fun theFirstFourWrongPinsHaveNoWait() = runTest {
        repeat(4) {
            assertEquals(PinResult.Wrong, wrong())
            assertNull(gate.waiting())
        }
        assertTrue(right() is PinResult.Correct)
    }

    @Test
    fun everyWaitHoldsUntilItsEndAndEvenTheRightPinDoesNotShortenIt() = runTest {
        repeat(4) { wrong() }
        for (wait in waits) {
            assertEquals(PinResult.Wrong, wrong())
            assertEquals(wait.inWholeSeconds, gate.waiting())
            memory.pass(wait - 1.milliseconds)
            val failures = memory.count
            assertEquals(PinResult.WaitUntil(1), right())
            assertEquals("A try during the wait does not count", failures, memory.count)
            memory.pass(1.milliseconds)
            assertNull(gate.waiting())
        }
        assertTrue(right() is PinResult.Correct)
    }

    @Test
    fun everyWaitGoesOnAfterARestartOfTheAppAndBeginsAgainAfterOneOfTheDevice() = runTest {
        repeat(4) { wrong() }
        for (wait in waits) {
            wrong()
            memory.pass(20.seconds)
            restartApp()
            assertEquals((wait - 20.seconds).inWholeSeconds, gate.waiting())

            memory.restartDevice()
            restartApp()
            assertEquals(PinResult.WaitUntil(wait.inWholeSeconds), right())
            // The new start is saved. Otherwise each restart of the app would begin the wait again.
            memory.pass(20.seconds)
            restartApp()
            assertEquals((wait - 20.seconds).inWholeSeconds, gate.waiting())
            memory.pass(wait - 20.seconds)
            assertNull(gate.waiting())
        }
    }

    @Test
    fun aStartInTheFutureIsFromBeforeARestart() = runTest {
        memory.count = 5
        memory.started = memory.now + 1
        assertEquals(60L, gate.waiting())
        assertEquals(memory.now, memory.started)
    }

    @Test
    fun aCorrectPinSetsTheCountToZero() = runTest {
        repeat(4) { wrong() }
        right()
        assertEquals(0, memory.count)
        repeat(4) { wrong() }
        assertNull(gate.waiting())
    }

    @Test
    fun theCountIsSavedBeforeTheAnswer() = runTest {
        repeat(3) {
            wrong()
            restartApp()
        }
        assertEquals(3, memory.count)
        wrong()
        restartApp()
        wrong()
        assertEquals(memory.now, memory.started)
        assertEquals(60L, gate.waiting())
    }

    @Test
    fun withAFullStorageTheCountInMemoryApplies() = runTest {
        memory.storageFull = true
        repeat(5) { assertEquals(PinResult.Wrong, wrong()) }
        assertEquals(0, memory.count)
        assertEquals(PinResult.WaitUntil(60), right())
    }

    @Test
    fun triesAtTheSameTimeAllCount() = runTest {
        memory.whileReading = { yield() }
        val answers = List(8) { async { wrong() } }.awaitAll()
        assertEquals(5, answers.count { it == PinResult.Wrong })
        assertEquals(3, answers.count { it == PinResult.WaitUntil(60) })
    }

    @Test
    fun aPinThatCanNotBeReadIsNoWrongPin() = runTest {
        for (pin in listOf(VaultResult.Unreadable, VaultResult.Ok(null))) {
            memory.pin = pin
            assertEquals(PinResult.Unreadable, wrong())
        }
        assertEquals(0, memory.count)
    }
}
