package app.suprnova.tv.settings

import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.LocalSaveableStateRegistry
import androidx.compose.runtime.saveable.SaveableStateRegistry
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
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
import app.suprnova.core.common.Feature
import app.suprnova.core.common.Message
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.VaultResult
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeGateMemory
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.profiles.RealGate
import app.suprnova.core.screens.AccountForm
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.PassHolder
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.RealPinViewModel
import app.suprnova.core.screens.SettingsState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import app.suprnova.tv.frame.Screens
import app.suprnova.tv.frame.toLiveTv
import app.suprnova.tv.live.LiveTvScreen
import app.suprnova.tv.movies.MoviesScreen
import app.suprnova.tv.pin.PinPrompt
import app.suprnova.tv.player.PlayerScreen
import app.suprnova.tv.setup.LoadingScreen
import kotlinx.coroutines.flow.MutableSharedFlow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The features of this story. The panels of the player are not built yet. */
private val BUILT = Feature.entries.toSet() - Feature.PLAYER_PANELS

/** Longer than the fields are wide. */
private val LONG = "https://a-very-long-server-name-that-fills-the-whole-field.of-some-provider.example.com:8080/and/more"

private fun models(frame: String) = FakeViewModels(BUILT).also { ExampleStates.frames.getValue(frame).setUp(it) }

private fun FakeViewModels.settings(change: (SettingsState) -> SettingsState) {
    settingsModel.state.value = change(settingsModel.state.value)
}

private fun field(text: String) = Field(text, error = null, marked = false)

private fun form(addresses: Int = 1, text: String = "", checking: Boolean = false) =
    AccountForm(List(addresses) { field(text) }, field(text), field(text), checking, message = null)

@Composable
private fun Themed(content: @Composable () -> Unit) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { content() }
}

@Composable
private fun Settings(models: FakeViewModels) = Themed {
    SettingsScreen(models.settingsModel, startAtRegions = false, onLoading = {}, onBack = {})
}

@Composable
private fun Prompt(models: FakeViewModels, onCorrect: () -> Unit = {}, onCancel: () -> Unit = {}) =
    Themed { PinPrompt(models.pinModel, onCorrect, onCancel) }

@OptIn(ExperimentalTestApi::class)
class SettingsScreenTest : ScreenChecks() {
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

    @Test
    fun layoutOfTheFrames() {
        val pins = listOf(
            "09b" to "pin", "09h" to "pin", "22" to "pin", "09c" to "pin_login", "09d" to "pin_login", "09e" to "pin_login",
            "09f" to "pin_new", "09g" to "pin_repeat",
        ).map { (frame, screen) -> ScreenState(frame, screen, longNames = null) { Prompt(models(frame)) } }
        val settings = listOf("17m" to "settings_account", "17n" to "settings_form").map { (frame, screen) ->
            ScreenState(frame, screen, longNames = null) { Settings(models(frame)) }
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
            // Without the rows of frame 17q, which also holds what S45 adds.
            ScreenState("about sideways and upright", "settings_about", longNames = null, open = { choose("section_4") }) { Settings(models("17q")) },
            ScreenState("about with a path", "settings_about", longNames = null, open = { choose("section_4") }) {
                Settings(models("17q").also { it.settings { state -> state.copy(logPath = "/storage/emulated/0/Android/data/app.suprnova/files/suprnova-log.txt") } })
            },
            ScreenState("two long addresses", "settings_form", longNames = null) {
                Settings(FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form(2, LONG)) } })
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
            checkLayout(Device.TV, task = null, screens = setOf("pin", "pin_login", "pin_new", "pin_repeat", "settings_account", "settings_form"), states = pins + settings + others)
        }.exceptionOrNull() ?: return
        val faults = failure.message.orEmpty().lines().drop(1).filterNot { expected.containsMatchIn(it) }
        assertEquals("", faults.joinToString("\n"))
    }

    /** The button in the player, frames 18 and 18b. The rest of their parts have their tests with the player. */
    @Test
    fun layoutOfTheButtonInThePlayer() {
        val states = listOf("18", "18b").map { frame ->
            ScreenState(frame, "player_problem", longNames = null) {
                val models = models(frame)
                CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                    Themed { PlayerScreen(models.playerModel, models.features, { _, _ -> }, {}, {}) }
                }
            }
        }
        checkLayout(Device.TV, "S42", states = states)
    }

    /** `AppFrame` with the fakes, brought to the screen and the condition of a row. */
    private class Frame : AppUnderTest {
        val models = FakeViewModels(BUILT).also { it.appModel.start.value = StartScreen.NOTHING }
        private var row: ActionRow? = null

        /** Home leads to the loading screen as soon as it shows. */
        private var toLoading = false

        override val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
                val screens = remember {
                    val home = Screens().home
                    Screens(
                        pin = { model, correct, cancel -> PinPrompt(answering(model), correct, cancel) },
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
                // Without channels Left leads straight to the menu.
                if (row.screen != "player_problem") models.liveTvModel.state.value = ExampleStates.liveRefused
                if (row.screen == "movies") models.moviesModel.state.value = ExampleStates.moviesRefused
                models.appModel.start.value = StartScreen.HOME
                hand.compose.toLiveTv()
                when (row.screen) {
                    "live_empty" -> return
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
                hand.key("key_left")
                if (row.screen == "live_menu") return
                if (row.screen == "movies") return hand.choose("menu_movies")
                hand.choose("menu_settings")
            }
            if (row.screen == "pin") {
                if (row.condition.startsWith("Fourth digit")) repeat(3) { hand.choose("key_1") }
                return
            }
            val pinState = when (row.screen) {
                "pin_login" -> ExampleStates.frames.getValue("09c")
                "pin_new" -> ExampleStates.frames.getValue("09f")
                "pin_repeat" -> ExampleStates.frames.getValue("09g")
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
            if (row.screen == "settings_about") hand.choose("section_4")
            if (row.condition == "A load is not finished") {
                models.settings { state ->
                    val parts = mapOf(CatalogPart.CHANNELS to PartState.Failed(SyncProblem.NO_ANSWER))
                    state.copy(status = state.status!!.copy(parts = parts))
                }
            }
            if (row.screen == "settings_account") hand.choose("section_1")
            if (row.screen == "settings_form") {
                models.settings { it.copy(form = form(addresses = if (row.condition.startsWith("Two")) 2 else 1)) }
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
                "ProveOwner" -> ExampleStates.frames.getValue("09c").setUp(models)
                "ProveOwner with a message" -> ExampleStates.frames.getValue("09d").setUp(models)
                "ChooseNewPin" -> ExampleStates.frames.getValue("09f").setUp(models)
                "ChooseNewPin(repeat)" -> ExampleStates.frames.getValue("09g").setUp(models)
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
        // Rows of this story and the menu entry with the feature SETTINGS, beside the screens of the PIN prompt and Settings.
        val own = setOf("N050", "N460", "N462", "N464", "N466", "N480", "N482")
        val screens = setOf("pin", "pin_login", "pin_new", "pin_repeat", "settings_sections", "settings_account", "settings_form", "settings_about")
        // Regions and privacy (S43, S44), the rest of About (S45), and "no app can save", which has a test of its own.
        val later = setOf("N294", "N298", "N300", "N357", "N359", "N361", "N365")
        // The ways back to Home and Movies are in `HomeNavigationTest`.
        val elsewhere = setOf("N531", "N533")
        checkNavigation(Device.TV, task = null, screens = screens + setOf("loading", "live_menu", "live_empty", "movies", "player_problem"),
            only = { it.id in own || it.screen in screens && it.id !in later + elsewhere },
        ) { Frame() }
    }

    @Test
    fun everyPartOfTheFormWithLongTextsIsReachedByArrowKeys() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form(2, LONG)) } }
        setContent { Settings(models) }
        waitForIdle()
        focusIsOn("server_address_1")
        walk(
            Key.DirectionRight to "remove_address_1", Key.DirectionLeft to "server_address_1",
            Key.DirectionDown to "server_address_2", Key.DirectionRight to "remove_address_2",
            Key.DirectionLeft to "server_address_2", Key.DirectionDown to "add_address",
            Key.DirectionDown to "username", Key.DirectionDown to "password", Key.DirectionDown to "save",
            Key.DirectionRight to "cancel", Key.DirectionUp to "password", Key.DirectionUp to "username",
            Key.DirectionUp to "add_address", Key.DirectionUp to "server_address_2",
            Key.DirectionUp to "server_address_1", Key.DirectionLeft to "section_1",
            Key.DirectionRight to "server_address_1", Key.DirectionDown to "server_address_2",
            Key.DirectionDown to "add_address", Key.DirectionLeft to "section_1", Key.DirectionCenter to "server_address_1",
        )
        for (part in listOf("username", "password")) {
            walk(Key.DirectionDown to "server_address_2", Key.DirectionDown to "add_address", Key.DirectionDown to "username")
            if (part == "password") walk(Key.DirectionDown to "password")
            walk(Key.DirectionLeft to "section_1", Key.DirectionRight to "server_address_1")
        }
    }

    @Test
    fun theFocusStaysInTheFormWhileAnAddressGoesAndTheLoginIsChecked() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form(2, LONG)) } }
        setContent { Settings(models) }
        waitForIdle()
        walk(Key.DirectionRight to "remove_address_1")
        models.settings { it.copy(form = form(1, LONG)) }
        waitForIdle()
        focusIsOn("server_address")
        models.settings { it.copy(form = form(1, LONG, checking = true)) }
        waitForIdle()
        focusIsOn("save")
        onNodeWithTag("progress").assertExists()
        walk(Key.DirectionRight to "cancel")
        // Save or Cancel closes the form, and the focus stays in the section.
        models.settings { it.copy(form = null) }
        waitForIdle()
        focusIsOn("edit_account")
        walk(Key.DirectionLeft to "refresh", Key.DirectionLeft to "section_1", Key.DirectionRight to "edit_account")
    }

    @Test
    fun theSectionsAndTheButtonsOfTheAccountAreReachedByArrowKeys() = runComposeUiTest {
        val models = FakeViewModels(BUILT)
        models.settings { state ->
            val parts = mapOf(CatalogPart.CHANNELS to PartState.Failed(SyncProblem.NO_ANSWER))
            state.copy(status = state.status!!.copy(parts = parts))
        }
        setContent { Settings(models) }
        waitForIdle()
        focusIsOn("section_1")
        walk(
            Key.DirectionCenter to "edit_account", Key.DirectionLeft to "refresh", Key.DirectionDown to "loading",
            Key.DirectionUp to "refresh", Key.DirectionLeft to "section_1",
        )
        walk(Key.DirectionRight to "edit_account", Key.DirectionDown to "loading")
        // The load finishes, and the button that had the focus goes.
        models.settings { state -> state.copy(status = state.status!!.copy(parts = emptyMap())) }
        waitForIdle()
        focusIsOn("edit_account")
    }

    @Test
    fun noPasswordIsInTheSavedState() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { models -> models.settings { it.copy(form = form()) } }
        val registry = SaveableStateRegistry(emptyMap()) { true }
        setContent { CompositionLocalProvider(LocalSaveableStateRegistry provides registry) { Settings(models) } }
        input("username").performTextInput("anna")
        input("password").performTextInput("secret")
        waitForIdle()
        input("password").assert(SemanticsMatcher("six hidden letters") { it.config[SemanticsProperties.EditableText].length == 6 })
        assertFalse("secret" in registry.performSave().toString())
    }

    @Test
    fun theNumberKeysWorkAndTheWaitLeavesTheDigitsOut() = runComposeUiTest {
        val models = FakeViewModels(BUILT)
        var cancelled = 0
        var correct = 0
        setContent { Prompt(models, { correct++ }, { cancelled++ }) }
        waitForIdle()
        focusIsOn("key_1")
        for (key in listOf(Key.One, Key.Two, Key.Three, Key.Four)) press(key)
        assertEquals(listOf("enter(***)"), models.pinModel.calls)
        models.pinModel.state.value = PinState.Enter(wrong = true)
        waitForIdle()
        onNodeWithText("Wrong PIN.").assertExists()
        models.pinModel.state.value = PinState.Wait(seconds = 90)
        waitForIdle()
        onNodeWithText("Try again in 1:30.").assertExists()
        focusIsOn("key_cancel")
        for (key in listOf(Key.One, Key.Two, Key.Three, Key.Four, Key.DirectionUp)) press(key)
        focusIsOn("key_cancel")
        assertEquals(1, models.pinModel.calls.size)
        onNodeWithTag("forgot_pin").assertExists()
        models.pinModel.state.value = PinState.Unreadable
        waitForIdle()
        onNodeWithText("The stored PIN can’t be read. Restart the device. If that does not help, choose Forgot PIN.").assertExists()
        focusIsOn("key_1")
        walk(Key.DirectionDown to "key_4", Key.DirectionDown to "key_7", Key.DirectionDown to "key_cancel", Key.DirectionCenter to "key_cancel")
        assertEquals(1, cancelled)
        models.pinModel.state.value = PinState.Correct
        waitForIdle()
        assertEquals(1, correct)
    }

    /** With the real view model and the real gate. Two equal digits show a key that is lost or counted twice. */
    @Test
    fun aPinTypedWithoutAPauseCountsEachKeyOnce() = runComposeUiTest {
        val memory = FakeGateMemory().apply {
            calls.set("readPin", VaultResult.Ok("1123"))
            calls.set("failures", 0)
            calls.set("waitStarted", null)
        }
        val model = RealPinViewModel(RealGate { memory }, PassHolder(), FakeSettings(), FakeAccountStore())
        var correct = 0
        setContent { Themed { PinPrompt(model, { correct++ }, {}) } }
        waitForIdle()
        focusIsOn("key_1")
        // The first digit with OK on the pad, the rest with the number keys, and no frame is drawn between them.
        fun type(keys: List<Key>) {
            mainClock.autoAdvance = false
            onNode(isFocused()).performKeyInput { for (key in keys) { keyDown(key); keyUp(key) } }
            mainClock.autoAdvance = true
            waitForIdle()
        }
        type(listOf(Key.DirectionCenter, Key.Two, Key.Three, Key.Four))
        assertEquals(PinState.Enter(wrong = true), model.state.value)
        assertEquals(0, correct)
        type(listOf(Key.DirectionCenter, Key.One, Key.Two, Key.Three))
        assertEquals(PinState.Correct, model.state.value)
        assertEquals(1, correct)
    }

    @Test
    fun thePromptDoesNotShowWhileSettingsCloses() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { it.appModel.start.value = StartScreen.HOME }
        models.liveTvModel.state.value = ExampleStates.liveRefused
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
        toLiveTv()
        walk(Key.DirectionLeft to "menu_live_tv")
        walk(Key.DirectionDown to "menu_movies", Key.DirectionDown to "menu_settings")
        press(Key.DirectionCenter)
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

    /**
     * Back with the real keys of Android, from the button "Edit" to the list of sections and on to Home. In the second
     * round no frame is drawn between the two, as on a slow device.
     */
    @Test
    fun twoPressesOfBackLeadFromTheSectionToHomeAlsoWithoutAPause() = runAndroidComposeUiTest<ComponentActivity> {
        val models = FakeViewModels(BUILT).also { it.appModel.start.value = StartScreen.HOME }
        models.liveTvModel.state.value = ExampleStates.liveRefused
        setContent {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models, remember { Screens() }) }
        }
        fun back() = runOnUiThread {
            for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) activity!!.dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_BACK))
        }
        for (pause in listOf(true, false)) {
            toLiveTv()
            walk(Key.DirectionRight to "check_login")
            press(Key.DirectionCenter)
            models.pinModel.state.value = PinState.Correct
            models.settings { it.copy(form = form()) }
            waitForIdle()
            focusIsOn("server_address")
            models.settings { it.copy(form = null) }
            waitForIdle()
            focusIsOn("edit_account")
            models.settingsModel.calls.clear()

            mainClock.autoAdvance = pause
            back()
            if (pause) waitForIdle()
            focusIsOn("section_1")
            back()
            mainClock.autoAdvance = true
            waitForIdle()
            assertEquals("pause $pause", listOf("leave()"), models.settingsModel.calls)
            onNodeWithTag("page:home").assertExists()
            models.pinModel.state.value = PinState.Enter(wrong = false)
        }
    }

    @Test
    fun theFocusGoesToThePromptOverSettingsAndBackIntoTheForm() = runComposeUiTest {
        val models = FakeViewModels(BUILT).also { it.appModel.start.value = StartScreen.HOME }
        models.liveTvModel.state.value = ExampleStates.liveRefused
        setContent {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models, remember { Screens() }) }
        }
        toLiveTv()
        walk(Key.DirectionRight to "check_login")
        press(Key.DirectionCenter)
        models.pinModel.state.value = PinState.Correct
        models.settings { it.copy(form = form(1, LONG)) }
        waitForIdle()
        focusIsOn("server_address")
        // The pass ended while the app was hidden.
        models.pinModel.state.value = PinState.Enter(wrong = false)
        models.settings { it.copy(needsPin = true) }
        waitForIdle()
        focusIsOn("key_1")
        walk(Key.DirectionLeft to "key_1", Key.DirectionUp to "key_1")
        models.settings { it.copy(needsPin = false) }
        waitForIdle()
        onNodeWithTag("screen:pin").assertDoesNotExist()
        focusIsOn("server_address")
    }

    @Test
    fun theButtonDoesNotTakeTheFirstFocusFromRetryOrShowProgress() = runComposeUiTest {
        val loading = FakeViewModels(BUILT).also { it.loadingModel.state.value = ExampleStates.loadingRefused }
        var menus = 0
        var shown by mutableStateOf(false)
        val live = FakeViewModels(BUILT).also { it.liveTvModel.state.value = ExampleStates.liveRefused }
        setContent {
            Themed {
                if (shown) LiveTvScreen(live.liveTvModel, BUILT, {}, { _, _ -> }, {}, {}, { menus++ }, {}, {})
                else LoadingScreen(loading.loadingModel, BUILT, {}, {})
            }
        }
        waitForIdle()
        focusIsOn("retry")
        walk(Key.DirectionDown to "check_login", Key.DirectionUp to "retry")
        shown = true
        waitForIdle()
        focusIsOn("show_progress")
        walk(Key.DirectionRight to "check_login", Key.DirectionLeft to "show_progress")
        assertEquals(0, menus)
        press(Key.DirectionLeft)
        assertEquals(1, menus)
    }
}
