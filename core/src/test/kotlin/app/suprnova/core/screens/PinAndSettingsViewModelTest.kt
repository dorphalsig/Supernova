package app.suprnova.core.screens

import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.toList
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Message
import java.io.OutputStream
import java.io.FileNotFoundException
import java.io.ByteArrayOutputStream
import app.suprnova.core.log.LogFile
import android.net.Uri
import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.VaultResult
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeCatalogStore
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.parts.FakeXcApi
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeVault
import app.suprnova.core.profiles.GateMemoryInMemory
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.profiles.RealGate
import app.suprnova.core.storage.Account
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.common.RealTypedAddress
import java.time.ZoneOffset
import kotlin.time.Duration.Companion.minutes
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

private const val SAVED_USER = "zebrafjord"
private const val NEW_PASSWORD = "quokkamoss"

/** The PIN prompt and Settings together, with the real gate. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class PinAndSettingsViewModelTest {
    @get:Rule val temp = TemporaryFolder()

    private val main = StandardTestDispatcher()
    private val calls = Calls()
    private val memory = GateMemoryInMemory()
    private val gate = RealGate { memory }
    private val passes = PassHolder()
    private val preferences = SettingsInMemory(calls).apply { values[SettingName.ACCOUNT_IN_USE] = "5" }
    private val account = Account(
        AccountId(5), "Home", createdAt = 1, AccountStatus.ACTIVE, expiresAt = null, maxConnections = 1, allowsTs = true,
        allowsHls = true, catalogCounts = false, checkedAt = null,
        servers = listOf(ServerAddress(ServerNumber(2), "https://two.example"), ServerAddress(ServerNumber(1), "http://one.example")),
    )
    private val status = CatalogStatus(emptyMap(), running = false, catalogSuccess = 7, guideSuccess = null, guideMissed = false)

    @Before fun prepare() {
        Dispatchers.setMain(main)
        LogOutput.detach()
        calls.set("account", MutableStateFlow(account))
        calls.set("status", MutableStateFlow(status))
        calls.set("username", VaultResult.Ok(SAVED_USER))
        calls.set("appVersion", "1.0")
    }

    @After fun end() {
        Dispatchers.resetMain()
        LogOutput.detach()
    }

    private fun pinModel() = RealPinViewModel(gate, passes, preferences, FakeAccountStore(calls))

    private fun settingsModel() = RealSettingsViewModel(
        gate, passes, preferences, FakeAccountStore(calls), FakeVault(calls), FakeSyncQueue(calls), FakeServers(calls),
        FakeConnections(calls), FakeXcApi(calls), FakeCatalogStore(calls), RealTypedAddress(), FakeDeviceFacts(calls), { ZoneOffset.UTC },
        logFile, { targets[it]?.invoke() }, main,
    )

    /** The files that the dialog of Android can make. */
    private val targets = mutableMapOf<Uri, () -> OutputStream?>()

    private var prepared = true
    private var shared: String? = "/storage/app/suprnova-log.txt"

    private val logFile = object : LogFile {
        override fun setDebug(on: Boolean) = Unit
        override suspend fun prepare() = prepared
        override suspend fun writeTo(target: OutputStream): Boolean {
            target.write("the log".toByteArray())
            return true
        }
        override suspend fun writeToSharedStorage() = shared
    }

    private class Models(val pin: RealPinViewModel, val settings: RealSettingsViewModel)

    /** The models are stopped at the end, because a running wait would never let the test end. */
    private fun test(body: suspend TestScope.(Models) -> Unit) = runTest(main) {
        val models = Models(pinModel(), settingsModel())
        runCurrent()
        try {
            body(models)
        } finally {
            models.pin.viewModelScope.cancel()
            models.settings.viewModelScope.cancel()
        }
    }

    private fun TestScope.enter(pin: RealPinViewModel, digits: String) {
        pin.enter(digits)
        runCurrent()
    }

    /** As the frame does it: the right PIN, then `open`. */
    private fun TestScope.openSettings(models: Models) {
        models.pin.open(Purpose.SETTINGS)
        runCurrent()
        enter(models.pin, "1234")
        assertEquals(PinState.Correct, models.pin.state.value)
        models.settings.open()
        runCurrent()
    }

    private fun TestScope.openForm(models: Models) {
        openSettings(models)
        models.settings.editAccount(true)
        runCurrent()
    }

    private val RealSettingsViewModel.form get() = state.value.form!!

    private fun TestScope.advance(seconds: Int) = repeat(seconds) {
        memory.pass(1.seconds)
        advanceTimeBy(1.seconds)
        runCurrent()
    }

    // The PIN prompt

    @Test fun aWrongPinSaysSoAndGivesNoPass() = test { models ->
        enter(models.pin, "0000")

        assertEquals(PinState.Enter(wrong = true), models.pin.state.value)
        assertNull(passes.pass)
    }

    @Test fun theFifthWrongPinStartsAWaitThatCountsDownToAnEmptyPrompt() = test { models ->
        repeat(5) { enter(models.pin, "0000") }
        assertEquals(PinState.Wait(60), models.pin.state.value)

        enter(models.pin, "1234")
        advance(1)
        assertEquals(PinState.Wait(59), models.pin.state.value)
        assertNull(passes.pass)

        advance(59)
        assertEquals(PinState.Enter(wrong = false), models.pin.state.value)
        enter(models.pin, "1234")
        assertEquals(PinState.Correct, models.pin.state.value)
    }

    @Test fun aRunningWaitShowsWhenThePromptOpens() = test { models ->
        memory.count = 5
        memory.started = memory.now
        memory.pass(1.minutes - 10.seconds)
        models.pin.open(Purpose.SETTINGS)
        runCurrent()

        assertEquals(PinState.Wait(10), models.pin.state.value)
    }

    @Test fun anUnreadablePinSaysSoAndAllowsAnotherTry() = test { models ->
        memory.pin = VaultResult.Unreadable
        enter(models.pin, "1234")
        assertEquals(PinState.Unreadable, models.pin.state.value)

        memory.pin = VaultResult.Ok("1234")
        enter(models.pin, "1234")
        assertEquals(PinState.Correct, models.pin.state.value)
    }

    @Test fun hidingTheAppBringsBackTheEmptyPrompt() = test { models ->
        enter(models.pin, "1234")
        gate.hidden()
        runCurrent()

        assertEquals(PinState.Enter(wrong = false), models.pin.state.value)
        assertNull(passes.pass)
    }

    @Test fun aPinWhoseCheckEndsAfterTheAppWasHiddenGivesNoPass() = test { models ->
        val read = CompletableDeferred<Unit>()
        memory.whileReading = { read.await() }
        enter(models.pin, "1234")
        gate.hidden()
        runCurrent()
        read.complete(Unit)
        runCurrent()

        assertEquals(PinState.Enter(wrong = false), models.pin.state.value)
        assertNull(passes.pass)
        assertEquals(0, memory.count)
    }

    @Test fun cancelDropsARunningCheck() = test { models ->
        val read = CompletableDeferred<Unit>()
        memory.whileReading = { read.await() }
        enter(models.pin, "1234")
        models.pin.cancel()
        read.complete(Unit)
        runCurrent()

        assertEquals(PinState.Enter(wrong = false), models.pin.state.value)
        assertNull(passes.pass)
    }

    // Settings

    @Test fun theRightPinHandsOverThePassAndLeaveClosesIt() = test { models ->
        enter(models.pin, "1234")
        val pass = passes.pass!!
        models.settings.open()

        assertFalse(models.settings.state.value.needsPin)
        assertNull(passes.pass)
        models.settings.leave()
        assertFalse(gate.isValid(pass, Purpose.SETTINGS))
        assertTrue(models.settings.state.value.needsPin)
    }

    @Test fun openWithoutAPassAsksForThePinAndNoCommandWorks() = test { models ->
        models.settings.open()
        models.settings.refreshCatalog()
        models.settings.editAccount(true)
        runCurrent()

        assertTrue(models.settings.state.value.needsPin)
        assertNull(models.settings.state.value.form)
        assertTrue(calls.names().none { it == "start" || it == "username" })
    }

    @Test fun theAccountAndTheStateOfTheCatalogShow() = test { models ->
        openSettings(models)

        val state = models.settings.state.value
        assertEquals(account, state.account)
        assertEquals(status, state.status)
        assertEquals("1.0", state.appVersion)
        assertNull(state.message)
    }

    @Test fun refreshStartsALoadByHand() = test { models ->
        openSettings(models)
        models.settings.refreshCatalog()

        assertEquals(listOf(AccountId(5), SyncQueue.Reason.MANUAL), calls.made.single { it.first == "start" }.second)
    }

    @Test fun theFormBeginsWithTheSavedAddressesAndUsernameAndAnEmptyPassword() = test { models ->
        openForm(models)

        val form = models.settings.form
        assertEquals(listOf("http://one.example", "https://two.example"), form.addresses.map { it.text })
        assertEquals(listOf(R.string.common_address_not_encrypted, null), form.addresses.map { it.note?.id })
        assertEquals(SAVED_USER, form.username.text)
        assertEquals("", form.password.text)
        assertFalse(form.checking)
    }

    @Test fun anUnreadableUsernameLeavesTheFieldEmpty() = test { models ->
        calls.set("username", VaultResult.Unreadable)
        openForm(models)

        assertEquals("", models.settings.form.username.text)
    }

    @Test fun typingChangesTheFields() = test { models ->
        openForm(models)
        val settings = models.settings
        settings.addAddress()
        settings.setAddress(2, "three.example")
        settings.removeAddress(1)
        settings.setUsername("other")
        settings.setPassword(NEW_PASSWORD)

        assertEquals(listOf("http://one.example", "three.example"), settings.form.addresses.map { it.text })
        assertEquals(R.string.common_address_not_encrypted, settings.form.addresses[1].note?.id)
        assertEquals("other", settings.form.username.text)
        assertEquals(NEW_PASSWORD, settings.form.password.text)
    }

    @Test fun afterHidingNoCommandWorksAndTheTypedTextIsStillThereAfterThePin() = test { models ->
        openForm(models)
        val settings = models.settings
        settings.setPassword(NEW_PASSWORD)
        gate.hidden()
        runCurrent()
        assertTrue(settings.state.value.needsPin)

        settings.setUsername("other")
        settings.setPassword("")
        settings.setAddress(0, "x")
        settings.addAddress()
        settings.removeAddress(0)
        settings.editAccount(false)
        settings.refreshCatalog()
        runCurrent()

        assertEquals(SAVED_USER, settings.form.username.text)
        assertEquals(NEW_PASSWORD, settings.form.password.text)
        assertEquals(2, settings.form.addresses.size)
        assertEquals("http://one.example", settings.form.addresses[0].text)
        assertTrue(calls.names().none { it == "start" })

        openSettings(models)
        settings.editAccount(true)
        runCurrent()
        assertFalse(settings.state.value.needsPin)
        assertEquals(NEW_PASSWORD, settings.form.password.text)
    }

    @Test fun cancelAndLeaveDropTheInput() = test { models ->
        openForm(models)
        val settings = models.settings
        settings.setPassword(NEW_PASSWORD)
        settings.editAccount(false)
        assertNull(settings.state.value.form)

        settings.editAccount(true)
        runCurrent()
        assertEquals("", settings.form.password.text)
        settings.setPassword(NEW_PASSWORD)
        settings.leave()
        assertNull(settings.state.value.form)
    }

    @Test fun thePasswordIsInNoLogAndNoTextOfAState() = test { models ->
        RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), temp.root, testBuild = true, sizeLimit = 100_000)
        openForm(models)
        models.settings.setPassword(NEW_PASSWORD)
        gate.hidden()
        runCurrent()
        openSettings(models)

        val log = temp.root.resolve("log/log.txt").readText()
        assertTrue(log.contains("The PIN was right"))
        assertFalse(log.contains(NEW_PASSWORD))
        assertFalse(log.contains(SAVED_USER))
        assertFalse(models.settings.state.value.toString().contains(NEW_PASSWORD))
    }

    // Save log

    @Test fun theDialogOpensWithThePinAndTheFileIsWrittenAfterThePinHasEnded() = test { models ->
        var dialogs = 0
        val following = backgroundScope.launch { models.settings.saveDialogOpens.collect { dialogs++ } }
        models.settings.saveLog()
        runCurrent()
        assertEquals("not without the PIN", 0, dialogs)
        openSettings(models)
        models.settings.saveLog()
        runCurrent()
        assertEquals(1, dialogs)
        gate.hidden()
        runCurrent()
        assertTrue(models.settings.state.value.needsPin)
        val file = ByteArrayOutputStream()
        val target = Uri.parse("content://documents/1")
        targets[target] = { file }
        models.settings.saveLogTo(target)
        runCurrent()
        assertEquals("the log", file.toString())
        assertEquals(R.string.settings_log_saved, models.settings.state.value.message?.id)
        // The line waits below the PIN prompt, and goes a while after it.
        advanceTimeBy(Tunables.MESSAGE_TIME * 2)
        assertEquals(R.string.settings_log_saved, models.settings.state.value.message?.id)
        openSettings(models)
        advanceTimeBy(Tunables.MESSAGE_TIME * 2)
        assertNull(models.settings.state.value.message)
        following.cancel()
    }

    @Test fun aLogThatIsNotSavedIsSaid() = test { models ->
        val notSaved = R.string.settings_log_not_saved
        openSettings(models)
        val refused = Uri.parse("content://documents/2")
        targets[refused] = { throw FileNotFoundException("refused") }
        for (target in listOf(refused, null)) {
            models.settings.saveLogTo(target)
            runCurrent()
            assertEquals(notSaved, models.settings.state.value.message?.id)
            advanceTimeBy(Tunables.MESSAGE_TIME * 2)
        }
        prepared = false
        models.settings.saveLog()
        runCurrent()
        assertEquals(notSaved, models.settings.state.value.message?.id)
    }

    @Test fun withoutAnAppForTheDialogThePathShows() = test { models ->
        openSettings(models)
        models.settings.saveLogToStorage()
        runCurrent()
        assertEquals(shared, models.settings.state.value.logPath)
        shared = null
        models.settings.saveLog()
        models.settings.saveLogToStorage()
        runCurrent()
        assertNull(models.settings.state.value.logPath)
        assertEquals(R.string.settings_log_not_saved, models.settings.state.value.message?.id)
    }
}
