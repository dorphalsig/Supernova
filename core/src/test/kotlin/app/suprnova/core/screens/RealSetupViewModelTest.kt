package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.LoginCheck
import java.time.LocalDate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

private const val ONE = "http://one.example"
private const val TWO = "http://two.example"

@OptIn(ExperimentalCoroutinesApi::class)
class RealSetupViewModelTest {
    private val rig = SetupRig()
    private val main = StandardTestDispatcher()

    @Before fun prepare() = Dispatchers.setMain(main)

    @After fun end() = Dispatchers.resetMain()

    // Step 1

    @Test fun littleMemoryShowsTheNoticeAndContinueSavesIt() {
        rig.calls.set("totalMemory", 1_000_000_000L)
        test { model ->
            assertEquals(SetupState.MemoryNotice, model.state.value)
            model.continueAfterMemoryNotice()
            runCurrent()
            assertEquals("1", rig.settings.values[SettingName.LOW_MEMORY_NOTICE_SEEN])
            assertTrue(model.state.value is SetupState.Form)
        }
    }

    @Test fun aSeenMemoryNoticeDoesNotComeBack() {
        rig.calls.set("totalMemory", 1_000_000_000L)
        rig.settings.values[SettingName.LOW_MEMORY_NOTICE_SEEN] = "1"
        test { model -> assertTrue(model.state.value is SetupState.Form) }
    }

    @Test fun enoughMemoryStartsWithAnEmptyForm() = test { model ->
        val form = model.form
        assertEquals(listOf(""), form.addresses.map { it.text })
        assertEquals("", form.username.text + form.password.text + form.accountName.text)
        assertNull(form.message)
    }

    @Test fun aFinishedSetupIsNotRepeated() {
        rig.calls.set("startSetup", null)
        test { model -> assertEquals(SetupState.Finished, model.state.value) }
    }

    // Step 2

    @Test fun noRequestLeavesBeforeContinue() = test { model ->
        model.fill()
        runCurrent()
        assertTrue(rig.calls.names().none { it in setOf("setLimit", "openForSync", "checkNew", "create", "start") })
        assertNull(rig.settings.values[SettingName.PRIVACY_NOTICE_SEEN])
        model.submit()
        runCurrent()
        assertEquals("1", rig.settings.values[SettingName.PRIVACY_NOTICE_SEEN])
        assertEquals(1, rig.made("checkNew").size)
    }

    // Step 3

    @Test fun emptyAndUnreadableFieldsAreMarkedAndNothingIsSent() = test { model ->
        model.setAddress(0, "a b")
        model.addAddress()
        model.submit()
        runCurrent()
        val form = model.form
        assertEquals(listOf(true, true), form.addresses.map { it.marked })
        assertTrue(form.username.marked && form.password.marked)
        assertEquals(false, form.checking)
        assertTrue(rig.made("openForSync").isEmpty() && rig.made("checkNew").isEmpty())
    }

    @Test fun theCleanedAddressIsSentAndSaved() = test { model ->
        model.fill(address = "one.example")
        model.submit()
        runCurrent()
        assertEquals(listOf(ONE, Login("user", "secret")), rig.made("checkNew").single())
        assertEquals(listOf(ONE), rig.made("create").single()[1])
    }

    @Test fun theNoteAboutEncryptionFollowsTheTypedText() = test { model ->
        fun note(text: String): Int? {
            model.setAddress(0, text)
            return model.form.addresses[0].note?.id
        }
        val warning = R.string.common_address_not_encrypted
        assertNull(note("http://"))
        assertEquals(warning, note("http://x"))
        assertEquals(warning, note("line.example"))
        assertNull(note("https://line.example"))
        assertNull(note(""))
    }

    @Test fun addressesCanBeAddedAndRemovedButNotTheLastOne() = test { model ->
        model.setAddress(0, ONE)
        model.addAddress()
        model.setAddress(1, TWO)
        model.removeAddress(0)
        model.removeAddress(0)
        assertEquals(listOf(TWO), model.form.addresses.map { it.text })
    }

    // Steps 4 and 5

    @Test fun theNextAddressFollowsAfterNoAnswerAndItsPlaceIsSaved() {
        rig.answers[ONE] = LoginCheck.NoAnswer
        test { model ->
            model.fill()
            model.addAddress()
            model.setAddress(1, TWO)
            model.submit()
            runCurrent()
            assertEquals(listOf(ONE, TWO), rig.made("checkNew").map { it[0] })
            assertEquals(ServerNumber(2), rig.made("create").single()[2])
            assertEquals(listOf(AccountId(0), 1, true), rig.made("setLimit").first())
            assertEquals(listOf(AccountId(0), true), rig.made("openForSync").single())
            assertEquals(1, rig.made("close").size)
        }
    }

    @Test fun aRefusedLoginEndsTheSearch() {
        rig.answers[ONE] = LoginCheck.WrongLogin
        test { model ->
            model.fill()
            model.addAddress()
            model.setAddress(1, TWO)
            model.submit()
            runCurrent()
            assertEquals(listOf(ONE), rig.made("checkNew").map { it[0] })
            assertEquals(1, rig.made("close").size)
        }
    }

    @Test fun whileCheckingTheFieldsStayAndBackStopsTheCheck() {
        rig.answerGate = CompletableDeferred()
        test { model ->
            model.fill()
            model.submit()
            runCurrent()
            assertTrue(model.form.checking)
            model.setUsername("other")
            model.submit()
            assertEquals("user", model.form.username.text)
            model.back()
            assertEquals(false, model.form.checking)
            rig.answerGate?.complete(Unit)
            runCurrent()
            assertEquals(1, rig.made("checkNew").size)
            assertTrue(rig.made("create").isEmpty())
            assertTrue(rig.made("close").isNotEmpty())
        }
    }

    // The table of login failures

    @Test fun aWrongLoginMarksUsernameAndPassword() = failure(LoginCheck.WrongLogin) { form ->
        assertTrue(form.username.marked && form.password.marked)
        assertEquals(R.string.common_login_wrong, form.password.error?.id)
        assertEquals(false, form.addresses.single().marked)
        assertNull(form.message)
    }

    @Test fun noAnswerAtAnyAddressMarksAllAddresses() {
        rig.answers[TWO] = LoginCheck.NoAnswer
        failure(LoginCheck.NoAnswer, second = TWO) { form ->
            assertEquals(listOf(true, true), form.addresses.map { it.marked })
            assertEquals(listOf(null, R.string.common_login_no_answer), form.addresses.map { it.error?.id })
            assertTrue(!form.username.marked && !form.password.marked)
        }
    }

    @Test fun noNetworkMarksNothing() {
        rig.calls.set("hasNetwork", false)
        failure(LoginCheck.NoAnswer) { it.onlyMessage(R.string.common_login_no_network) }
    }

    @Test fun aServerWithAnotherCodeIsNamedWithItsCodeAndMarksNothing() = failure(LoginCheck.OtherCode(511)) {
        it.onlyMessage(R.string.common_login_other_code)
        assertEquals(listOf(511), it.message?.values)
    }

    @Test fun aServerWithAnotherCodeCountsMoreThanOneThatIsNotReached() {
        rig.answers[TWO] = LoginCheck.NoAnswer
        failure(LoginCheck.OtherCode(511), second = TWO) { it.onlyMessage(R.string.common_login_other_code) }
    }

    @Test fun afterAnotherCodeTheNextAddressCanStillWork() {
        rig.answers[ONE] = LoginCheck.OtherCode(511)
        test { model ->
            model.fill()
            model.addAddress()
            model.setAddress(1, TWO)
            model.submit()
            runCurrent()
            assertTrue(model.state.value is SetupState.ChoosePin)
        }
    }

    @Test fun anExpiredAccountIsNamedWithItsDay() = failure(LoginCheck.Expired(86_400)) {
        it.onlyMessage(R.string.common_login_expired_on)
        assertEquals(listOf(LocalDate.of(1970, 1, 2)), it.message?.values)
    }

    @Test fun anExpiredAccountWithoutADay() = failure(LoginCheck.Expired(null)) { it.onlyMessage(R.string.common_login_expired) }

    @Test fun tooManyRequests() =
        failure(LoginCheck.TooManyRequests) { it.onlyMessage(R.string.common_login_too_many_requests) }

    @Test fun aTakenBackPermit() = failure(LoginCheck.NotNow) { it.onlyMessage(R.string.common_login_too_many_requests) }

    @Test fun noPermit() {
        rig.calls.set("openForSync", null)
        test { model ->
            model.fill()
            model.submit()
            runCurrent()
            model.form.onlyMessage(R.string.common_login_too_many_requests)
            assertTrue(rig.made("checkNew").isEmpty())
        }
    }

    @Test fun aLoginThatCannotBeSavedDeletesTheAccount() {
        rig.calls.set("saveLogin", VaultResult.Unreadable)
        test { model ->
            model.fill()
            model.submit()
            runCurrent()
            model.form.onlyMessage(R.string.common_login_not_stored)
            assertEquals(listOf(AccountId(5)), rig.made("delete").single())
        }
    }

    @Test fun aFullStorageAtTheAccount() {
        rig.calls.set("create", Written.StorageFull)
        test { model ->
            model.fill()
            model.submit()
            runCurrent()
            model.form.onlyMessage(R.string.common_storage_full)
            assertTrue(rig.made("saveLogin").isEmpty())
        }
    }

    @Test fun theFirstChangeInAMarkedFieldRemovesMarkAndMessage() {
        rig.answers[ONE] = LoginCheck.WrongLogin
        test { model ->
            model.fill()
            model.submit()
            runCurrent()
            model.setAccountName("Home")
            assertTrue(model.form.password.error != null)
            model.setUsername("other")
            assertEquals(false, model.form.username.marked)
            assertNull(model.form.password.error)
            assertTrue(model.form.password.marked)
        }
    }

    // Steps 6 and 7

    @Test fun aRightLoginSavesTheAccountAndAsksForThePin() = test { model ->
        model.fill()
        model.submit()
        runCurrent()
        assertEquals(listOf("one.example", listOf(ONE), ServerNumber(1), rig.facts), rig.made("create").single())
        assertEquals(listOf(rig.pass, AccountId(5), Login("user", "secret")), rig.made("saveLogin").single())
        assertEquals(listOf(AccountId(5)), rig.made("changed").single())
        assertEquals(listOf(AccountId(5), 3, false), rig.made("setLimit").last())
        assertEquals(SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null), model.state.value)
    }

    @Test fun aTypedAccountNameIsKept() = test { model ->
        model.fill()
        model.setAccountName("Home")
        model.submit()
        runCurrent()
        assertEquals("Home", rig.made("create").single()[0])
    }

    // Steps 8 to 10

    @Test fun twoEqualPinsFinishTheSetup() = atThePin { model ->
        model.enterPin("1234")
        assertTrue((model.state.value as SetupState.ChoosePin).repeat)
        model.enterPin("1234")
        runCurrent()
        assertEquals(SetupState.Finished, model.state.value)
        assertEquals(listOf(rig.pass, "1234"), rig.made("setFirstPin").single())
        assertEquals("5", rig.settings.values[SettingName.ACCOUNT_IN_USE])
        assertEquals("2", rig.settings.values[SettingName.PROFILE_IN_USE])
        assertEquals(listOf(AccountId(5), SyncQueue.Reason.FIRST_LOAD), rig.made("start").single())
        val order = rig.calls.names()
        assertTrue(order.indexOf("finishSetup") < order.indexOf("start"))
    }

    @Test fun differentPinsStartAgain() = atThePin { model ->
        model.enterPin("1234")
        model.enterPin("4321")
        assertEquals(SetupState.ChoosePin(repeat = false, didNotMatch = true, message = null), model.state.value)
        model.enterPin("4321")
        model.enterPin("4321")
        runCurrent()
        assertEquals(SetupState.Finished, model.state.value)
    }

    @Test fun backReturnsFromTheRepeatToTheFirstEntry() = atThePin { model ->
        model.back()
        model.enterPin("1234")
        model.back()
        assertEquals(SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null), model.state.value)
    }

    @Test fun aPinThatIsNotSaved() {
        rig.calls.set("setFirstPin", false)
        pinNotSaved()
        assertTrue(rig.made("createOwner").isEmpty())
    }

    @Test fun anOwnerThatIsNotSaved() {
        rig.calls.set("createOwner", Written.StorageFull)
        pinNotSaved()
    }

    @Test fun anAccountSettingThatIsNotSaved() {
        rig.settings.full += SettingName.ACCOUNT_IN_USE
        pinNotSaved()
    }

    @Test fun aProfileSettingThatIsNotSaved() {
        rig.settings.full += SettingName.PROFILE_IN_USE
        pinNotSaved()
    }

    @Test fun anEndThatIsNotSaved() {
        rig.calls.set("finishSetup", false)
        pinNotSaved()
    }

    @Test fun aNewTryAfterAFailureFinishes() {
        rig.calls.set("finishSetup", false)
        atThePin { model ->
            model.enterPin("1234")
            model.enterPin("1234")
            runCurrent()
            rig.calls.set("finishSetup", true)
            model.enterPin("1234")
            model.enterPin("1234")
            runCurrent()
            assertEquals(SetupState.Finished, model.state.value)
        }
    }

    // A setup that was stopped

    @Test fun aSetupStoppedAtAnyStepStartsAgainEmpty() = test { first ->
        val stops: List<(SetupViewModel) -> Unit> = listOf(
            { it.fill() },
            { it.fill(); it.submit() },
            { it.fill(); it.submit(); runCurrent() },
            { it.fill(); it.submit(); runCurrent(); it.enterPin("1234") },
        )
        for (stop in stops) {
            val model = rig.model().also { runCurrent() }
            stop(model)
            val again = rig.model()
            runCurrent()
            assertEquals(first.state.value, again.state.value)
        }
    }

    // Helpers

    private val SetupViewModel.form get() = state.value as SetupState.Form

    private fun SetupViewModel.fill(address: String = ONE) {
        setAddress(0, address)
        setUsername("user")
        setPassword("secret")
    }

    private fun SetupState.Form.onlyMessage(id: Int) {
        assertEquals(id, message?.id)
        assertTrue((addresses + username + password).none { it.marked || it.error != null })
        assertEquals(false, checking)
    }

    private fun failure(answer: LoginCheck, second: String? = null, check: (SetupState.Form) -> Unit) {
        rig.answers[ONE] = answer
        test { model ->
            model.fill()
            if (second != null) {
                model.addAddress()
                model.setAddress(1, second)
            }
            model.submit()
            runCurrent()
            assertEquals(false, model.form.checking)
            assertTrue(rig.made("create").isEmpty())
            check(model.form)
        }
    }

    private fun atThePin(block: suspend TestScope.(SetupViewModel) -> Unit) = test { model ->
        model.fill()
        model.submit()
        runCurrent()
        block(model)
    }

    private fun pinNotSaved() = atThePin { model ->
        model.enterPin("1234")
        model.enterPin("1234")
        runCurrent()
        val state = model.state.value as SetupState.ChoosePin
        assertEquals(R.string.setup_pin_not_saved, state.message?.id)
        assertEquals(false, state.repeat)
        assertTrue(rig.made("start").isEmpty())
    }

    private fun test(block: suspend TestScope.(SetupViewModel) -> Unit) = runTest(main) {
        val model = rig.model()
        runCurrent()
        block(model)
    }
}
