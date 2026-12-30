package app.suprnova.tablet.player

import app.suprnova.tablet.frame.toLiveTv
import android.app.Activity
import android.view.View
import android.view.WindowInsets
import androidx.activity.compose.LocalActivity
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.LONG_NAME
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Feature
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.screens.FakePlayerViewModel
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import app.suprnova.tablet.frame.Screens
import org.junit.Assert.assertEquals
import org.junit.Test

private fun models(frame: String) = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }

private fun FakeViewModels.show(player: PlayerState) {
    playerModel.state.value = playerModel.state.value.copy(player = player)
}

private fun FakeViewModels.controls(visible: Boolean) {
    playerModel.state.value = playerModel.state.value.copy(infoVisible = visible)
}

private fun FakeViewModels.hint(shown: Boolean) {
    playerModel.state.value = playerModel.state.value.copy(showHint = shown)
}

private fun withLongName(player: PlayerState): PlayerState {
    val named = channel.copy(card = channel.card.copy(name = LONG_NAME))
    return when (player) {
        is PlayerState.Loading -> player.copy(channel = named)
        is PlayerState.Playing -> player.copy(channel = named)
        is PlayerState.Stopped -> player.copy(channel = named)
        is PlayerState.Locked -> player.copy(channel = named)
        is PlayerState.Reconnecting -> player.copy(channel = named)
        PlayerState.Idle -> player
    }
}

private val channel get() = (ExampleStates.placeholderPlayer.player as PlayerState.Playing).channel
private val listing get() = ExampleStates.placeholderPlayer.stream!!.listings.first()

@Composable
private fun Player(models: FakeViewModels, features: Set<Feature> = emptySet(), onBack: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        PlayerScreen(models.playerModel, features, { _, _ -> }, {}, onBack)
    }
}

/** The buttons that the table of causes in the build spec gives each cause, without another listing. */
private val BUTTONS = listOf(
    StopCause.ChannelNotResponding to listOf("retry", "back"),
    StopCause.UserStopped to listOf("retry", "back"),
    StopCause.AllConnectionsInUse(2) to listOf("retry", "back"),
    StopCause.ProviderUnreachable to listOf("retry", "browse"),
    StopCause.NoNetwork to listOf("retry", "back"),
    StopCause.LoginRefused to listOf("retry", "back"),
    StopCause.AccountExpired(1_795_000_000L) to listOf("retry", "browse"),
    StopCause.AccountExpired(null) to listOf("retry", "browse"),
    StopCause.FormatNotSupported to listOf("back"),
    StopCause.ChannelGone to listOf("back"),
    StopCause.LoginUnreadable to listOf("retry", "back"),
)

@OptIn(ExperimentalTestApi::class)
class PlayerScreenTest : ScreenChecks() {
    private fun ComposeUiTest.choose(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun aPictureThatCannotBePlayedIsSaidWhileTheChannelPlays() = runComposeUiTest {
        val models = models("T5")
        models.show(PlayerState.Playing(channel, ExampleStates.placeholderPlayer.stream!!.listings.first()))
        setContent { Player(models) }
        val text = "This device can’t show the picture of this channel."
        onNodeWithText(text).assertDoesNotExist()
        val shown = models.playerModel.state.value
        models.playerModel.state.value = shown.copy(stream = ExampleStates.placeholderPlayer.stream!!.copy(pictureNotSupported = true), infoVisible = false)
        waitForIdle()
        onNodeWithText(text).assertExists()
        models.show(PlayerState.Loading(channel))
        waitForIdle()
        onNodeWithText(text).assertDoesNotExist()
    }

    @Test
    fun aSwipeUpOrDownChangesTheChannel() = runComposeUiTest {
        val models = models("T5")
        setContent { Player(models) }
        onNodeWithTag("screen:player").performTouchInput { swipeUp() }
        onNodeWithTag("screen:player").performTouchInput { swipeDown() }
        // A sideways swipe and a tiny movement do nothing.
        onNodeWithTag("screen:player").performTouchInput { swipeLeft() }
        onNodeWithTag("screen:player").performTouchInput { swipeUp(startY = centerY, endY = centerY - 40f) }
        waitForIdle()
        assertEquals(listOf("step(true)", "step(false)"), models.playerModel.calls.toList())
    }

    @Test
    fun aSwipeAlsoLeavesAChannelThatDoesNotAnswer() = runComposeUiTest {
        val models = models("T16b")
        setContent { Player(models) }
        onNodeWithTag("screen:player").performTouchInput { swipeUp() }
        waitForIdle()
        assertEquals(listOf("step(true)"), models.playerModel.calls.toList())
    }

    @Test
    fun theSystemBarsShowTogetherWithTheControls() = runComposeUiTest {
        val models = models("T5")
        var activity: Activity? = null
        var shown by mutableStateOf(true)
        val app = object : LifecycleOwner {
            override val lifecycle = LifecycleRegistry.createUnsafe(this)
        }
        app.lifecycle.currentState = Lifecycle.State.RESUMED
        setContent {
            activity = LocalActivity.current
            CompositionLocalProvider(LocalLifecycleOwner provides app) { if (shown) Player(models) }
        }
        waitForIdle()
        fun visible() = checkNotNull(activity).window.decorView.rootWindowInsets.let {
            listOf(it.isVisible(WindowInsets.Type.statusBars()), it.isVisible(WindowInsets.Type.navigationBars()))
        }
        assertEquals(listOf(true, true), visible())
        models.controls(false)
        waitForIdle()
        assertEquals(listOf(false, false), visible())

        // The app is left and comes back.
        runOnUiThread { app.lifecycle.currentState = Lifecycle.State.CREATED }
        waitForIdle()
        assertEquals(listOf(true, true), visible())
        runOnUiThread { app.lifecycle.currentState = Lifecycle.State.RESUMED }
        waitForIdle()
        assertEquals(listOf(false, false), visible())

        models.controls(true)
        waitForIdle()
        assertEquals(listOf(true, true), visible())
        models.controls(false)
        waitForIdle()

        shown = false
        waitForIdle()
        assertEquals(listOf(true, true), visible())
    }

    @Test
    fun aSwipeFromAnEdgeOnlyShowsTheBars() = runComposeUiTest {
        val models = models("T5")
        var view: View? = null
        setContent {
            view = LocalView.current
            Player(models)
        }
        waitForIdle()
        // Robolectric reports no size for the bars, so the test hands the screen the insets of a tablet.
        val bars = WindowInsetsCompat.Type.systemBars()
        runOnUiThread {
            val insets = WindowInsetsCompat.Builder().setInsetsIgnoringVisibility(bars, Insets.of(0, 48, 0, 96)).build()
            ViewCompat.dispatchApplyWindowInsets(checkNotNull(view), insets)
        }
        waitForIdle()
        onNodeWithTag("screen:player").performTouchInput { swipeDown(startY = 1f) }
        onNodeWithTag("screen:player").performTouchInput { swipeUp(startY = height - 1f) }
        onNodeWithTag("screen:player").performTouchInput { click(Offset(centerX, 1f)) }
        onNodeWithTag("screen:player").performTouchInput { click(Offset(centerX, height - 1f)) }
        waitForIdle()
        assertEquals(emptyList<String>(), models.playerModel.calls.toList())
    }

    @Test
    fun onlyALoadingChannelHasTheRing() = runComposeUiTest {
        val models = models("T5")
        models.show(PlayerState.Loading(channel))
        setContent { Player(models) }
        onNodeWithTag("progress").assertExists()
        onNodeWithTag("text").assertDoesNotExist()
        for (state in listOf(PlayerState.Playing(channel, listing), PlayerState.Idle)) {
            models.show(state)
            waitForIdle()
            onNodeWithTag("progress").assertDoesNotExist()
            onNodeWithTag("text").assertDoesNotExist()
        }
    }

    @Test
    fun theControlsShowUnlessAPlayingChannelHidesThem() = runComposeUiTest {
        val models = models("T5")
        setContent { Player(models) }
        onNodeWithTag("back").assertContentDescriptionEquals("Back")
        onNodeWithTag("channel_up").assertContentDescriptionEquals("Channel up")
        onNodeWithTag("channel_down").assertContentDescriptionEquals("Channel down")
        onNodeWithText("Arena One").assertExists()
        models.controls(false)
        for (tag in listOf("back", "logo", "title", "channel_up", "channel_down", "arrow")) onNodeWithTag(tag).assertDoesNotExist()
        // The model keeps infoVisible false in these states.
        for (state in listOf(PlayerState.Loading(channel), PlayerState.Idle)) {
            models.show(state)
            waitForIdle()
            onNodeWithTag("back").assertExists()
            onNodeWithTag("channel_up").assertExists()
        }
    }

    @Test
    fun aTapOnThePictureTouchesAndAButtonDoesNot() = runComposeUiTest {
        val models = models("T5")
        var left = 0
        setContent { Player(models, onBack = { left++ }) }
        choose("channel_up")
        choose("channel_down")
        choose("back")
        assertEquals(listOf("step(true)", "step(false)"), models.playerModel.calls.toList())
        assertEquals(1, left)

        models.playerModel.calls.clear()
        onNodeWithTag("screen:player").performTouchInput { click() }
        models.controls(false)
        onNodeWithTag("screen:player").performTouchInput { click() }
        waitForIdle()
        assertEquals(listOf("touch()", "touch()"), models.playerModel.calls.toList())
    }

    @Test
    fun aSwipeThatBeginsOnAButtonStaysASwipe() = runComposeUiTest {
        val models = models("T5")
        setContent { Player(models) }
        onNodeWithTag("channel_down").performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f) }
        onNodeWithTag("channel_up").performTouchInput { swipeDown(startY = centerY, endY = centerY + 300f) }
        waitForIdle()
        assertEquals(listOf("step(true)", "step(false)"), models.playerModel.calls.toList())
    }

    @Test
    fun theHintShowsOverALoadingAndAPlayingChannelAlsoWithoutControls() = runComposeUiTest {
        val models = models("T5")
        var left = 0
        setContent { Player(models, onBack = { left++ }) }
        onNodeWithTag("hint").assertDoesNotExist()

        models.hint(true)
        for (state in listOf(PlayerState.Loading(channel), PlayerState.Playing(channel, listing))) {
            models.show(state)
            for (visible in listOf(true, false)) {
                models.controls(visible)
                waitForIdle()
                onNodeWithText("Tap for controls. Swipe up or down to change channel.").assertExists()
            }
        }
        // It takes no touch: a tap on it is a tap on the picture, and a swipe over it stays a swipe.
        onNodeWithTag("hint").performTouchInput { click() }
        onNodeWithTag("hint").performTouchInput { swipeUp(startY = centerY, endY = centerY - 300f) }
        waitForIdle()
        assertEquals(listOf("touch()", "step(true)"), models.playerModel.calls.toList())

        // The arrow is neither, so it leaves the hint as it is.
        models.controls(true)
        models.playerModel.calls.clear()
        choose("back")
        assertEquals(1, left)
        assertEquals(emptyList<String>(), models.playerModel.calls.toList())

        for (state in listOf(
            PlayerState.Stopped(channel, StopCause.NoNetwork, otherListing = null),
            PlayerState.Reconnecting(channel, attempt = 1),
            PlayerState.Locked(channel),
        )) {
            models.show(state)
            waitForIdle()
            onNodeWithTag("hint").assertDoesNotExist()
        }
    }

    @Test
    fun theArrowLeadsOutOfEveryProblem() = runComposeUiTest {
        val models = models("T16b")
        var left = 0
        setContent { Player(models, onBack = { left++ }) }
        val states = BUTTONS.map { (cause, _) -> PlayerState.Stopped(channel.takeUnless { cause == StopCause.ChannelGone }, cause, null) } +
            PlayerState.Reconnecting(channel, attempt = 1) + PlayerState.Locked(channel)
        for (state in states) {
            models.show(state)
            waitForIdle()
            left = 0
            choose("arrow")
            assertEquals(state.toString(), 1, left)
            onNodeWithTag("channel_up").assertDoesNotExist()
        }
        assertEquals(emptyList<String>(), models.playerModel.calls.toList())
    }

    @Test
    fun theControlsStayWhereTheyAreWhenTheBarsComeAndGo() = runComposeUiTest {
        val models = models("T5")
        var view: View? = null
        setContent {
            view = LocalView.current
            Player(models)
        }
        waitForIdle()
        val bars = WindowInsetsCompat.Type.systemBars()
        fun places(visible: Boolean): List<Any> {
            runOnUiThread {
                val full = Insets.of(0, 48, 0, 96)
                val insets = WindowInsetsCompat.Builder().setInsetsIgnoringVisibility(bars, full)
                    .setInsets(bars, if (visible) full else Insets.NONE).setVisible(bars, visible).build()
                ViewCompat.dispatchApplyWindowInsets(checkNotNull(view), insets)
            }
            waitForIdle()
            return listOf("back", "title", "channel_up", "channel_down", "picture").map { onNodeWithTag(it).getBoundsInRoot() }
        }
        val shown = places(visible = true)
        assertEquals(shown, places(visible = false))
        // Below the bar: 48 px are 24 dp here, and the arrow has 4 dp of its own.
        assertEquals(28f, onNodeWithTag("back").getBoundsInRoot().top.value, 1f)
    }

    @Test
    fun reconnectingOffersToStop() = runComposeUiTest {
        val models = models("T16")
        setContent { Player(models) }
        onNodeWithText("Stream interrupted").assertExists()
        onNodeWithText("Reconnecting to Arena One. This can take a moment.").assertExists()
        choose("stop_trying")
        assertEquals("stopTrying()", models.playerModel.calls.last())
    }

    @Test
    fun aLockedProgramOffersOnlyBack() = runComposeUiTest {
        var left = false
        setContent { Player(models("T16d"), onBack = { left = true }) }
        onNodeWithText("Locked program").assertExists()
        onNodeWithTag("retry").assertDoesNotExist()
        choose("back")
        assertEquals(true, left)
    }

    @Test
    fun eachCauseShowsItsTitleAndButtons() = runComposeUiTest {
        val models = models("T16b")
        var left = 0
        setContent { Player(models, onBack = { left++ }) }
        for ((cause, buttons) in BUTTONS) {
            models.show(PlayerState.Stopped(channel.takeUnless { cause == StopCause.ChannelGone }, cause, otherListing = null))
            waitForIdle()
            onNodeWithTag("title").assertExists()
            for (tag in listOf("retry", "back", "browse", "other_listing", "stop_trying")) {
                if (tag in buttons) onNodeWithTag(tag).assertExists() else onNodeWithTag(tag).assertDoesNotExist()
            }
            models.playerModel.calls.clear()
            left = 0
            buttons.forEach { choose(it) }
            assertEquals(cause.toString(), if ("retry" in buttons) listOf("retry()") else emptyList(), models.playerModel.calls.toList())
            assertEquals(cause.toString(), buttons.count { it != "retry" }, left)
        }
    }

    @Test
    fun anExpiredAccountSaysWhenItEndedWithoutItsName() = runComposeUiTest {
        setContent { Player(models("T17b")) }
        onNodeWithText("Your account ended on", substring = true).assertExists()
    }

    @Test
    fun anotherListingIsOfferedWithItsQuality() = runComposeUiTest {
        val models = models("T16b")
        setContent { Player(models) }
        onNodeWithText("Try the HD version").assertExists()
        choose("other_listing")
        assertEquals("otherListing()", models.playerModel.calls.last())
    }

    @Test
    fun withThePanelsTheScreenDrawsNoProblemText() = runComposeUiTest {
        val models = models("T16b")
        setContent { Player(models, setOf(Feature.PLAYER_PANELS)) }
        for (state in listOf(
            PlayerState.Stopped(channel, StopCause.NoNetwork, otherListing = null),
            PlayerState.Reconnecting(channel, attempt = 1),
            PlayerState.Locked(channel),
        )) {
            models.show(state)
            waitForIdle()
            onNodeWithTag("title").assertDoesNotExist()
            onNodeWithTag("text").assertDoesNotExist()
        }
    }

    @Test
    fun theLayoutIsThatOfTheFrames() {
        val frames = listOf(
            "T16" to "player_reconnecting", "T16b" to "player_problem", "T16c" to "player_problem", "T16d" to "player_locked",
            "T17" to "player_problem", "T17b" to "player_problem",
        )
        val states = frames.map { (frame, screen) ->
            val long = @Composable {
                val models = models(frame)
                models.show(withLongName(models.playerModel.state.value.player))
                Player(models)
            }
            ScreenState(frame, screen, long) { Player(models(frame)) }
        }
        checkLayout(Device.TABLET, "T50", states = states)
    }

    @Test
    fun theControlsLieAsInTheFrames() {
        val frames = listOf(
            "T5b" to "player_info", "T5c" to "player_info", "T16" to "player_reconnecting", "T16b" to "player_problem",
            "T16c" to "player_problem", "T16d" to "player_locked", "T17" to "player_problem", "T17b" to "player_problem",
        )
        val states = frames.map { (frame, screen) ->
            val long = @Composable {
                val models = models(frame)
                models.show(withLongName(models.playerModel.state.value.player))
                Player(models)
            }
            ScreenState(frame, screen, long) { Player(models(frame)) }
        }
        checkLayout(Device.TABLET, "S53", states = states)
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TABLET, "T50") { AppOnPlayer() }
        checkNavigation(Device.TABLET, "S53") { AppOnPlayer() }
    }
}

/** The whole frame on the player, so that Back leads to Live TV. */
private class AppOnPlayer : AppUnderTest {
    private val models = FakeViewModels(emptySet())
    private var opened = false

    override val content: @Composable () -> Unit = {
        CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
            AppFrame(
                models,
                Screens(player = { _, features, schedule, check, back ->
                    PlayerScreen(remember { Touched(models.playerModel) }, features, schedule, check, back)
                }, liveTv = { _, _, events ->
                    // Only the first time, so that Back ends on Live TV.
                    LaunchedEffect(Unit) {
                        if (!opened) events.onFullScreen()
                        opened = true
                    }
                }),
            )
        }
    }

    override fun arrange(row: ActionRow, hand: Hand) {
        // The stand-in for Live TV opens the player.
        hand.compose.toLiveTv()
        models.controls(row.screen != "player")
        models.show(
            when {
                row.screen == "player_locked" -> PlayerState.Locked(channel)
                row.screen == "player_reconnecting" -> PlayerState.Reconnecting(channel, attempt = 1)
                row.screen == "player" || row.screen == "player_info" -> PlayerState.Playing(channel, listing)
                row.condition.startsWith("ProviderUnreachable") -> PlayerState.Stopped(channel, StopCause.ProviderUnreachable, null)
                else -> PlayerState.Stopped(channel, StopCause.ChannelNotResponding, null)
            },
        )
    }

    override fun calls() = models.playerModel.calls.toList()

    override fun answer(row: ActionRow) {
        if (row.then == "infoVisible") return models.controls(true)
        // What a retry ends in: the channel plays and the controls are hidden. While it loads they would still show.
        models.controls(false)
        models.show(PlayerState.Playing(channel, listing))
    }
}

/** As the real model, a touch shows or hides the controls. */
private class Touched(private val fake: FakePlayerViewModel) : PlayerViewModel by fake {
    override fun touch() {
        fake.touch()
        fake.state.value = fake.state.value.copy(infoVisible = !fake.state.value.infoVisible)
    }
}
