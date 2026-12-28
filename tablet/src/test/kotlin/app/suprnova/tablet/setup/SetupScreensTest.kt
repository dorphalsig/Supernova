package app.suprnova.tablet.setup

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.test.then
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import app.suprnova.core.R
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Message
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.StartScreen
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Test

private fun field(text: String = "", error: Int? = null, note: Int? = null) =
    Field(text, error?.let { Message(it) }, marked = error != null, note = note?.let { Message(it) })

private fun form(
    addresses: List<Field> = listOf(field()), checking: Boolean = false, message: Int? = null,
    password: Field = field(), username: Field = field(),
) = SetupState.Form(addresses, username, password, field(), checking, message?.let { Message(it) })

private fun models(state: SetupState) = FakeViewModels().also { it.setupModel.state.value = state }

private fun models(frame: String) = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }

@Composable
private fun Setup(models: FakeViewModels, onFinished: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { SetupScreen(models.setupModel, onFinished) }
}

private fun isIn(tag: String) = hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))

@OptIn(ExperimentalTestApi::class)
class SetupScreensTest : ScreenChecks() {
    private fun ComposeUiTest.input(tag: String) = onNode(hasSetTextAction() and isIn(tag))

    @Test
    fun eachErrorShowsItsMessageAtItsField() = runComposeUiTest {
        val models = models(form())
        setContent { Setup(models) }
        fun shows(state: SetupState, tag: String, text: String) {
            models.setupModel.state.value = state
            waitForIdle()
            onNode(hasText(text) and hasAnyAncestor(hasTestTag(tag))).assertExists()
        }
        shows(
            form(username = field("anna"), password = field("x", error = R.string.common_login_wrong)),
            "password", "The provider refused this username or password.",
        )
        shows(
            form(addresses = listOf(field("a"), field("b", error = R.string.common_login_no_answer))),
            "server_address_2", "No server answers at this address.",
        )
        // The messages that belong to no field stand below the fields.
        for (message in listOf(
            R.string.common_login_no_network, R.string.common_login_expired, R.string.common_login_too_many_requests,
            R.string.common_login_not_stored, R.string.common_storage_full,
        )) {
            models.setupModel.state.value = form(message = message)
            waitForIdle()
            onNodeWithTag("message").assertExists()
        }
    }

    @Test
    fun aKeyboardGoesThroughTheFieldsAndSubmits() = runComposeUiTest {
        val models = models(form())
        setContent { Setup(models) }
        input("server_address").requestFocus()
        input("server_address").performTextInput("line.example.net")
        fun press(tag: String, key: Key) {
            input(tag).performKeyInput { pressKey(key) }
            waitForIdle()
        }
        press("server_address", Key.Enter)
        input("username").assertIsFocused()
        input("username").performTextInput("anna")
        press("username", Key.Tab)
        input("password").assertIsFocused()
        input("password").performTextInput("secret")
        input("password").performImeAction()
        input("account_name").assertIsFocused()
        press("account_name", Key.Enter)
        assertEquals(
            listOf("setAddress(0, line.example.net)", "setUsername(anna)", "setPassword(***)", "submit()"),
            models.setupModel.calls,
        )
    }

    @Test
    fun aMouseReachesTheFieldsAndTheButtons() = runComposeUiTest {
        val models = models(form(addresses = listOf(field(), field())))
        setContent { Setup(models) }
        fun click(tag: String) = onNodeWithTag(tag).performMouseInput { click() }
        input("username").performMouseInput { click() }
        input("username").assertIsFocused()
        click("add_address")
        click("remove_address_2")
        click("continue")
        assertEquals(listOf("addAddress()", "removeAddress(1)", "submit()"), models.setupModel.calls)
    }

    @Test
    fun turningTheTabletKeepsTheTypedText() = runComposeUiTest {
        val models = models(form())
        var size by mutableStateOf(DpSize(1280.dp, 772.dp))
        setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Setup(models) }
        }
        input("username").performTextInput("anna")
        input("password").performTextInput("secret")
        size = DpSize(800.dp, 1252.dp)
        waitForIdle()
        input("username").assert(hasText("anna"))
        // Six dots, so all six letters are still there.
        input("password").assert(
            SemanticsMatcher("six hidden letters") { it.config[SemanticsProperties.EditableText].length == 6 },
        )
    }

    /**
     * Insets stand for the on-screen keyboard. It slides in over several frames, as on a device, or is there at once.
     * All sizes are drawn into the same window, so the keyboard is a share of its height and the places are pixels.
     */
    @Test
    fun theWholeFieldStaysAboveTheKeyboard() = runComposeUiTest {
        val sideways = DpSize(1280.dp, 772.dp)
        val upright = DpSize(800.dp, 1252.dp)
        val fields = listOf("server_address_1", "server_address_2", "username", "password", "account_name")
        val models = models(form(addresses = listOf(field(), field())))
        var size by mutableStateOf(sideways)
        var keyboard by mutableFloatStateOf(0f)
        var window = 0
        setContent {
            window = LocalWindowInfo.current.containerSize.height
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (keyboard * window).toInt())).build()
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.WindowInsets(insets) then DeviceConfigurationOverride.WindowSize(size),
            ) { Setup(models) }
        }
        fun open(share: Float, frames: Int) {
            for (frame in 1..frames) {
                keyboard = share * frame / frames
                mainClock.advanceTimeByFrame()
            }
            waitForIdle()
        }
        fun close() = open(0f, frames = 1)
        fun tap(tag: String) = input(tag).performScrollTo().performTouchInput { click() }
        val covered = mutableListOf<String>()
        fun check(tag: String, how: String) {
            input(tag).assertIsFocused()
            val node = input(tag).fetchSemanticsNode()
            val top = node.positionInRoot.y
            val bottom = top + node.size.height
            val limit = window * (1 - keyboard)
            if (top < 0 || bottom > limit + 1) covered += "$tag, $size, $how: $top to $bottom, keyboard from $limit"
        }

        // Upright, a keyboard of usual height covers no field. The higher one makes the form scroll there too.
        for ((screen, share) in listOf(sideways to 0.56f, upright to 0.35f, upright to 0.65f)) {
            size = screen
            for (frames in listOf(1, 15)) {
                for (tag in fields) {
                    close()
                    tap(tag)
                    open(share, frames)
                    check(tag, "opened in $frames frames")
                }
            }
            close()
            tap(fields.first())
            open(share, frames = 15)
            for ((from, to) in fields.zipWithNext()) {
                input(from).performImeAction()
                waitForIdle()
                check(to, "from the field before")
            }
        }
        assertEquals("", covered.joinToString("\n"))
    }

    @Test
    fun aRemovedAddressLeavesNoTextInTheOtherField() = runComposeUiTest {
        val models = models(form(addresses = listOf(field("first"), field("second"))))
        setContent { Setup(models) }
        models.setupModel.state.value = form(addresses = listOf(field("second")))
        waitForIdle()
        input("server_address").assert(hasText("second"))
    }

    @Test
    fun duringTheCheckTheFieldsAreOffAndAProgressShows() = runComposeUiTest {
        val models = models(form())
        setContent { Setup(models) }
        onNodeWithTag("progress").assertDoesNotExist()
        models.setupModel.state.value = form(checking = true)
        waitForIdle()
        onNodeWithTag("progress").assertExists()
        onNode(isIn("username") and SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled)).assertExists()
    }

    @Test
    fun theMemoryNoticeLeadsOn() = runComposeUiTest {
        val models = models(SetupState.MemoryNotice)
        setContent { Setup(models) }
        onNodeWithTag("continue").performMouseInput { click() }
        assertEquals(listOf("continueAfterMemoryNotice()"), models.setupModel.calls)
    }

    @Test
    fun thePinEntriesAreNotBuiltYet() = runComposeUiTest {
        val models = models(SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null))
        setContent { Setup(models) }
        onNodeWithText("Not built yet").assertExists()
    }

    @Test
    fun theEndOfTheSetupIsReported() = runComposeUiTest {
        var finished = 0
        val models = models(SetupState.Finished)
        setContent { Setup(models) { finished++ } }
        waitForIdle()
        assertEquals(1, finished)
    }

    @Test
    fun layoutOfTheFrames() {
        val frames = listOf("T13", "T13b", "T13e", "T13f").map { frame ->
            ScreenState(frame, "setup_form", longNames = null) { Setup(models(frame)) }
        }
        // States without a row in layout.csv: only the checks of every screen run for them.
        val others = listOf(
            ScreenState("notice", "setup_notice", longNames = null) { Setup(models(SetupState.MemoryNotice)) },
            ScreenState("errors", "setup_form", longNames = null) {
                Setup(models(form(password = field("x", error = R.string.common_login_wrong), message = R.string.common_storage_full)))
            },
            ScreenState("checking", "setup_form", longNames = null) { Setup(models(form(checking = true))) },
        )
        checkLayout(Device.TABLET, "T48", screens = setOf("setup_form", "setup_notice"), states = frames + others)
    }

    /** `AppFrame` with the fakes, brought to the screen and the condition of a row. */
    private class Frame : AppUnderTest {
        // No start screen until the row is known.
        val models = FakeViewModels().also { it.appModel.start.value = StartScreen.NOTHING }

        override val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
        }

        override fun arrange(row: ActionRow, hand: Hand) {
            models.setupModel.state.value = when (row.screen) {
                "setup_notice" -> SetupState.MemoryNotice
                else -> form(
                    addresses = List(if (row.condition == "Two or more addresses") 2 else 1) { field() },
                    checking = row.condition == "checking",
                )
            }
            models.appModel.start.value = StartScreen.SETUP
        }

        override fun calls() = models.setupModel.calls

        override fun answer(row: ActionRow) {
            models.setupModel.state.value = when (row.then) {
                "Form" -> form()
                "ChoosePin" -> SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null)
                "Form with errors" -> form(password = field(error = R.string.common_login_wrong))
                else -> error("Unknown answer ${row.then}")
            }
        }
    }

    @Test
    fun navigation() {
        checkNavigation(Device.TABLET, "T48", screens = setOf("setup_notice", "setup_form")) { Frame() }
    }
}
