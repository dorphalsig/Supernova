package app.suprnova.tablet.setup

import app.suprnova.core.storage.ChannelList
import app.suprnova.tablet.frame.HomeEvents
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasProgressBarRangeInfo
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onNodeWithContentDescription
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
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.LoadingState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import app.suprnova.tablet.frame.LiveTvEvents
import app.suprnova.tablet.frame.Screens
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

@Composable
private fun Loading(models: FakeViewModels, onLiveTv: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { LoadingScreen(models.loadingModel, models.features, onLiveTv, {}) }
}

private fun pin(repeat: Boolean = false, didNotMatch: Boolean = false, message: Int? = null) =
    SetupState.ChoosePin(repeat, didNotMatch, message?.let { Message(it) })

private fun loading(vararg parts: Pair<CatalogPart, PartState>, canStart: Boolean = false, waitsForPlayback: Boolean = false) =
    LoadingState(parts.toMap(), canStart, waitsForPlayback)

private val SIDEWAYS = DpSize(1280.dp, 772.dp)
private val UPRIGHT = DpSize(800.dp, 1252.dp)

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
            "server_address_2", "No server answers at this address. Your network or its DNS may block it.",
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
    fun thePrivacyPageKeepsTheTypedTextAlsoWhenTheTabletIsTurned() = runComposeUiTest {
        val models = models(form())
        var size by mutableStateOf(SIDEWAYS)
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Setup(models) } }
        input("username").performTextInput("anna")
        // The view model keeps what was typed. The fake does not, so the test does it for it.
        models.setupModel.state.value = form(username = field("anna"))
        tapOn("privacy")
        onNodeWithTag("screen:setup_form").assertDoesNotExist()
        size = UPRIGHT
        waitForIdle()
        onNodeWithTag("screen:setup_privacy").assertExists()
        tapOn("back")
        input("username").assert(hasText("anna"))
        assertEquals(listOf("setUsername(anna)"), models.setupModel.calls)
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

    private fun ComposeUiTest.tapOn(tag: String) {
        onNodeWithTag(tag).performTouchInput { click() }
        waitForIdle()
    }

    @Test
    fun thePinIsHandedOverAfterFourDigitsAndTheMessageGoesWithTheNextOne() = runComposeUiTest {
        val models = models(pin(didNotMatch = true))
        setContent { Setup(models) }
        onNodeWithText("The two PINs differ.").assertExists()
        tapOn("key_1")
        onNodeWithText("The two PINs differ.").assertDoesNotExist()
        onNodeWithContentDescription("1 of 4 digits entered").assertExists()
        tapOn("key_2")
        tapOn("key_delete")
        onNodeWithContentDescription("1 of 4 digits entered").assertExists()
        tapOn("key_3")
        tapOn("key_4")
        assertEquals(emptyList<String>(), models.setupModel.calls)
        tapOn("key_0")
        assertEquals(listOf("enterPin(***)"), models.setupModel.calls)
        onNodeWithContentDescription("0 of 4 digits entered").assertExists()
    }

    @Test
    fun onlyTheRepeatedEntryHasABackKeyAndStartsEmpty() = runComposeUiTest {
        val models = models(pin())
        setContent { Setup(models) }
        onNodeWithText("You need it to open Settings and locked programs.").assertExists()
        onNodeWithTag("key_back").assertDoesNotExist()
        tapOn("key_1")
        models.setupModel.state.value = pin(repeat = true)
        waitForIdle()
        onNodeWithText("Enter the PIN again").assertExists()
        onNodeWithContentDescription("0 of 4 digits entered").assertExists()
        tapOn("key_back")
        assertEquals(listOf("back()"), models.setupModel.calls)
    }

    @Test
    fun aPinThatCouldNotBeSavedSaysSo() = runComposeUiTest {
        val models = models(pin(message = R.string.setup_pin_not_saved))
        setContent { Setup(models) }
        onNodeWithTag("message").assertExists()
    }

    @Test
    fun onASmallUprightScreenTheNumberPadStandsBelowTheText() = runComposeUiTest {
        val models = models(pin())
        var size by mutableStateOf(SIDEWAYS)
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Setup(models) } }
        fun box(tag: String) = onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        assert(box("key_1").left > box("digit_4").right)
        tapOn("key_1")
        size = DpSize(600.dp, 932.dp)
        waitForIdle()
        assert(box("key_1").top > box("digit_1").bottom)
        // What was typed stays when the screen changes.
        onNodeWithContentDescription("1 of 4 digits entered").assertExists()
    }

    @Test
    fun eachStateOfTheLoadingScreenShowsSidewaysAndUpright() = runComposeUiTest {
        val models = FakeViewModels()
        var size by mutableStateOf(SIDEWAYS)
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Loading(models) } }
        val texts = mapOf(
            PartState.Waiting to "Waiting", PartState.WaitingForPlayback to "Waiting until playback ends",
            PartState.Loading(0) to "Loading", PartState.Loading(12_000) to "12,000 channels so far", PartState.Done to "Done",
            PartState.Failed(SyncProblem.NO_ANSWER) to "Your provider isn’t answering",
            PartState.Failed(SyncProblem.WRONG_LOGIN) to "The provider refused this login",
            PartState.Failed(SyncProblem.EXPIRED) to "This account has expired",
            PartState.Failed(SyncProblem.TOO_MANY_REQUESTS) to "The provider accepts no more requests at the moment",
            PartState.Failed(SyncProblem.STORAGE_FULL) to "The device’s storage is full",
            PartState.Failed(SyncProblem.LOGIN_UNREADABLE) to "The stored login can’t be read. Restart the device",
            PartState.Failed(SyncProblem.NOT_A_LIST) to "This part could not be loaded",
        )
        for (screen in listOf(SIDEWAYS, UPRIGHT)) {
            size = screen
            for ((state, text) in texts) {
                models.loadingModel.calls.clear()
                models.loadingModel.state.value = loading(CatalogPart.CHANNELS to state)
                waitForIdle()
                onNodeWithText(text).assertIsDisplayed()
                // A part that the state does not hold, such as the guide without its feature, has no line.
                onNodeWithText("Guide").assertDoesNotExist()
                onNodeWithTag("start_live_tv").assertDoesNotExist()
                if (state is PartState.Failed) {
                    tapOn("retry")
                    assertEquals(listOf("retry(CHANNELS)"), models.loadingModel.calls)
                } else {
                    onNodeWithTag("retry").assertDoesNotExist()
                }
            }
        }
    }

    @Test
    fun theCountsGoUpAndTheButtonLeadsOn() = runComposeUiTest {
        val models = FakeViewModels()
        var left = 0
        setContent { Loading(models) { left++ } }
        fun show(channels: Int, canStart: Boolean, waits: Boolean = false) {
            models.loadingModel.state.value = loading(
                CatalogPart.CHANNELS to PartState.Loading(channels), CatalogPart.MOVIES to PartState.Loading(1),
                CatalogPart.SERIES to PartState.Loading(1), CatalogPart.GUIDE to PartState.Loading(1),
                canStart = canStart, waitsForPlayback = waits,
            )
            waitForIdle()
        }
        show(1, canStart = false)
        for (text in listOf("1 channel so far", "1 movie so far", "1 series so far", "1 program so far")) onNodeWithText(text).assertIsDisplayed()
        show(3_500, canStart = true)
        onNodeWithText("3,500 channels so far").assertIsDisplayed()
        onNodeWithText("Movies, series and the guide keep loading while you watch.").assertExists()
        show(3_500, canStart = true, waits = true)
        onNodeWithText("You can keep watching. The rest loads when nothing is playing.").assertExists()
        tapOn("start_live_tv")
        assertEquals(emptyList<String>(), models.loadingModel.calls)
        assertEquals(1, left)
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
        // The frame of the second entry has two digits typed.
        val pins = listOf("T13c", "T13d", "T13g").map { frame ->
            ScreenState(
                frame, ExampleStates.frames.getValue(frame).screen, longNames = null,
                open = { if (frame == "T13d") repeat(2) { choose("key_1") } },
            ) { Setup(models(frame)) }
        }
        val loading = listOf("T14", "T14b").map { frame -> ScreenState(frame, "loading", longNames = null) { Loading(models(frame)) } }
        val failed = ScreenState("failed", "loading", longNames = null) {
            val failure = PartState.Failed(SyncProblem.TOO_MANY_REQUESTS)
            val parts = CatalogPart.entries.map { it to failure }.toTypedArray()
            Loading(FakeViewModels().also { it.loadingModel.state.value = loading(*parts, canStart = true) })
        }
        checkLayout(Device.TABLET, "T48", states = frames + others + pins + loading + failed)
    }

    /** The line about privacy, its button and the page. The note about an unencrypted address still shows in T13f. */
    @Test
    fun layoutOfPrivacy() {
        val form = listOf("T13", "T13e", "T13f").map { frame ->
            ScreenState(frame, "setup_form", longNames = null) { Setup(models(frame)) }
        }
        val page = ScreenState("T13h", "setup_privacy", longNames = null, open = { choose("privacy") }) { Setup(models("T13")) }
        checkLayout(Device.TABLET, "S52", states = form + page)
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
                    addresses = List(if (row.condition == "Two or more addresses") 2 else 1) { field() },
                    checking = row.condition == "checking",
                )
                "setup_pin", "setup_pin_repeat" -> setup.value = pin(repeat = row.screen == "setup_pin_repeat")
                "setup_privacy" -> setup.value = form()
                "loading" -> ExampleStates.frames.getValue("T14").setUp(models)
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
                "ChoosePin" -> setup.value = pin()
                "ChoosePin(repeat)" -> setup.value = pin(repeat = true)
                "ChoosePin(didNotMatch)" -> setup.value = pin(didNotMatch = true)
                "Form with errors" -> setup.value = form(password = field(error = R.string.common_login_wrong))
                "Finished" -> setup.value = SetupState.Finished
                "Loading" -> models.loadingModel.state.value = loading(CatalogPart.CHANNELS to PartState.Loading(1))
                else -> error("Unknown answer ${row.then}")
            }
        }
    }

    @Test
    fun navigation() {
        checkNavigation(Device.TABLET, "T48") { Frame() }
    }

    @Test
    fun navigationOfPrivacy() {
        checkNavigation(Device.TABLET, "S52") { Frame() }
    }
}
