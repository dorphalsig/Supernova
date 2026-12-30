package app.suprnova.tv.player

import app.suprnova.tv.frame.toLiveTv
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Feature
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.StartScreen
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import app.suprnova.tv.frame.Screens
import androidx.compose.runtime.CompositionLocalProvider
import org.junit.Assert.assertEquals
import org.junit.Test

private fun models(frame: String) = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }

private fun FakeViewModels.show(player: PlayerState) {
    playerModel.state.value = playerModel.state.value.copy(player = player)
}

private val channel get() = (ExampleStates.placeholderPlayer.player as PlayerState.Playing).channel

@Composable
private fun Player(models: FakeViewModels, features: Set<Feature> = emptySet(), onBack: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        PlayerScreen(models.playerModel, features, { _, _ -> }, {}, onBack)
    }
}

@OptIn(ExperimentalTestApi::class)
class PlayerScreenTest : ScreenChecks() {
    private fun ComposeUiTest.press(key: Key) {
        onNode(isFocused()).performKeyInput { pressKey(key) }
        waitForIdle()
    }

    private fun ComposeUiTest.choose(tag: String) {
        onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }

    @Test
    fun aPictureThatCannotBePlayedIsSaidWhileTheChannelPlays() = runComposeUiTest {
        val models = models("07")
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
    fun theKeysChangeTheChannelWhileItPlaysAndShowNoText() = runComposeUiTest {
        val models = models("07")
        setContent { Player(models) }
        waitForIdle()
        onNodeWithTag("title").assertDoesNotExist()
        onNodeWithTag("progress").assertDoesNotExist()
        listOf(Key.DirectionUp, Key.DirectionDown, Key.ChannelUp, Key.ChannelDown, Key.Seven).forEach { press(it) }
        assertEquals(listOf("step(true)", "step(false)", "step(true)", "step(false)", "digit(7)"), models.playerModel.calls.toList())
    }

    @Test
    fun loadingShowsTheRingAndIdleShowsNothing() = runComposeUiTest {
        val models = models("07")
        models.show(PlayerState.Loading(channel))
        setContent { Player(models) }
        waitForIdle()
        onNodeWithTag("progress").assertExists()
        models.show(PlayerState.Idle)
        waitForIdle()
        onNodeWithTag("progress").assertDoesNotExist()
        onNodeWithTag("title").assertDoesNotExist()
    }

    @Test
    fun reconnectingOffersToStop() = runComposeUiTest {
        val models = models("08")
        setContent { Player(models) }
        waitForIdle()
        onNodeWithText("Stream interrupted").assertExists()
        onNodeWithText("Reconnecting to Arena One. This can take a moment.").assertExists()
        choose("stop_trying")
        assertEquals("stopTrying()", models.playerModel.calls.last())
    }

    @Test
    fun aStoppedChannelOffersRetryAndBack() = runComposeUiTest {
        val models = models("08b")
        var left = false
        setContent { Player(models, onBack = { left = true }) }
        waitForIdle()
        onNodeWithText("Arena One isn’t responding").assertExists()
        onNode(isFocused()).assertExists()
        press(Key.DirectionUp)
        choose("retry")
        assertEquals(listOf("retry()"), models.playerModel.calls.toList())
        choose("back")
        assertEquals(true, left)
    }

    @Test
    fun anExpiredAccountShowsNoTextWithoutTheName() = runComposeUiTest {
        val models = models("18b")
        setContent { Player(models) }
        onNodeWithTag("title").assertExists()
        onNodeWithTag("text").assertDoesNotExist()
        onNodeWithTag("browse").assertExists()
    }

    @Test
    fun aLockedProgramOffersBack() = runComposeUiTest {
        val models = models("08d")
        setContent { Player(models) }
        onNodeWithText("Locked program").assertExists()
        onNodeWithTag("back").assertExists()
    }

    @Test
    fun withThePanelsTheScreenDrawsNoProblemText() = runComposeUiTest {
        val models = models("08b")
        models.playerModel.state.value = models.playerModel.state.value.copy(
            player = PlayerState.Stopped(channel, StopCause.NoNetwork, otherListing = null),
        )
        setContent { Player(models, setOf(Feature.PLAYER_PANELS)) }
        waitForIdle()
        onNodeWithTag("title").assertDoesNotExist()
        onNodeWithTag("retry").assertDoesNotExist()
    }

    @Test
    fun theLayoutIsThatOfTheFrames() {
        val states = listOf("playing" to "player", "08" to "player_reconnecting", "08b" to "player_problem", "08c" to "player_problem",
            "08d" to "player_locked", "18" to "player_problem", "18b" to "player_problem").map { (frame, screen) ->
            ScreenState(frame, screen, longNames = null) { Player(models(if (frame == "playing") "07" else frame)) }
        }
        checkLayout(Device.TV, "T39", states = states)
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TV, "T39") { AppOnPlayer() }
    }
}

/** The whole frame on the player, so that Back leads to Live TV. */
private class AppOnPlayer : AppUnderTest {
    private val models = FakeViewModels(Feature.entries.toSet() - Feature.PLAYER_PANELS)
    private var opened = false

    override val content: @Composable () -> Unit = {
        CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
            AppFrame(
                models,
                Screens(liveTv = { _, _, events ->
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
        models.show(
            when {
                row.screen == "player_locked" -> PlayerState.Locked(channel)
                row.screen == "player" -> PlayerState.Playing(channel, ExampleStates.placeholderPlayer.stream!!.listings.first())
                row.condition.startsWith("ProviderUnreachable") -> PlayerState.Stopped(channel, StopCause.ProviderUnreachable, null)
                else -> PlayerState.Stopped(channel, StopCause.ChannelNotResponding, null)
            },
        )
        // The stand-in for Live TV opens the player.
        hand.compose.toLiveTv()
    }

    override fun calls() = models.playerModel.calls.toList()

    override fun answer(row: ActionRow) = models.show(PlayerState.Loading(channel))
}
