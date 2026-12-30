package app.suprnova.tv.live

import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.semantics.getOrNull
import androidx.activity.ComponentActivity
import android.view.KeyEvent
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ComposeUiTest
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
import app.suprnova.core.screens.FakeLiveTvViewModel
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.storage.GridRow
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import app.suprnova.tv.frame.toLiveTv
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.annotation.Config
import java.util.TimeZone
import kotlin.random.Random

private val FEATURES = Feature.entries.toSet()

private fun models(frame: String) = FakeViewModels().also { models ->
    ExampleStates.frames.getValue(frame).setUp(models)
}

@Composable
private fun Screen(models: FakeViewModels, model: LiveTvViewModel = models.liveTvModel) = AppTheme {
    // The frame of the app paints the background.
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        LiveTvScreen(model, FEATURES, {}, { _, _ -> }, {}, {}, {}, {}, {})
    }
}

/** Answers as `RealLiveTvViewModel` does: it takes the channel of [focus], and names the closest channel for a new list. */
private class Answering(private val fake: FakeLiveTvViewModel) : LiveTvViewModel by fake {
    override fun focus(title: TitleId, time: Long) {
        fake.focus(title, time)
        fake.state.value = fake.state.value.copy(focused = title)
    }

    fun change(rows: List<GridRow>) {
        val old = fake.state.value
        val there = rows.map { it.channel.title }.toSet()
        val before = old.rows.map { it.channel.title }
        val at = before.indexOf(old.focused)
        val closest = if (at < 0) null else (before.drop(at) + before.take(at).reversed()).firstOrNull { it in there }
        fake.state.value = old.copy(rows = rows, focused = closest ?: rows.firstOrNull()?.channel?.title)
    }
}

private fun GridRow.numbered(number: Int, name: String = "Channel $number") =
    copy(channel = channel.copy(title = TitleId(number.toLong()), number = number, name = name), programs = emptyList())

/**
 * [runs] random histories of one list. In each, rows leave and come in a few changes, with Up and Down and only some frames
 * between them, down to one row or none. After each, the model has the channel of the row with the focus, and still has it after
 * the next keys. Without a key that is the channel that the model named for the last list.
 */
@OptIn(ExperimentalTestApi::class)
internal fun ComposeUiTest.changeTheListAtRandom(seed: Int, runs: Int) {
    val random = Random(seed)
    val models = models("02g")
    val fake = models.liveTvModel
    val model = Answering(fake)
    val row = fake.state.value.rows[0]
    val all = (1..30).map { row.numbered(it) }
    fake.state.value = fake.state.value.copy(rows = all, playing = null, focused = null)
    setContent { Screen(models, model) }
    waitForIdle()
    val press = { onRoot().performKeyInput { pressKey(if (random.nextBoolean()) Key.DirectionUp else Key.DirectionDown) } }
    fun check(where: String) {
        waitForIdle()
        val rows = fake.state.value.rows
        if (rows.isEmpty()) return
        val focused = onNode(isFocused()).fetchSemanticsNode().config[SemanticsProperties.Text].first().text
        assertEquals("seed $seed, $where", "Channel ${fake.state.value.focused?.value}", focused)
    }
    repeat(runs) { run ->
        model.change(all)
        waitForIdle()
        repeat(random.nextInt(12)) { press() }
        waitForIdle()
        mainClock.autoAdvance = false
        var keys = 0
        // The channel that the model names for the last list.
        var named = fake.state.value.focused
        repeat(1 + random.nextInt(3)) {
            val rows = fake.state.value.rows
            val focused = rows.indexOfFirst { it.channel.title == fake.state.value.focused }.coerceAtLeast(0)
            model.change(
                when (random.nextInt(6)) {
                    // A block around the focus, or above it.
                    0 -> rows.filterIndexed { at, _ -> at !in focused - random.nextInt(12)..focused + random.nextInt(3) }
                    1 -> rows.filterIndexed { at, _ -> at >= focused + random.nextInt(3) }
                    2 -> rows.filter { random.nextInt(3) > 0 }
                    3 -> rows.shuffled(random).take(random.nextInt(2)).ifEmpty { all.shuffled(random).take(random.nextInt(2)) }
                    4 -> all.filter { random.nextBoolean() }
                    else -> rows.filterIndexed { at, _ -> at != focused }
                },
            )
            named = fake.state.value.focused
            repeat(random.nextInt(4)) { mainClock.advanceTimeByFrame() }
            if (random.nextBoolean() && fake.state.value.rows.isNotEmpty()) { press(); keys++ }
            repeat(random.nextInt(3)) { mainClock.advanceTimeByFrame() }
        }
        mainClock.autoAdvance = true
        check("run $run after the changes")
        if (keys == 0 && named != null && fake.state.value.rows.isNotEmpty()) {
            assertEquals("seed $seed, run $run moved", named, fake.state.value.focused)
        }
        repeat(3) {
            if (fake.state.value.rows.isNotEmpty()) press()
            check("run $run after a key")
        }
    }
}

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

    /** Presses that come while the list still scrolls, as key events to the activity (#328). */
    @Test
    fun quickPressesOfDownGoOneRowEach() {
        for (gap in listOf(1, 2, 3, 20)) runAndroidComposeUiTest<ComponentActivity> {
            // As on a TV, where the row with the focus is scrolled towards the upper third.
            shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
            val models = models("02g")
            models.liveTvModel.state.value = many(models.liveTvModel.state.value, 200)
            setContent { Screen(models) }
            waitForIdle()
            mainClock.autoAdvance = false
            repeat(60) {
                runOnUiThread {
                    for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) {
                        checkNotNull(activity).dispatchKeyEvent(KeyEvent(action, KeyEvent.KEYCODE_DPAD_DOWN))
                    }
                }
                repeat(gap) { mainClock.advanceTimeByFrame() }
            }
            mainClock.autoAdvance = true
            waitForIdle()
            assertEquals("$gap frames", "row_61", onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.TestTag))
        }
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
        assertEquals(listOf("focus(${TitleId(21)}"), model.calls.drop(before).filter { it.startsWith("focus(") }.map { it.substringBefore(',') }.distinct())
    }

    @Test
    @Config(sdk = [26])
    fun theOwnersKeysCountAfterRowsAboveTheFocusLeftOnAndroid8() = theOwnersKeysCountAfterRowsAboveTheFocusLeft()

    @Test
    fun theOwnersKeysCountAfterRowsAboveTheFocusLeftOnAndroid15() = theOwnersKeysCountAfterRowsAboveTheFocusLeft()

    private fun theOwnersKeysCountAfterRowsAboveTheFocusLeft() = runComposeUiTest {
        val models = models("02g")
        val fake = models.liveTvModel
        val model = Answering(fake)
        val state = many(fake.state.value, 40)
        fake.state.value = state.copy(playing = TitleId(6), focused = null)
        setContent { Screen(models, model) }
        waitForIdle()
        onNode(isFocused()).assert(hasText("Channel 6"))
        model.change(state.rows.filter { it.channel.number!! > 11 })
        waitForIdle()
        onNode(isFocused()).assert(hasText("Channel 12"))
        assertEquals(TitleId(12), fake.state.value.focused)
        onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        waitForIdle()
        onNode(isFocused()).assert(hasText("Channel 13"))
        assertEquals(TitleId(13), fake.state.value.focused)
    }

    @Test
    @Config(sdk = [26])
    fun theModelHasTheFocusedChannelAfterRandomChangesOnAndroid8() = runComposeUiTest { changeTheListAtRandom(seed = 9, runs = 40) }

    @Test
    fun theModelHasTheFocusedChannelAfterRandomChangesOnAndroid15() = runComposeUiTest { changeTheListAtRandom(seed = 9, runs = 40) }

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
