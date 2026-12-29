package app.suprnova.core.screens

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.Login
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.VaultResult
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.profiles.GateMemoryInMemory
import app.suprnova.core.profiles.LoginAnswer
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.profiles.RealGate
import app.suprnova.core.storage.Account
import app.suprnova.core.sync.SyncQueue
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

private const val USER = "zebrafjord"
private const val PASSWORD = "quokkamoss"
private const val NEW_PIN = "8642"

/** "Forgot PIN" with the real view model and the real gate: does only the login give a new PIN, and is nobody stuck? */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class ForgotPinViewModelTest {
    @get:Rule val temp = TemporaryFolder()

    private val main = StandardTestDispatcher()
    private val calls = Calls()
    private val id = AccountId(5)
    private val login = Login(USER, PASSWORD)
    private val memory = GateMemoryInMemory().apply { logins = VaultResult.Ok(mapOf(id to login)) }
    private val gate = RealGate { memory }
    private val passes = PassHolder()
    private val preferences = SettingsInMemory(calls).apply { values[SettingName.ACCOUNT_IN_USE] = "5" }
    private val account = Account(
        id, "Home", createdAt = 1, AccountStatus.ACTIVE, expiresAt = null, maxConnections = 1, allowsTs = true,
        allowsHls = true, catalogCounts = false, checkedAt = null, servers = emptyList(),
    )

    @Before fun prepare() {
        Dispatchers.setMain(main)
        LogOutput.detach()
        calls.set("account", MutableStateFlow(account))
    }

    @After fun end() {
        Dispatchers.resetMain()
        LogOutput.detach()
    }

    /** The model is stopped at the end, because a running wait would never let the test end. */
    private fun test(body: suspend TestScope.(RealPinViewModel) -> Unit) = runTest(main) {
        val pin = RealPinViewModel(gate, passes, preferences, FakeAccountStore(calls), FakeSyncQueue(calls))
        pin.open(Purpose.SETTINGS)
        runCurrent()
        try {
            body(pin)
        } finally {
            pin.viewModelScope.cancel()
        }
    }

    private val RealPinViewModel.form get() = state.value as PinState.ProveOwner
    private val first = PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null)
    private val second = PinState.ChooseNewPin(repeat = true, didNotMatch = false, message = null)
    private val prompt = PinState.Enter(wrong = false)

    private fun TestScope.forgot(pin: RealPinViewModel) {
        pin.forgotPin()
        runCurrent()
    }

    private fun TestScope.submit(pin: RealPinViewModel, password: String = PASSWORD) {
        pin.setUsername(USER)
        pin.setPassword(password)
        pin.submitLogin()
        runCurrent()
    }

    private fun TestScope.enter(pin: RealPinViewModel, digits: String) {
        pin.enter(digits)
        runCurrent()
    }

    private fun TestScope.hide() {
        gate.hidden()
        runCurrent()
    }

    private fun TestScope.back(pin: RealPinViewModel) {
        pin.back()
        runCurrent()
    }

    private fun TestScope.advance(seconds: Int) = repeat(seconds) {
        memory.pass(1.seconds)
        advanceTimeBy(1.seconds)
        runCurrent()
    }

    /** The stored login can't be read, and the servers answer only when the test lets them. */
    private fun askTheServers(answer: LoginAnswer = LoginAnswer.RIGHT): CompletableDeferred<Unit> {
        val answered = CompletableDeferred<Unit>()
        memory.logins = VaultResult.Unreadable
        memory.servers = {
            answered.await()
            answer
        }
        return answered
    }

    private fun TestScope.assertOldPinStays(pin: RealPinViewModel) {
        assertEquals(VaultResult.Ok("1234"), memory.pin)
        assertNull(passes.pass)
        enter(pin, "1234")
        assertEquals(PinState.Correct, pin.state.value)
    }

    private fun started() = calls.made.filter { it.first == "start" }.map { it.second }

    @Test fun theFormNamesTheAccountAndItsFieldsAreEmpty() = test { pin ->
        forgot(pin)

        assertEquals(PinState.ProveOwner("Home", emptyField(), emptyField(), false, null, null), pin.state.value)
    }

    @Test fun theSavedLoginGivesANewPinWithoutTheServersAndTheNewPinOpens() = test { pin ->
        forgot(pin)
        submit(pin)
        assertEquals(first, pin.state.value)
        enter(pin, NEW_PIN)
        assertEquals(second, pin.state.value)
        assertEquals(VaultResult.Ok("1234"), memory.pin)
        enter(pin, NEW_PIN)

        assertEquals(PinState.Correct, pin.state.value)
        assertTrue(gate.isValid(passes.pass!!, Purpose.SETTINGS))
        assertEquals(VaultResult.Ok(NEW_PIN), memory.pin)
        assertNull(memory.savedWithPin)
        assertTrue(started().isEmpty())
        pin.open(Purpose.SETTINGS)
        runCurrent()
        enter(pin, "1234")
        assertEquals(PinState.Enter(wrong = true), pin.state.value)
    }

    @Test fun aWrongLoginMarksBothFieldsAndCounts() = test { pin ->
        forgot(pin)
        submit(pin, "wrong")

        assertEquals(R.string.pin_prove_wrong, pin.form.message!!.id)
        assertTrue(pin.form.username.marked && pin.form.password.marked)
        assertFalse(pin.form.checking)
        assertEquals(1, memory.count)
        pin.setPassword("wrong2")
        assertNull(pin.form.message)
        assertFalse(pin.form.password.marked)
    }

    @Test fun anEmptyFieldIsMarkedAndDoesNotCount() = test { pin ->
        forgot(pin)
        pin.setUsername(USER)
        pin.submitLogin()
        runCurrent()

        assertTrue(pin.form.password.marked)
        assertFalse(pin.form.username.marked)
        assertEquals(0, memory.count)
    }

    @Test fun aWaitBeginsInTheFormWhichCanBeFilledInMeanwhile() = test { pin ->
        forgot(pin)
        repeat(5) { submit(pin, "wrong") }
        assertEquals(60L, pin.form.waitSeconds)

        submit(pin)
        assertEquals(PASSWORD, pin.form.password.text)
        advance(1)
        assertEquals(59L, pin.form.waitSeconds)
        assertEquals(5, memory.count)
        advance(59)
        assertNull(pin.form.waitSeconds)
        pin.submitLogin()
        runCurrent()
        assertEquals(first, pin.state.value)
    }

    @Test fun aRunningWaitShowsInTheFormAndBackLeadsToIt() = test { pin ->
        repeat(5) { enter(pin, "0000") }
        forgot(pin)
        assertEquals(60L, pin.form.waitSeconds)

        back(pin)
        assertEquals(PinState.Wait(60), pin.state.value)
        forgot(pin)
        submit(pin)
        assertEquals("No way around the wait", 60L, pin.form.waitSeconds)
        advance(60)
        pin.submitLogin()
        runCurrent()
        assertEquals(first, pin.state.value)
    }

    @Test fun aWaitThatTheFormDoesNotShowYetStillHolds() = test { pin ->
        forgot(pin)
        // The wait begins outside the form, so only the gate knows of it.
        repeat(5) { gate.tryPin("0000", Purpose.SETTINGS) }
        submit(pin)

        assertEquals(60L, pin.form.waitSeconds)
        assertFalse(pin.form.checking)
    }

    @Test fun noAnswerSaysSoAndCountsNothing() = test { pin ->
        askTheServers(LoginAnswer.NO_ANSWER).complete(Unit)
        forgot(pin)
        submit(pin)

        assertEquals(R.string.pin_prove_no_answer, pin.form.message!!.id)
        assertFalse(pin.form.username.marked || pin.form.password.marked)
        assertEquals(0, memory.count)
        assertEquals(VaultResult.Ok("1234"), memory.pin)
    }

    @Test fun twoPinsThatDifferBeginAgain() = test { pin ->
        forgot(pin)
        submit(pin)
        enter(pin, NEW_PIN)
        enter(pin, "1111")

        assertEquals(PinState.ChooseNewPin(repeat = false, didNotMatch = true, message = null), pin.state.value)
        assertEquals(VaultResult.Ok("1234"), memory.pin)
        enter(pin, "1111")
        assertEquals(second, pin.state.value)
        enter(pin, "1111")
        assertEquals(PinState.Correct, pin.state.value)
    }

    @Test fun aPinThatCanNotBeSavedSaysSoAndTheFirstEntryStartsAgain() = test { pin ->
        forgot(pin)
        submit(pin)
        memory.vaultFails = true
        enter(pin, NEW_PIN)
        enter(pin, NEW_PIN)

        val state = pin.state.value as PinState.ChooseNewPin
        assertFalse(state.repeat)
        assertEquals(R.string.pin_new_not_saved, state.message!!.id)
        memory.vaultFails = false
        enter(pin, NEW_PIN)
        enter(pin, NEW_PIN)
        assertEquals(PinState.Correct, pin.state.value)
    }

    @Test fun anUnreadableFileLetsTheServersDecideSavesTheLoginAndLoadsAgain() = test { pin ->
        memory.pin = VaultResult.Unreadable
        askTheServers().complete(Unit)
        enter(pin, "1234")
        assertEquals(PinState.Unreadable, pin.state.value)
        forgot(pin)
        submit(pin)
        enter(pin, NEW_PIN)
        assertTrue(started().isEmpty())
        enter(pin, NEW_PIN)

        assertEquals(PinState.Correct, pin.state.value)
        assertEquals(id to login, memory.savedWithPin)
        assertEquals(listOf(listOf(id, SyncQueue.Reason.MANUAL)), started())
    }

    @Test fun backLeadsFromEveryStepTowardsThePrompt() = test { pin ->
        forgot(pin)
        back(pin)
        assertEquals(prompt, pin.state.value)

        forgot(pin)
        submit(pin)
        enter(pin, NEW_PIN)
        back(pin)
        assertEquals(first, pin.state.value)
        enter(pin, "1111")
        assertEquals("The dropped entry does not count", second, pin.state.value)
        back(pin)
        back(pin)
        assertEquals(prompt, pin.state.value)

        // The pass of the login ended with the way back.
        enter(pin, NEW_PIN)
        assertEquals(PinState.Enter(wrong = true), pin.state.value)
        assertOldPinStays(pin)
    }

    @Test fun backDropsARunningCheck() = dropsARunningCheck { it.back() }

    @Test fun cancelDropsARunningCheck() = dropsARunningCheck { it.cancel() }

    private fun dropsARunningCheck(leave: (RealPinViewModel) -> Unit) = test { pin ->
        val answered = askTheServers()
        forgot(pin)
        submit(pin)
        assertTrue(pin.form.checking)
        leave(pin)
        answered.complete(Unit)
        runCurrent()

        assertEquals(prompt, pin.state.value)
        assertOldPinStays(pin)
    }

    @Test fun startingOverDuringACheckDoesNotGetAroundItsCount() = test { pin ->
        val answered = askTheServers(LoginAnswer.WRONG)
        repeat(4) { enter(pin, "0000") }
        forgot(pin)
        submit(pin)
        back(pin)
        forgot(pin)
        answered.complete(Unit)
        runCurrent()

        assertEquals(5, memory.count)
        assertEquals(60L, pin.form.waitSeconds)
    }

    @Test fun theHiddenFormKeepsItsText() = test { pin ->
        forgot(pin)
        pin.setUsername(USER)
        pin.setPassword(PASSWORD)
        hide()

        assertEquals(USER, pin.form.username.text)
        assertEquals(PASSWORD, pin.form.password.text)
        pin.submitLogin()
        runCurrent()
        assertEquals(first, pin.state.value)
    }

    @Test fun hidingDuringACheckEndsItWithoutAResult() = test { pin ->
        val answered = askTheServers()
        forgot(pin)
        submit(pin)
        hide()
        assertFalse(pin.form.checking)
        answered.complete(Unit)
        runCurrent()

        assertFalse(pin.form.checking)
        assertNull(pin.form.message)
        assertEquals(PASSWORD, pin.form.password.text)
        assertEquals(VaultResult.Ok("1234"), memory.pin)
        pin.submitLogin()
        runCurrent()
        assertEquals(first, pin.state.value)
    }

    @Test fun hidingEndsTheChoiceOfANewPinInBothEntries() = test { pin ->
        for (entries in 0..1) {
            forgot(pin)
            submit(pin)
            repeat(entries) { enter(pin, NEW_PIN) }
            hide()

            assertEquals(prompt, pin.state.value)
            enter(pin, NEW_PIN)
            assertEquals(PinState.Enter(wrong = true), pin.state.value)
        }
        assertOldPinStays(pin)
    }

    @Test fun hidingAtThePromptAndAfterTheNewPinBringsTheEmptyPrompt() = test { pin ->
        forgot(pin)
        submit(pin)
        enter(pin, NEW_PIN)
        enter(pin, NEW_PIN)
        hide()

        assertEquals(prompt, pin.state.value)
        assertNull(passes.pass)
        repeat(5) { enter(pin, "0000") }
        hide()
        assertEquals(PinState.Wait(60), pin.state.value)
    }

    @Test fun thePasswordAndThePinsAreInNoLogAndNoTextOfAState() = test { pin ->
        RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), temp.root, testBuild = true, sizeLimit = 100_000)
        forgot(pin)
        submit(pin, "${PASSWORD}x")
        submit(pin)
        assertFalse(pin.state.value.toString().contains(PASSWORD))
        enter(pin, NEW_PIN)
        assertFalse(pin.state.value.toString().contains(NEW_PIN))
        enter(pin, NEW_PIN)

        val log = temp.root.resolve("log/log.txt").readText()
        assertTrue(log.contains("A new PIN is saved"))
        assertFalse(log.contains(PASSWORD))
        assertFalse(log.contains(USER))
        assertFalse(log.contains(NEW_PIN))
    }
}
