package app.suprnova.tv.live

import app.suprnova.tv.frame.toLiveTv
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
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
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.storage.GridRow
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config

private val FEATURES = Feature.entries.toSet()

private fun models(frame: String) = FakeViewModels().also { models ->
    ExampleStates.frames.getValue(frame).setUp(models)
}

@Composable
private fun Screen(models: FakeViewModels) = AppTheme {
    // The frame of the app paints the background.
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        LiveTvScreen(models.liveTvModel, FEATURES, {}, { _, _ -> }, {}, {}, {}, {}, {})
    }
}

private fun GridRow.numbered(number: Int, name: String = "Channel $number") =
    copy(channel = channel.copy(title = TitleId(number.toLong()), number = number, name = name), programs = emptyList())

@OptIn(ExperimentalTestApi::class)
class LiveTvScreenTest : ScreenChecks() {
    private fun many(state: LiveTvState, count: Int) = state.copy(rows = (1..count).map { state.rows[0].numbered(it) }, playing = null)

    @Test
    fun movesThroughFiveHundredRowsAndOpensAChannel() = runComposeUiTest {
        val models = models("02g")
        val model = models.liveTvModel
        model.state.value = many(model.state.value, 500)
        setContent { Screen(models) }
        waitForIdle()
        repeat(499) { onRoot().performKeyInput { pressKey(Key.DirectionDown) } }
        waitForIdle()
        onNode(isFocused()).assert(hasTestTag("row_500"))
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionCenter) }
        waitForIdle()
        assertEquals("watch(${TitleId(500)}, null)", model.calls.last { it.startsWith("watch") })
        // More rows are asked for near the end, and not while ten or more are ahead.
        assertEquals(10, model.calls.count { it.startsWith("showMore(true") })
    }

    @Test
    @Config(sdk = [26])
    fun theFocusStartsOnThePlayingChannelAndStaysAtItsPlaceOnAndroid8() = theFocusStartsOnThePlayingChannelAndStaysAtItsPlace()

    @Test
    fun theFocusStartsOnThePlayingChannelAndStaysAtItsPlaceOnAndroid15() = theFocusStartsOnThePlayingChannelAndStaysAtItsPlace()

    private fun theFocusStartsOnThePlayingChannelAndStaysAtItsPlace() = runComposeUiTest {
        val models = models("02g")
        val model = models.liveTvModel
        val state = many(model.state.value, 40)
        model.state.value = state.copy(playing = TitleId(20))
        setContent { Screen(models) }
        waitForIdle()
        onNode(isFocused()).assert(hasText("Channel 20"))
        val before = model.calls.size
        model.state.value = state.copy(rows = state.rows.filter { it.channel.number != 20 }, playing = TitleId(20))
        waitForIdle()
        onNode(isFocused()).assert(hasText("Channel 21"))
        // The model hears of no other row, also not of one that the system gave the focus to.
        assertEquals(listOf("focus(${TitleId(21)}"), model.calls.drop(before).filter { it.startsWith("focus(") }.map { it.substringBefore(',') })
    }

    @Test
    fun eachNumberKeyCallsDigit() = runComposeUiTest {
        val models = models("02g")
        setContent { Screen(models) }
        waitForIdle()
        listOf(Key.Zero, Key.Seven, Key.NumPad9).forEach { key -> onNode(isFocused()).performKeyInput { pressKey(key) } }
        waitForIdle()
        assertEquals(listOf("digit(0)", "digit(7)", "digit(9)"), models.liveTvModel.calls.filter { it.startsWith("digit") })
    }

    @Test
    fun aProviderWithoutChannelsHasNoButton() = runComposeUiTest {
        val models = models("02r")
        models.liveTvModel.state.value = models.liveTvModel.state.value.copy(status = ScreenStatus.EMPTY)
        setContent { Screen(models) }
        onNodeWithText("Your provider sent no channels").assertExists()
        onNodeWithText("Show progress").assertDoesNotExist()
    }

    @Test
    fun layoutOfTheFrames() {
        fun state(frame: String, screen: String, longNames: Boolean) = ScreenState(
            frame, screen, content = { Screen(models(frame)) },
            longNames = if (!longNames) null else ({
                val models = models(frame)
                val shown = models.liveTvModel.state.value
                models.liveTvModel.state.value = shown.copy(
                    rows = shown.rows.map { row ->
                        row.copy(channel = row.channel.copy(name = LONG_NAME), programs = row.programs.map { it.copy(name = LONG_NAME) })
                    },
                )
                Screen(models)
            }),
        )
        val zone = TimeZone.getDefault()
        // The times of the frames are those of Berlin.
        TimeZone.setDefault(TimeZone.getTimeZone("Europe/Berlin"))
        try {
            checkLayout(Device.TV, "T38", states = listOf(state("02g", "live_list", true), state("02r", "live_empty", false)))
        } finally {
            TimeZone.setDefault(zone)
        }
    }

    @Test
    fun navigation() {
        checkNavigation(Device.TV, "T38") {
            val models = FakeViewModels()
            object : AppUnderTest {
                override val content: @Composable () -> Unit = { CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) } }

                override fun arrange(row: ActionRow, hand: Hand) {
                    ExampleStates.frames.getValue(if (row.screen == "live_empty") "02r" else "02g").setUp(models)
                    hand.compose.toLiveTv()
                }

                override fun calls() = models.liveTvModel.calls + models.playerModel.calls

                override fun answer(row: ActionRow) {
                    models.liveTvModel.playerOpens.tryEmit(Unit)
                }
            }
        }
    }
}
