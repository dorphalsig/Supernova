package app.suprnova.tablet.pin

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.then
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.screens.FakePinViewModel
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private val SIDEWAYS = DpSize(1280.dp, 772.dp)
private val UPRIGHT = DpSize(800.dp, 1252.dp)

private val NOTHING = Field("", error = null, marked = false)
private val EMPTY = PinState.ProveOwner("My provider", NOTHING, NOTHING, checking = false, waitSeconds = null, message = null)

private val WRONG = EMPTY.copy(
    username = NOTHING.copy(marked = true), password = NOTHING.copy(marked = true), message = Message(R.string.pin_prove_wrong),
)
private val NO_ANSWER = EMPTY.copy(message = Message(R.string.pin_prove_no_answer))

/** The fake, which also keeps the typed text in the state as the view model does. */
private class Keeping(private val fake: FakePinViewModel) : PinViewModel by fake {
    override fun setUsername(text: String) {
        fake.setUsername(text)
        keep { it.copy(username = it.username.copy(text = text)) }
    }

    override fun setPassword(text: String) {
        fake.setPassword(text)
        keep { it.copy(password = it.password.copy(text = text)) }
    }

    private fun keep(change: (PinState.ProveOwner) -> PinState.ProveOwner) {
        fake.state.value = change(fake.state.value as PinState.ProveOwner)
    }
}

/** The login form and the new PIN of "Forgot PIN": the keyboard, turning the tablet, Enter and the ways back. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w1280dp-h800dp")
class ForgotPinScreenTest {
    private fun ComposeUiTest.input(tag: String): SemanticsNodeInteraction =
        onNode(hasSetTextAction() and (hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))))

    private fun ComposeUiTest.tapOn(tag: String) {
        onNodeWithTag(tag).performTouchInput { click() }
        waitForIdle()
    }

    private fun ComposeUiTest.show(model: PinViewModel) = setContent {
        AppTheme { Box(Modifier.fillMaxSize().background(AppColors.Background)) { PinPrompt(model, {}, {}) } }
    }

    @Test
    fun turningTheTabletKeepsTheTextAndTheErrorAndSavesNoPassword() = runComposeUiTest {
        val fake = FakePinViewModel(EMPTY)
        var size by mutableStateOf(SIDEWAYS)
        val registry = SaveableStateRegistry(emptyMap()) { true }
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) {
                    AppTheme { PinPrompt(Keeping(fake), {}, {}) }
                }
            }
        }
        input("username").performTextInput("anna")
        input("password").performTextInput("secret")
        fake.state.value = (fake.state.value as PinState.ProveOwner).copy(message = Message(R.string.pin_prove_no_answer))
        size = UPRIGHT
        waitForIdle()
        input("username").assert(hasText("anna"))
        // Six dots, so all six letters are still there.
        input("password").assert(SemanticsMatcher("six hidden letters") { it.config[SemanticsProperties.EditableText].length == 6 })
        onNodeWithTag("message").assertExists()
        assertFalse("secret" in registry.performSave().toString())
    }

    @Test
    fun enterLeadsToThePasswordAndThenDoesWhatContinueDoes() = runComposeUiTest {
        val fake = FakePinViewModel(EMPTY)
        show(fake)
        tapOn("username")
        input("username").performImeAction()
        input("password").assertIsFocused()
        input("password").performImeAction()
        input("password").performTouchInput { click() }
        input("password").performKeyInput { pressKey(Key.Enter) }
        tapOn("continue")
        assertEquals(List(3) { "submitLogin()" }, fake.calls)
    }

    @Test
    fun duringAWaitContinueShowsTheTimeAndNothingIsSent() = runComposeUiTest {
        val fake = FakePinViewModel(EMPTY.copy(waitSeconds = 90))
        show(fake)
        onNodeWithText("Continue (1:30)").assertExists()
        onNodeWithTag("continue").assertIsNotEnabled()
        tapOn("password")
        input("password").performImeAction()
        assertEquals(emptyList<String>(), fake.calls)
    }

    @Test
    fun theWaitAndTheUnreadablePinHaveForgotPin() = runComposeUiTest {
        val fake = FakePinViewModel(PinState.Wait(seconds = 30))
        show(fake)
        tapOn("forgot_pin")
        fake.state.value = PinState.Unreadable
        waitForIdle()
        tapOn("forgot_pin")
        assertEquals(listOf("forgotPin()", "forgotPin()"), fake.calls)
    }

    /** Back with the real keys of Android, twice without a frame in between, does what two presses do. */
    @Test
    fun twoQuickPressesOfBackGoTwoStepsBack() = runAndroidComposeUiTest<ComponentActivity> {
        val fake = FakePinViewModel(EMPTY)
        // Back from the form leads to the prompt, where the next one cancels.
        val model = object : PinViewModel by fake {
            override fun back() {
                fake.back()
                fake.state.value = PinState.Enter(wrong = false)
            }
        }
        var cancelled = 0
        setContent { AppTheme { PinPrompt(model, {}, { cancelled++ }) } }
        waitForIdle()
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
        assertEquals(listOf("back()", "cancel()"), fake.calls)
        assertEquals(1, cancelled)
    }

    @Test
    fun eachStepOfTheNewPinStartsWithEmptyBoxesAndTheDifferenceShows() = runComposeUiTest {
        val fake = FakePinViewModel(PinState.ChooseNewPin(repeat = false, didNotMatch = false, message = null))
        show(fake)
        tapOn("key_1")
        tapOn("key_1")
        fake.state.value = PinState.ChooseNewPin(repeat = true, didNotMatch = false, message = null)
        waitForIdle()
        onNodeWithContentDescription("0 of 4 digits entered").assertExists()
        tapOn("key_1")
        fake.state.value = PinState.ChooseNewPin(repeat = false, didNotMatch = true, message = null)
        waitForIdle()
        onNodeWithContentDescription("0 of 4 digits entered").assertExists()
        onNodeWithText("The two PINs differ.").assertExists()
        fake.state.value = PinState.ChooseNewPin(repeat = false, didNotMatch = false, Message(R.string.pin_new_not_saved))
        waitForIdle()
        onNodeWithText("The new PIN could not be saved. Try again.").assertExists()
    }

    /** With the keyboard open, the field in use and the error are whole and above it. */
    @Test
    fun theKeyboardCoversNeitherTheFieldsNorTheError() = runComposeUiTest {
        val fake = FakePinViewModel(EMPTY)
        var size by mutableStateOf(SIDEWAYS)
        var keyboard by mutableFloatStateOf(0f)
        var window = 0
        setContent {
            window = LocalWindowInfo.current.containerSize.height
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (keyboard * window).toInt())).build()
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.WindowInsets(insets) then DeviceConfigurationOverride.WindowSize(size),
            ) { AppTheme { PinPrompt(fake, {}, {}) } }
        }
        fun open(share: Float, frames: Int) {
            for (frame in 1..frames) {
                keyboard = share * frame / frames
                mainClock.advanceTimeByFrame()
            }
            waitForIdle()
        }
        val covered = mutableListOf<String>()
        fun check(node: SemanticsNodeInteraction, what: String) {
            val found = node.fetchSemanticsNode()
            val top = found.positionInRoot.y
            val bottom = top + found.size.height
            val limit = window * (1 - keyboard)
            if (top < 0 || bottom > limit + 1) covered += "$what, $size: $top to $bottom, keyboard from $limit"
        }
        for ((screen, share) in listOf(SIDEWAYS to 0.56f, UPRIGHT to 0.35f, UPRIGHT to 0.65f)) {
            for ((name, state) in listOf("no error" to EMPTY, "wrong login" to WRONG, "no answer" to NO_ANSWER)) {
                for (tag in listOf("username", "password")) {
                    size = screen
                    fake.state.value = state
                    open(0f, frames = 1)
                    input(tag).performScrollTo().performTouchInput { click() }
                    open(share, frames = 15)
                    input(tag).assertIsFocused()
                    check(input(tag), "$tag, $name")
                    // The error below the password is part of it, any other one stands by itself.
                    if (state == WRONG) check(onNodeWithText("Wrong username or password.", useUnmergedTree = true), "error at $tag")
                    if (state == NO_ANSWER) check(onNodeWithTag("message"), "message at $tag")
                }
            }
        }
        assertEquals("", covered.joinToString("\n"))
    }
}
