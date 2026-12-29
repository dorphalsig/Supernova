package app.suprnova.tv.setup

import app.suprnova.core.storage.ChannelList
import app.suprnova.tv.frame.HomeEvents
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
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
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LoadingState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import app.suprnova.tv.frame.LiveTvEvents
import app.suprnova.tv.frame.Screens
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

private val SETUP_FRAMES = listOf("15", "15c", "15d", "15e", "15f", "15g", "15h", "15i", "15j")

private fun models(frame: String) = FakeViewModels().also {
    ExampleStates.frames.getValue(frame).setUp(it)
    // The shared example of 15g holds the refused login as the message of the form. The real view model puts it on the password.
    if (frame == "15g") {
        val shown = it.setupModel.state.value as SetupState.Form
        it.setupModel.state.value = shown.copy(
            username = shown.username.copy(marked = true),
            password = shown.password.copy(error = shown.message, marked = true), message = null,
        )
    }
}

@Composable
private fun Setup(models: FakeViewModels, onFinished: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { SetupScreen(models.setupModel, onFinished) }
}

@Composable
private fun Loading(models: FakeViewModels, onLiveTv: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { LoadingScreen(models.loadingModel, models.features, onLiveTv, {}) }
}

private fun field(text: String = "", error: Int? = null) = Field(text, error?.let { Message(it) }, marked = error != null)

private fun form(
    addresses: Int = 1, checking: Boolean = false, message: Int? = null, error: Int? = null,
) = SetupState.Form(
    List(addresses) { field() }, field(), field(error = error), field(), checking, message?.let { Message(it) },
)

private fun loading(vararg parts: Pair<CatalogPart, PartState>, canStart: Boolean = false) =
    LoadingState(parts.toMap(), canStart, waitsForPlayback = false)

@OptIn(ExperimentalTestApi::class)
class SetupScreensTest : ScreenChecks() {
    private fun ComposeUiTest.press(key: Key) {
        onNode(isFocused()).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.focusIsOn(tag: String) = onNode(isFocused() and (hasTestTag(tag) or androidx.compose.ui.test.hasAnyAncestor(hasTestTag(tag)))).assertExists()

    @Test
    fun theDirectionKeysGoThroughTheFormWithTwoAddresses() = runComposeUiTest {
        val models = models("15h")
        setContent { Setup(models) }
        waitForIdle()
        focusIsOn("server_address_1")
        press(Key.DirectionRight)
        focusIsOn("remove_address_1")
        press(Key.DirectionCenter)
        assertEquals("removeAddress(0)", models.setupModel.calls.last())
        press(Key.DirectionLeft)
        focusIsOn("server_address_1")
        press(Key.DirectionDown)
        focusIsOn("server_address_2")
        press(Key.DirectionDown)
        focusIsOn("add_address")
        press(Key.DirectionDown)
        focusIsOn("username")
        press(Key.DirectionDown)
        focusIsOn("password")
        press(Key.DirectionDown)
        focusIsOn("account_name")
        press(Key.DirectionDown)
        focusIsOn("continue")
    }

    @Test
    fun theFocusGoesToTheFirstAddressWhenOneIsRemoved() = runComposeUiTest {
        val models = models("15h")
        setContent { Setup(models) }
        waitForIdle()
        press(Key.DirectionRight)
        models.setupModel.state.value = form(addresses = 1)
        waitForIdle()
        focusIsOn("server_address")
    }

    @Test
    fun theFormShowsTheErrorOfAFieldAndTheMessageOfTheForm() = runComposeUiTest {
        val models = FakeViewModels()
        models.setupModel.state.value = form(message = R.string.common_login_no_network, error = R.string.common_login_wrong)
        setContent { Setup(models) }
        onNodeWithText("The provider refused this username or password.").assertExists()
        onNodeWithText("This device has no network connection.").assertExists()
    }

    @Test
    fun duringTheCheckContinueShowsProgressAndKeepsTheFocus() = runComposeUiTest {
        val models = FakeViewModels()
        models.setupModel.state.value = form()
        setContent { Setup(models) }
        waitForIdle()
        onNodeWithTag("progress").assertDoesNotExist()
        models.setupModel.state.value = form(checking = true)
        waitForIdle()
        focusIsOn("continue")
        onNodeWithTag("progress").assertExists()
        // The fields are off, so no key reaches one.
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        focusIsOn("add_address")
    }

    @Test
    fun thePinIsHandedOverAfterFourDigitsAndTheMessageGoesWithTheFirst() = runComposeUiTest {
        val models = models("15j")
        setContent { Setup(models) }
        waitForIdle()
        onNodeWithText("The two PINs differ.").assertExists()
        press(Key.One)
        onNodeWithText("The two PINs differ.").assertDoesNotExist()
        press(Key.Two)
        press(Key.Backspace)
        press(Key.Three)
        press(Key.Four)
        assertEquals(emptyList<String>(), models.setupModel.calls)
        press(Key.Five)
        assertEquals(listOf("enterPin(***)"), models.setupModel.calls)
    }

    @Test
    fun theRepeatedEntryStartsOnOneAndHasABackKey() = runComposeUiTest {
        val models = models("15d")
        setContent { Setup(models) }
        waitForIdle()
        onNodeWithTag("key_back").assertDoesNotExist()
        press(Key.DirectionRight)
        ExampleStates.frames.getValue("15e").setUp(models)
        waitForIdle()
        focusIsOn("key_1")
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        press(Key.DirectionDown)
        focusIsOn("key_back")
        press(Key.DirectionCenter)
        assertEquals(listOf("back()"), models.setupModel.calls)
    }

    @Test
    fun theEndOfTheSetupIsReported() = runComposeUiTest {
        val models = FakeViewModels()
        models.setupModel.state.value = SetupState.Finished
        var finished = 0
        setContent { Setup(models) { finished++ } }
        waitForIdle()
        assertEquals(1, finished)
    }

    @Test
    fun theButtonTakesTheFocusAndTheRemoteReachesRetry() = runComposeUiTest {
        val models = FakeViewModels()
        val channels = CatalogPart.CHANNELS to PartState.Failed(SyncProblem.NO_ANSWER)
        models.loadingModel.state.value = loading(channels)
        var left = 0
        setContent { Loading(models) { left++ } }
        waitForIdle()
        focusIsOn("retry")
        onNodeWithText("Your provider isn’t answering").assertExists()
        onNodeWithTag("start_live_tv").assertDoesNotExist()
        press(Key.DirectionCenter)
        assertEquals("retry(CHANNELS)", models.loadingModel.calls.last())
        // The part loads again, so its button is gone, and then Live TV can start.
        models.loadingModel.state.value = loading(CatalogPart.CHANNELS to PartState.Loading(1))
        waitForIdle()
        models.loadingModel.state.value = loading(
            CatalogPart.CHANNELS to PartState.Done, CatalogPart.MOVIES to PartState.Failed(SyncProblem.EMPTY), canStart = true,
        )
        waitForIdle()
        focusIsOn("start_live_tv")
        press(Key.DirectionUp)
        focusIsOn("retry")
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(listOf("retry(CHANNELS)"), models.loadingModel.calls)
        assertEquals(1, left)
    }

    @Test
    fun eachStateAndProblemOfALineHasItsText() = runComposeUiTest {
        val models = FakeViewModels()
        setContent { Loading(models) }
        val texts = mapOf(
            PartState.Waiting to "Waiting", PartState.WaitingForPlayback to "Waiting until playback ends",
            PartState.Loading(0) to "Loading", PartState.Loading(5) to "5 series so far", PartState.Done to "Done",
            PartState.Failed(SyncProblem.WRONG_LOGIN) to "The provider refused this login",
            PartState.Failed(SyncProblem.EXPIRED) to "This account has expired",
            PartState.Failed(SyncProblem.TOO_MANY_REQUESTS) to "The provider accepts no more requests at the moment",
            PartState.Failed(SyncProblem.STORAGE_FULL) to "The device’s storage is full",
            PartState.Failed(SyncProblem.LOGIN_UNREADABLE) to "The stored login can’t be read. Restart the device",
            PartState.Failed(SyncProblem.NOT_A_LIST) to "This part could not be loaded",
        )
        for ((state, text) in texts) {
            models.loadingModel.state.value = loading(CatalogPart.SERIES to state)
            waitForIdle()
            onNodeWithText(text).assertExists()
            // A part that the state does not hold, such as the guide without its feature, has no line.
            onNodeWithText("Guide").assertDoesNotExist()
        }
    }

    @Test
    fun aPartThatLoadsSaysHowMuchIsStored() = runComposeUiTest {
        val models = FakeViewModels()
        setContent { Loading(models) }
        fun show(channels: Int, others: Int) {
            models.loadingModel.state.value = loading(
                CatalogPart.CHANNELS to PartState.Loading(channels), CatalogPart.MOVIES to PartState.Loading(others),
                CatalogPart.SERIES to PartState.Loading(others), CatalogPart.GUIDE to PartState.Loading(others),
            )
            waitForIdle()
        }
        show(channels = 1, others = 1)
        for (text in listOf("1 channel so far", "1 movie so far", "1 series so far", "1 program so far")) onNodeWithText(text).assertIsDisplayed()
        show(channels = 12_000, others = 3_500)
        for (text in listOf("12,000 channels so far", "3,500 movies so far", "3,500 series so far", "3,500 programs so far")) {
            onNodeWithText(text).assertIsDisplayed()
        }
    }

    @Test
    fun aLineCountsWhatItFindsAndThenFillsItsBar() = runComposeUiTest {
        val models = FakeViewModels()
        setContent { Loading(models) }
        val steps = listOf(
            PartState.Loading(500, found = 12_000) to ("12,000 channels found" to null),
            PartState.Loading(14_000, found = 56_000, total = 56_000) to ("14,000 of 56,000 channels" to 0.25f),
            PartState.Loading(56_000, found = 56_000, total = 56_000, sorting = true) to ("Sorting channels" to null),
            PartState.Done to ("Done" to 1f),
        )
        for ((state, shown) in steps) {
            val (text, share) = shown
            models.loadingModel.state.value = loading(CatalogPart.CHANNELS to state)
            waitForIdle()
            onNodeWithText(text).assertIsDisplayed()
            onNode(hasProgressBarRangeInfo(share?.let { ProgressBarRangeInfo(it, 0f..1f) } ?: ProgressBarRangeInfo.Indeterminate)).assertExists()
        }
    }

    @Test
    fun layoutOfTheFrames() {
        val setup = SETUP_FRAMES.map { frame ->
            ScreenState(frame, ExampleStates.frames.getValue(frame).screen, longNames = null) { Setup(models(frame)) }
        }
        val loading = listOf("16", "16b").map { frame -> ScreenState(frame, "loading", longNames = null) { Loading(models(frame)) } }
        checkLayout(Device.TV, "T37", states = setup + loading)
    }

    @Test
    fun layoutOfPrivacy() {
        val form = listOf("15", "15g", "15h", "15i").map { frame ->
            ScreenState(frame, "setup_form", longNames = null) { Setup(models(frame)) }
        }
        val page = ScreenState("15p", "setup_privacy", longNames = null, open = { choose("privacy") }) { Setup(models("15")) }
        checkLayout(Device.TV, "S52", states = form + page)
    }

    @Test
    fun navigationOfPrivacy() {
        checkNavigation(Device.TV, "S52") { Frame() }
    }

    // The size of the TV, and texts so long that the cursor stands right of "Continue": a field reports only its cursor
    // as focused, and the focus search for Left then picks a button below instead of "Privacy".
    @Test
    @Config(qualifiers = "w960dp-h540dp-television-xhdpi")
    fun leftFromEveryPartOfTheFormLeadsToPrivacyAndRightLeadsBack() = runComposeUiTest {
        val models = FakeViewModels()
        val long = "a text that is longer than Continue is wide"
        models.setupModel.state.value = SetupState.Form(
            listOf(Field("http://127.0.0.1:49166", null, false, Message(R.string.common_address_not_encrypted))),
            field(long), field(long), field(long), checking = false, message = null,
        )
        setContent { Setup(models) }
        waitForIdle()
        for (tag in listOf("server_address", "add_address", "username", "password", "account_name", "continue")) {
            focusIsOn(tag)
            press(Key.DirectionLeft)
            focusIsOn("privacy")
            press(Key.DirectionRight)
            focusIsOn(tag)
            press(Key.DirectionDown)
        }
        assertEquals(emptyList<String>(), models.setupModel.calls)
    }

    @Test
    fun thePrivacyPageHasTheFocusOnBackAndThenOnItsButton() = runComposeUiTest {
        val models = FakeViewModels()
        models.setupModel.state.value = SetupState.Form(
            listOf(field()), field("anna"), field(), field(), checking = false, message = null,
        )
        setContent { Setup(models) }
        waitForIdle()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        onNodeWithTag("screen:setup_form").assertDoesNotExist()
        focusIsOn("back")
        press(Key.DirectionCenter)
        onNodeWithText("anna").assertExists()
        focusIsOn("privacy")
        press(Key.DirectionRight)
        focusIsOn("server_address")
        assertEquals(emptyList<String>(), models.setupModel.calls)
    }

    @Test
    fun aPageThatIsTooLongScrollsWithUpAndDownAndKeepsBack() = runComposeUiTest {
        val models = FakeViewModels()
        models.setupModel.state.value = form()
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.FontScale(2f)) { Setup(models) } }
        waitForIdle()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        onNodeWithTag("address_note").assertIsNotDisplayed()
        repeat(4) { press(Key.DirectionDown) }
        onNodeWithTag("address_note").assertIsDisplayed()
        repeat(4) { press(Key.DirectionUp) }
        onNodeWithTag("title").assertIsDisplayed()
        focusIsOn("back")
    }

    /** `AppFrame` with the fakes, brought to the screen and the condition of a row. */
    private class Frame : AppUnderTest {
        // No start screen until the row is known.
        val models = FakeViewModels().also { it.appModel.start.value = StartScreen.NOTHING }
        private var fromSettings by mutableStateOf(false)
        private var asked = false
        private var viaHome by mutableStateOf(false)
        private var opened = false

        override val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                // The way to the loading screen from Settings, with stand-ins for the screens on the way.
                val screens = remember {
                    val home = Screens().home
                    Screens(
                        home = { model, events ->
                            home(model, events)
                            if (fromSettings || viaHome) OnceFromHome(events)
                        },
                        liveTv = { _, _, events -> if (fromSettings) Once(events) },
                        pin = { _, correct, _ -> if (fromSettings) LaunchedEffect(Unit) { correct() } },
                        settings = { _, _, toLoading, _ -> if (fromSettings) LaunchedEffect(Unit) { toLoading() } },
                    )
                }
                AppFrame(models, screens)
            }
        }

        @Composable
        private fun OnceFromHome(events: HomeEvents) = LaunchedEffect(Unit) {
            if (fromSettings) {
                if (!asked) events.onTopic(ChannelList.All(emptyList()))
            } else if (!opened) {
                opened = true
                events.onLoading()
            }
        }

        @Composable
        private fun Once(events: LiveTvEvents) = LaunchedEffect(Unit) {
            if (!asked) {
                asked = true
                events.onEditRegions()
            }
        }

        override fun arrange(row: ActionRow, hand: Hand) {
            val setup = models.setupModel.state
            when (row.screen) {
                "setup_notice" -> setup.value = SetupState.MemoryNotice
                "setup_form" -> setup.value = form(
                    addresses = if (row.condition == "Two or more addresses") 2 else 1, checking = row.condition == "checking",
                )
                "setup_privacy" -> setup.value = form()
                "setup_pin", "setup_pin_repeat" -> setup.value = SetupState.ChoosePin(row.screen == "setup_pin_repeat", didNotMatch = false, message = null)
                "loading" -> ExampleStates.frames.getValue("16").setUp(models)
                else -> error("No state for ${row.screen}")
            }
            if (row.condition == "A part failed") {
                models.loadingModel.state.value = loading(CatalogPart.CHANNELS to PartState.Failed(SyncProblem.NO_ANSWER))
            }
            fromSettings = row.condition == "Opened from Settings"
            // The loading screen is opened from Home, or from Settings.
            viaHome = row.screen == "loading" && !fromSettings
            models.appModel.start.value = if (fromSettings || viaHome) StartScreen.HOME else StartScreen.SETUP
            hand.compose.waitForIdle()
            if (row.screen == "setup_privacy") hand.choose("privacy")
            if (row.condition.startsWith("Fourth digit")) repeat(3) { hand.choose("key_1") }
        }

        override fun calls() = models.setupModel.calls + models.loadingModel.calls

        override fun answer(row: ActionRow) {
            val setup = models.setupModel.state
            when (row.then) {
                "Form" -> setup.value = form()
                "ChoosePin" -> setup.value = SetupState.ChoosePin(repeat = false, didNotMatch = false, message = null)
                "ChoosePin(repeat)" -> setup.value = SetupState.ChoosePin(repeat = true, didNotMatch = false, message = null)
                "ChoosePin(didNotMatch)" -> setup.value = SetupState.ChoosePin(repeat = false, didNotMatch = true, message = null)
                "Form with errors" -> setup.value = form(error = R.string.common_login_wrong)
                "Finished" -> setup.value = SetupState.Finished
                "Loading" -> models.loadingModel.state.value = loading(CatalogPart.CHANNELS to PartState.Loading(1))
                else -> error("Unknown answer ${row.then}")
            }
        }
    }

    @Test
    fun navigation() {
        checkNavigation(Device.TV, "T37") { Frame() }
    }
}
