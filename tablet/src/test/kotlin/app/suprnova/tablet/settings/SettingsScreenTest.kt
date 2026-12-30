package app.suprnova.tablet.settings

import app.suprnova.tablet.frame.toLiveTv
import app.suprnova.core.screens.Page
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
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.test.then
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
import app.suprnova.core.common.Feature
import app.suprnova.core.common.Message
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.AccountForm
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.SettingsState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.screens.SetupState
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import app.suprnova.tablet.frame.MainNavigation
import app.suprnova.tablet.frame.Screens
import app.suprnova.tablet.live.LiveTvScreen
import app.suprnova.tablet.movies.MoviesScreen
import app.suprnova.tablet.pin.PinPrompt
import app.suprnova.tablet.player.PlayerScreen
import app.suprnova.tablet.setup.LoadingScreen
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

private val SIDEWAYS = DpSize(1280.dp, 772.dp)
private val UPRIGHT = DpSize(800.dp, 1252.dp)

/** The features of this story. The panels of the player are not built yet. */
private val BUILT = Feature.entries.toSet() - Feature.PLAYER_PANELS

private fun isIn(tag: String) = hasTestTag(tag) or hasAnyAncestor(hasTestTag(tag))

private fun models(frame: String) = FakeViewModels(BUILT).also { ExampleStates.frames.getValue(frame).setUp(it) }

private fun FakeViewModels.settings(change: (SettingsState) -> SettingsState) {
    settingsModel.state.value = change(settingsModel.state.value)
}

private fun field(text: String) = Field(text, error = null, marked = false)

private fun form(addresses: Int = 1, password: String = "") =
    AccountForm(List(addresses) { field("") }, field(""), field(password), checking = false, message = null)

@Composable
private fun Themed(content: @Composable () -> Unit) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { content() }
}

/** Settings inside the menu, as the frame of the app draws it. */
@Composable
private fun Settings(models: FakeViewModels) = Themed {
    MainNavigation(Page.SETTINGS, withSettings = true, {}, {}, {}, {}) {
        SettingsScreen(models.settingsModel, startAtRegions = false, onLoading = {}, onBack = {})
    }
}

@Composable
private fun Prompt(models: FakeViewModels, onCorrect: () -> Unit = {}, onCancel: () -> Unit = {}) =
    Themed { PinPrompt(models.pinModel, onCorrect, onCancel) }

@OptIn(ExperimentalTestApi::class)
class SettingsScreenTest : ScreenChecks() {
    private fun ComposeUiTest.input(tag: String) = onNode(hasSetTextAction() and isIn(tag))

    private fun ComposeUiTest.tapOn(tag: String) {
        onNodeWithTag(tag).performTouchInput { click() }
        waitForIdle()
    }

    @Test
    fun layoutOfTheFrames() {
        val pins = listOf(
            "T18" to "pin", "T18b" to "pin", "T18e" to "pin", "T18c" to "pin_new", "T18d" to "pin_repeat",
            "T15" to "pin_login", "T15b" to "pin_login", "T15c" to "pin_login",
        ).map { (frame, screen) -> ScreenState(frame, screen, longNames = null) { Prompt(models(frame)) } }
        val settings = listOf("T20b" to "settings_form", "P4c" to "settings_form")
            .map { (frame, screen) -> ScreenState(frame, screen, longNames = null) { Settings(models(frame)) } } +
            // Upright the sections are a list, so Account has to be chosen. Sideways it is open already.
            listOf("T20", "P4b").map { frame ->
                ScreenState(frame, "settings_account", longNames = null, open = { choose("section_1") }) { Settings(models(frame)) }
            } +
            // Without the rows of the frames, which also hold what S45 adds.
            ScreenState("about sideways and upright", "settings_about", longNames = null, open = { choose("section_4") }) { Settings(models("T20e")) } +
            ScreenState("about with a path", "settings_about", longNames = null, open = { choose("section_4") }) {
                Settings(models("T20e").also { it.settings { state -> state.copy(logPath = "/storage/emulated/0/Android/data/app.suprnova/files/suprnova-log.txt") } })
            }
        // States without a row in layout.csv: only the checks of every screen run for them.
        val others = listOf(
            ScreenState("unreadable", "pin", longNames = null) {
                Prompt(FakeViewModels(BUILT).also { it.pinModel.state.value = PinState.Unreadable })
            },
            ScreenState("login during a wait", "pin_login", longNames = null) {
                val form = PinState.ProveOwner("My provider", field(""), field(""), checking = false, waitSeconds = 90, message = null)
                Prompt(FakeViewModels(BUILT).also { it.pinModel.state.value = form })
            },
            ScreenState("login asked at the servers", "pin_login", longNames = null) {
                val form = PinState.ProveOwner("My provider", field("anna"), field("example"), checking = true, waitSeconds = null, message = null)
                Prompt(FakeViewModels(BUILT).also { it.pinModel.state.value = form })
            },
            ScreenState("PINs differ", "pin_new", longNames = null) {
                val state = PinState.ChooseNewPin(repeat = false, didNotMatch = true, message = null)
                Prompt(FakeViewModels(BUILT).also { it.pinModel.state.value = state })
            },
            ScreenState("two addresses", "settings_form", longNames = null) {
                Settings(FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form(addresses = 2)) } })
            },
            ScreenState("loading refused", "loading", longNames = null) {
                val models = FakeViewModels(BUILT).also { it.loadingModel.state.value = ExampleStates.loadingRefused }
                Themed { LoadingScreen(models.loadingModel, models.features, {}, {}) }
            },
            ScreenState("live refused", "live_empty", longNames = null) {
                val models = FakeViewModels(BUILT).also { it.liveTvModel.state.value = ExampleStates.liveRefused }
                Themed { LiveTvScreen(models.liveTvModel, models.features, {}, { _, _ -> }, {}, {}, {}, {}, {}) }
            },
            ScreenState("movies refused", "movies", longNames = null) {
                val models = FakeViewModels(BUILT).also { it.moviesModel.state.value = ExampleStates.moviesRefused }
                Themed { MoviesScreen(models.moviesModel, models.features, {}, {}, {}, {}) }
            },
        )
        val expected = Regex("`section_[23]` is missing|`section_4`")
        val failure = runCatching {
            checkLayout(Device.TABLET, task = null, screens = setOf("pin", "pin_login", "pin_new", "pin_repeat", "settings_account", "settings_form"), states = pins + settings + others)
        }.exceptionOrNull() ?: return
        val faults = failure.message.orEmpty().lines().drop(1).filterNot { expected.containsMatchIn(it) }
        assertEquals("", faults.joinToString("\n"))
    }

    /** The button in the player, frames T17 and T17b. The rest of their parts have their tests with the player. */
    @Test
    fun layoutOfTheButtonInThePlayer() {
        val states = listOf("T17", "T17b").map { frame ->
            ScreenState(frame, "player_problem", longNames = null) {
                val models = models(frame)
                CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                    Themed { PlayerScreen(models.playerModel, models.features, { _, _ -> }, {}, {}) }
                }
            }
        }
        checkLayout(Device.TABLET, "S42", states = states)
    }

    /** `AppFrame` with the fakes, brought to the screen and the condition of a row. */
    private class Frame : AppUnderTest {
        val models = FakeViewModels(BUILT).also { it.appModel.start.value = StartScreen.NOTHING }
        private var row: ActionRow? = null
        private var toLoading = false

        override val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                val screens = remember {
                    val home = Screens().home
                    Screens(
                        pin = { model, correct, cancel -> PinPrompt(answering(model), correct, cancel) },
                        // The stored catalog is not read yet, so the user opens the loading screen from Home.
                        home = { model, events ->
                            home(model, events)
                            LaunchedEffect(Unit) {
                                if (toLoading) events.onLoading()
                                toLoading = false
                            }
                        },
                    )
                }
                AppFrame(models, screens)
            }
        }

        /** The row "enter, editAccount(true)" names both calls, so the fake has to answer at once. */
        private fun answering(model: PinViewModel) = object : PinViewModel by model {
            override fun enter(digits: String) {
                model.enter(digits)
                if ("editAccount" in row!!.call) models.pinModel.state.value = PinState.Correct
            }
        }

        override fun arrange(row: ActionRow, hand: Hand) {
            this.row = row
            val fromLoading = "loading screen" in row.condition || row.screen == "loading" ||
                "Check login and address" in row.condition
            if (fromLoading) {
                models.loadingModel.state.value = ExampleStates.loadingRefused.let { refused ->
                    if (row.condition != "LOGIN_UNREADABLE") return@let refused
                    refused.copy(parts = refused.parts + (CatalogPart.CHANNELS to PartState.Failed(SyncProblem.LOGIN_UNREADABLE)))
                }
                toLoading = true
                models.appModel.start.value = StartScreen.HOME
                hand.compose.waitForIdle()
                if (row.screen == "loading") return
                hand.choose("check_login")
            } else {
                if (row.screen == "live_empty") models.liveTvModel.state.value = ExampleStates.liveRefused
                if (row.screen == "movies") models.moviesModel.state.value = ExampleStates.moviesRefused
                models.appModel.start.value = StartScreen.HOME
                if (row.condition == "Opened from Movies") {
                    hand.compose.waitForIdle()
                    hand.choose("menu_movies")
                } else if (row.condition != "Opened from Home" && row.screen != "movies") {
                    hand.compose.toLiveTv()
                }
                hand.compose.waitForIdle()
                when (row.screen) {
                    "live_empty", "live_grid" -> return
                    "movies" -> return hand.choose("menu_movies")
                    "player_problem" -> {
                        models.playerModel.state.value = ExampleStates.playerRefused.let { refused ->
                            val stopped = refused.player as PlayerState.Stopped
                            if (row.condition != "LoginUnreadable") refused
                            else refused.copy(player = stopped.copy(cause = StopCause.LoginUnreadable))
                        }
                        models.liveTvModel.playerOpens.tryEmit(Unit)
                        return
                    }
                }
                hand.choose("menu_settings")
            }
            if (row.screen == "pin") {
                if (row.condition.startsWith("Fourth digit")) repeat(3) { hand.choose("key_1") }
                return
            }
            val pinState = when (row.screen) {
                "pin_login" -> ExampleStates.frames.getValue("T15")
                "pin_new" -> ExampleStates.frames.getValue("T18c")
                "pin_repeat" -> ExampleStates.frames.getValue("T18d")
                else -> null
            }
            if (pinState != null) {
                pinState.setUp(models)
                hand.compose.waitForIdle()
                if (row.condition.startsWith("Fourth digit")) repeat(3) { hand.choose("key_1") }
                return
            }
            models.pinModel.state.value = PinState.Correct
            hand.compose.waitForIdle()
            // Upright the sections are a list, and sideways Account is open.
            if (row.screen == "settings_about") hand.choose("section_4")
            if (row.screen == "settings_account" && row.condition == "Upright") hand.choose("section_1")
            if (row.screen == "settings_form") {
                models.settings { it.copy(form = form(addresses = if (row.condition.startsWith("Two")) 2 else 1)) }
            }
            if (row.condition == "A load is not finished") {
                models.settings { state ->
                    val parts = mapOf(CatalogPart.CHANNELS to PartState.Failed(SyncProblem.NO_ANSWER))
                    state.copy(status = state.status!!.copy(parts = parts))
                }
            }
            hand.compose.waitForIdle()
        }

        private val made = mutableListOf<String>()
        private val seen = mutableMapOf<String, Int>()

        /** The calls of all fakes in the order in which they came, each with the name of its view model. */
        override fun calls(): List<String> {
            val fakes = mapOf(
                "PinViewModel" to models.pinModel.calls, "SettingsViewModel" to models.settingsModel.calls,
                "MoviesViewModel" to models.moviesModel.calls, "LiveTvViewModel" to models.liveTvModel.calls,
                "LoadingViewModel" to models.loadingModel.calls, "PlayerViewModel" to models.playerModel.calls,
            )
            for ((name, calls) in fakes) {
                made += calls.drop(seen[name] ?: 0).map { "$name.$it" }
                seen[name] = calls.size
            }
            // Opening Settings after the right PIN is the frame's part, which no row names.
            return made.filterNot { it == "SettingsViewModel.open()" }
        }

        override fun answer(row: ActionRow) {
            val pin = models.pinModel.state
            when (row.then) {
                "Correct" -> {
                    pin.value = PinState.Correct
                    // What the fake of Settings does not do by itself after `editAccount(true)`.
                    if ("editAccount" in row.call) models.settings { it.copy(form = form()) }
                }
                "Enter(wrong) or Wait" -> pin.value = PinState.Enter(wrong = true)
                "Enter" -> pin.value = PinState.Enter(wrong = false)
                "ProveOwner" -> ExampleStates.frames.getValue("T15").setUp(models)
                "ProveOwner with a message" -> ExampleStates.frames.getValue("T15b").setUp(models)
                "ChooseNewPin" -> ExampleStates.frames.getValue("T18c").setUp(models)
                "ChooseNewPin(repeat)" -> ExampleStates.frames.getValue("T18d").setUp(models)
                "ChooseNewPin(didNotMatch)" -> pin.value = PinState.ChooseNewPin(repeat = false, didNotMatch = true, message = null)
                "saveDialogOpens" -> (models.settingsModel.saveDialogOpens as MutableSharedFlow<Unit>).tryEmit(Unit)
                "form is set" -> models.settings { it.copy(form = form()) }
                "form is null" -> models.settings { it.copy(form = null) }
                "form with errors" -> models.settings { it.copy(form = form().copy(message = Message(R.string.common_login_no_network))) }
                else -> error("Unknown answer ${row.then}")
            }
        }
    }

    @Test
    fun navigation() {
        // Rows of this story and the menu entries with the feature SETTINGS, beside the screens of the PIN prompt and Settings.
        val own = setOf("N098", "N416", "N461", "N463", "N465", "N467", "N481", "N483")
        val screens = setOf("pin", "pin_login", "pin_new", "pin_repeat", "settings_sections", "settings_account", "settings_form", "settings_about")
        // Regions and privacy (S43, S44), the rest of About (S45), and "no app can save", which has a test of its own.
        val later = setOf("N295", "N299", "N301", "N358", "N360", "N362", "N366")
        checkNavigation(Device.TABLET, task = null, screens = screens + setOf("loading", "live_empty", "live_grid", "movies", "player_problem"),
            only = { it.id in own || it.screen in screens && it.id !in later },
        ) { Frame() }
    }

    @Test
    fun theWaitAllowsOnlyCancelAndAWrongPinEmptiesTheBoxes() = runComposeUiTest {
        val models = FakeViewModels(BUILT)
        var cancelled = 0
        var correct = 0
        setContent { Prompt(models, { correct++ }, { cancelled++ }) }
        repeat(4) { tapOn("key_1") }
        assertEquals(listOf("enter(***)"), models.pinModel.calls)
        onNodeWithContentDescription("0 of 4 digits entered").assertExists()
        models.pinModel.state.value = PinState.Enter(wrong = true)
        waitForIdle()
        onNodeWithText("Wrong PIN.").assertExists()
        tapOn("key_2")
        onNodeWithText("Wrong PIN.").assertDoesNotExist()
        models.pinModel.state.value = PinState.Wait(seconds = 90)
        waitForIdle()
        onNodeWithText("Try again in 1:30.").assertExists()
        onNodeWithTag("key_1").assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.Disabled))
        onNodeWithTag("forgot_pin").assertExists()
        models.pinModel.state.value = PinState.Unreadable
        waitForIdle()
        onNodeWithText("The stored PIN can’t be read. Restart the device. If that does not help, choose Forgot PIN.").assertExists()
        tapOn("key_cancel")
        assertEquals(1, cancelled)
        models.pinModel.state.value = PinState.Correct
        waitForIdle()
        assertEquals(1, correct)
    }

    @Test
    fun turningTheTabletKeepsTheTypedTextAndNoPasswordIsSaved() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form()) } }
        var size by mutableStateOf(SIDEWAYS)
        val registry = SaveableStateRegistry(emptyMap()) { true }
        setContent {
            CompositionLocalProvider(LocalSaveableStateRegistry provides registry) {
                DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Settings(models) }
            }
        }
        input("username").performTextInput("anna")
        input("password").performTextInput("secret")
        size = UPRIGHT
        waitForIdle()
        input("username").assert(hasText("anna"))
        // Six dots, so all six letters are still there.
        input("password").assert(SemanticsMatcher("six hidden letters") { it.config[SemanticsProperties.EditableText].length == 6 })
        assertFalse("secret" in registry.performSave().toString())
    }

    @Test
    fun theWholeFieldStaysAboveTheKeyboard() = runComposeUiTest {
        val fields = listOf("server_address_1", "server_address_2", "username", "password")
        val models = FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form(addresses = 2)) } }
        var size by mutableStateOf(SIDEWAYS)
        var keyboard by mutableFloatStateOf(0f)
        var window = 0
        setContent {
            window = LocalWindowInfo.current.containerSize.height
            val insets = WindowInsetsCompat.Builder()
                .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, (keyboard * window).toInt())).build()
            DeviceConfigurationOverride(
                DeviceConfigurationOverride.WindowInsets(insets) then DeviceConfigurationOverride.WindowSize(size),
            ) { Settings(models) }
        }
        fun open(share: Float, frames: Int) {
            for (frame in 1..frames) {
                keyboard = share * frame / frames
                mainClock.advanceTimeByFrame()
            }
            waitForIdle()
        }
        val covered = mutableListOf<String>()
        fun check(tag: String, how: String) {
            input(tag).assertIsFocused()
            val node = input(tag).fetchSemanticsNode()
            val top = node.positionInRoot.y
            val bottom = top + node.size.height
            val limit = window * (1 - keyboard)
            if (top < 0 || bottom > limit + 1) covered += "$tag, $size, $how: $top to $bottom, keyboard from $limit"
        }
        for ((screen, share) in listOf(SIDEWAYS to 0.56f, UPRIGHT to 0.35f, UPRIGHT to 0.65f)) {
            size = screen
            for (frames in listOf(1, 15)) {
                for (tag in fields) {
                    open(0f, frames = 1)
                    input(tag).performScrollTo().performTouchInput { click() }
                    open(share, frames)
                    check(tag, "opened in $frames frames")
                }
            }
            open(0f, frames = 1)
            input(fields.first()).performScrollTo().performTouchInput { click() }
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
    fun thePromptDoesNotShowWhileSettingsCloses() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { it.appModel.start.value = StartScreen.HOME }
        var back: () -> Unit = {}
        setContent {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                val screens = remember {
                    Screens(
                        pin = { model, correct, cancel -> PinPrompt(model, correct, cancel) },
                        settings = { _, _, _, leave -> back = leave },
                    )
                }
                AppFrame(models, screens)
            }
        }
        tapOn("menu_settings")
        models.pinModel.state.value = PinState.Correct
        waitForIdle()
        models.settings { it.copy(needsPin = false) }
        waitForIdle()
        models.pinModel.calls.clear()
        // The real view model asks for the PIN as soon as it has closed the pass.
        mainClock.autoAdvance = false
        runOnUiThread { models.settings { it.copy(needsPin = true) }; back() }
        repeat(10) {
            mainClock.advanceTimeByFrame()
            onNodeWithTag("screen:pin").assertDoesNotExist()
        }
        assertEquals(emptyList<String>(), models.pinModel.calls)
    }
}
