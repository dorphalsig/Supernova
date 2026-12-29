package app.suprnova.tv.pin

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.screens.FakePinViewModel
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Longer than the fields are wide. */
private val LONG = "a-very-long-username-that-fills-the-whole-field-and-goes-on-behind-its-end-for-some-more-letters"

private val NOTHING = Field("", error = null, marked = false)
private val FILLED = Field(LONG, error = null, marked = false)
private val EMPTY = PinState.ProveOwner("My provider", NOTHING, NOTHING, checking = false, waitSeconds = null, message = null)
private val TYPED = EMPTY.copy(username = FILLED, password = FILLED)
private val WRONG = TYPED.copy(
    username = FILLED.copy(marked = true), password = FILLED.copy(marked = true), message = Message(R.string.pin_prove_wrong),
)
private val FIRST = PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null)
private val REPEAT = FIRST.copy(repeat = true)

/** The fake, whose Back leads where the one of the view model leads. */
private class Stepping(private val fake: FakePinViewModel) : PinViewModel by fake {
    override fun back() {
        fake.back()
        val now = fake.state.value
        fake.state.value = if (now is PinState.ChooseNewPin && now.repeat) FIRST else PinState.Enter(wrong = false)
    }
}

/** The login form and the new PIN of "Forgot PIN" on the TV: the arrow keys, the number keys and the ways back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w960dp-h540dp-television-xhdpi")
class ForgotPinScreenTest {
    private fun ComposeUiTest.press(key: Key) {
        onNode(isFocused()).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.focusIsOn(tag: String) =
        onNode(isFocused() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag)))).assertExists("the focus is not on $tag")

    /** Presses the keys one after the other and checks where the focus is after each. */
    private fun ComposeUiTest.walk(vararg steps: Pair<Key, String>) = steps.forEachIndexed { index, (key, tag) ->
        press(key)
        runCatching { focusIsOn(tag) }.onFailure { throw AssertionError("step ${index + 1}, $key: ${it.message}") }
    }

    private fun ComposeUiTest.input(tag: String) =
        onNode(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))))

    private fun ComposeUiTest.show(model: PinViewModel, onCancel: () -> Unit = {}) = setContent {
        AppTheme { Box(Modifier.fillMaxSize().background(AppColors.Background)) { PinPrompt(model, {}, onCancel) } }
    }

    @Test
    fun everyFieldAndButtonIsReachedByArrowKeysAlsoWithLongTexts() = runComposeUiTest {
        val fake = FakePinViewModel(TYPED)
        show(fake)
        waitForIdle()
        focusIsOn("username")
        walk(
            Key.DirectionDown to "password", Key.DirectionDown to "continue", Key.DirectionRight to "cancel",
            Key.DirectionUp to "password", Key.DirectionUp to "username", Key.DirectionDown to "password",
            Key.DirectionDown to "continue", Key.DirectionRight to "cancel", Key.DirectionLeft to "continue",
            Key.DirectionUp to "password",
        )
        walk(Key.DirectionDown to "continue", Key.DirectionCenter to "continue", Key.DirectionRight to "cancel", Key.DirectionCenter to "cancel")
        assertEquals(listOf("submitLogin()", "back()"), fake.calls)
    }

    /** While the servers are asked the fields are off, and the way out stays. A wait shows on Continue. */
    @Test
    fun theFocusStaysOnTheButtonsWhileTheLoginIsCheckedAndDuringAWait() = runComposeUiTest {
        val fake = FakePinViewModel(TYPED)
        show(fake)
        walk(Key.DirectionDown to "password", Key.DirectionDown to "continue")
        fake.state.value = TYPED.copy(checking = true)
        waitForIdle()
        focusIsOn("continue")
        onNodeWithTag("progress").assertExists()
        walk(Key.DirectionRight to "cancel")
        fake.state.value = TYPED.copy(message = Message(R.string.pin_prove_no_answer))
        waitForIdle()
        onNodeWithTag("message").assertExists()
        focusIsOn("cancel")
        fake.state.value = TYPED.copy(waitSeconds = 90)
        waitForIdle()
        walk(Key.DirectionLeft to "continue")
        onNodeWithText("Continue (1:30)").assertExists()
    }

    @Test
    fun afterAWrongLoginTheFocusIsOnThePassword() = runComposeUiTest {
        val fake = FakePinViewModel(TYPED)
        show(fake)
        walk(Key.DirectionDown to "password", Key.DirectionDown to "continue")
        fake.state.value = WRONG
        waitForIdle()
        onNodeWithText("Wrong username or password.").assertExists()
        focusIsOn("password")
        walk(Key.DirectionDown to "continue")
    }

    @Test
    fun noPasswordIsInTheSavedState() = runComposeUiTest {
        val registry = SaveableStateRegistry(emptyMap()) { true }
        val fake = FakePinViewModel(EMPTY)
        setContent { CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { AppTheme { PinPrompt(fake, {}, {}) } } }
        input("password").performTextInput("secret")
        waitForIdle()
        input("password").assert(SemanticsMatcher("six hidden letters") { it.config[SemanticsProperties.EditableText].length == 6 })
        assertFalse("secret" in registry.performSave().toString())
    }

    /** Also from the button below the pad, during a wait and with an unreadable PIN. */
    @Test
    fun forgotPinIsReachedByArrowKeysAndTheNumberKeysStillWorkThere() = runComposeUiTest {
        val fake = FakePinViewModel(PinState.Enter(wrong = false))
        show(fake)
        waitForIdle()
        walk(Key.DirectionDown to "key_4", Key.DirectionDown to "key_7", Key.DirectionDown to "key_cancel", Key.DirectionDown to "forgot_pin")
        for (key in listOf(Key.One, Key.Two, Key.Three, Key.Four)) press(key)
        assertEquals(listOf("enter(***)"), fake.calls)
        fake.calls.clear()
        press(Key.DirectionCenter)
        walk(Key.DirectionUp to "key_0", Key.DirectionDown to "forgot_pin")
        fake.state.value = PinState.Wait(seconds = 30)
        waitForIdle()
        focusIsOn("key_cancel")
        walk(Key.DirectionDown to "forgot_pin", Key.DirectionUp to "key_cancel", Key.DirectionDown to "forgot_pin")
        press(Key.DirectionCenter)
        assertEquals(listOf("forgotPin()", "forgotPin()"), fake.calls)
    }

    @Test
    fun eachStepOfTheNewPinStartsOnOneWithEmptyBoxesAndTakesTheNumberKeys() = runComposeUiTest {
        val fake = FakePinViewModel(FIRST)
        show(fake)
        waitForIdle()
        focusIsOn("key_1")
        walk(Key.DirectionDown to "key_4", Key.DirectionDown to "key_7", Key.DirectionDown to "key_back")
        press(Key.One)
        onNodeWithContentDescription("1 of 4 digits entered").assertExists()
        fake.state.value = REPEAT
        waitForIdle()
        focusIsOn("key_1")
        onNodeWithContentDescription("0 of 4 digits entered").assertExists()
        for (key in listOf(Key.One, Key.Two, Key.Three, Key.Four)) press(key)
        assertEquals(listOf("enter(***)"), fake.calls)
        fake.state.value = FIRST.copy(didNotMatch = true)
        waitForIdle()
        focusIsOn("key_1")
        onNodeWithText("The two PINs differ.").assertExists()
        fake.state.value = FIRST.copy(message = Message(R.string.pin_new_not_saved))
        waitForIdle()
        onNodeWithText("The new PIN could not be saved. Try again.").assertExists()
        onNodeWithTag("forgot_pin").assertDoesNotExist()
    }

    /** Back with the real keys of Android, twice without a frame in between, does what two presses do. */
    @Test
    fun twoQuickPressesOfBackGoTwoStepsBack() = runAndroidComposeUiTest<ComponentActivity> {
        val fake = FakePinViewModel(REPEAT)
        var cancelled = 0
        setContent { AppTheme { PinPrompt(Stepping(fake), {}, { cancelled++ }) } }
        waitForIdle()
        fun backTwice() {
            mainClock.autoAdvance = false
            runOnUiThread {
                repeat(2) {
                    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                        activity!!.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_BACK))
                    }
                }
            }
            mainClock.autoAdvance = true
            waitForIdle()
        }
        backTwice()
        assertEquals(listOf("back()", "back()"), fake.calls)
        assertEquals(0, cancelled)

        fake.calls.clear()
        fake.state.value = TYPED
        waitForIdle()
        backTwice()
        assertEquals(listOf("back()", "cancel()"), fake.calls)
        assertEquals(1, cancelled)
    }
}
