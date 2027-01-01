package app.suprnova.tablet.live

import app.suprnova.tablet.frame.toLiveTv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.tablet.frame.AppFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val SIDEWAYS = DpSize(1280.dp, 772.dp)
private val UPRIGHT = DpSize(800.dp, 1252.dp)

/** [count] channels, numbered from 1, built from the first row of the example. */
private fun channels(count: Int): LiveTvState {
    val example = ExampleStates.placeholderLiveTv
    val first = example.rows.first()
    val rows = (1..count).map { first.copy(channel = first.channel.copy(title = TitleId(it.toLong()), number = it, name = "Channel $it")) }
    return example.copy(rows = rows, playing = null, focused = null)
}

private fun models(state: LiveTvState, features: Set<Feature> = emptySet()) =
    FakeViewModels(features).also { it.liveTvModel.state.value = state }

private fun models(frame: String, features: Set<Feature>) = FakeViewModels(features).also { ExampleStates.frames.getValue(frame).setUp(it) }

/** The whole frame, which draws the rail or the bar around Live TV. */
@Composable
private fun Frame(models: FakeViewModels) {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class LiveTvScreenTest : ScreenChecks() {
    private fun ComposeUiTest.watches(models: FakeViewModels) = models.liveTvModel.calls.filter { it.startsWith("watch(") }

    private fun scrollsThroughAndOpens(size: DpSize) = runComposeUiTest {
        val models = models(channels(500))
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Frame(models) } }
        toLiveTv()
        waitForIdle()
        for (index in 0 until 500 step 50) onNodeWithTag("list:channels").performScrollToIndex(index)
        onNodeWithTag("list:channels").performScrollToIndex(499)
        onNodeWithText("Channel 500").performClick()
        waitForIdle()
        assertEquals(listOf("watch(TitleId(value=500), null)"), watches(models))
        // The end of the list was reached, so the next page was asked for.
        assertTrue("showMore(true)" in models.liveTvModel.calls)
    }

    @Test
    fun fiveHundredRowsScrollAndOpenSideways() = scrollsThroughAndOpens(SIDEWAYS)

    @Test
    fun fiveHundredRowsScrollAndOpenUpright() = scrollsThroughAndOpens(UPRIGHT)

    @Test
    fun scrollingAcrossChannelInitialsShowsAndUpdatesTheLetterBubble() = runComposeUiTest {
        val state = channels(120)
        val rows = state.rows.mapIndexed { index, row ->
            row.copy(channel = row.channel.copy(name = if (index < 30) "Alpha $index" else "Beta $index"))
        }
        val models = models(state.copy(rows = rows))
        setContent { Frame(models) }
        toLiveTv()
        waitForIdle()

        onNodeWithTag("list:channels").performScrollToIndex(40)
        onNodeWithTag("letter_bubble").assertIsDisplayed()
        onNodeWithText("B").assertExists()

        onNodeWithTag("list:channels").performScrollToIndex(10)
        onNodeWithText("A").assertExists()
    }

    private fun lastRowEndsAboveTheSmallPicture(size: DpSize) = runComposeUiTest {
        // With the panels and a channel that plays, the frame draws the small picture.
        val models = models(channels(60).copy(playing = TitleId(1)), setOf(Feature.PLAYER_PANELS))
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Frame(models) } }
        toLiveTv()
        waitForIdle()
        onNodeWithTag("list:channels").performScrollToIndex(59)
        waitForIdle()
        val row = onNodeWithTag("row_60").getBoundsInRoot()
        val picture = onNodeWithTag("fake_video").getBoundsInRoot()
        assertTrue("the row ends at ${row.bottom}, the picture begins at ${picture.top}", row.bottom <= picture.top)
    }

    @Test
    fun theLastRowCanBeScrolledAboveTheSmallPictureSideways() = lastRowEndsAboveTheSmallPicture(SIDEWAYS)

    @Test
    fun theLastRowCanBeScrolledAboveTheSmallPictureUpright() = lastRowEndsAboveTheSmallPicture(UPRIGHT)

    @Test
    fun theListFollowsTheChannelThatThePlayerMovedTo() = runComposeUiTest {
        val models = models(channels(100))
        setContent { Frame(models) }
        toLiveTv()
        waitForIdle()
        onNodeWithText("Channel 80").assertDoesNotExist()
        models.liveTvModel.state.value = channels(100).copy(focused = TitleId(80))
        waitForIdle()
        onNodeWithText("Channel 80").assertExists()
    }

    @Test
    fun rowsBeforeTheWindowAreAskedForAtItsStart() = runComposeUiTest {
        val models = models(channels(30).copy(firstRow = 40))
        setContent { Frame(models) }
        toLiveTv()
        waitForIdle()
        assertTrue("showMore(false)" in models.liveTvModel.calls)
    }

    @Test
    fun aProviderWithoutChannelsOffersNoProgress() = runComposeUiTest {
        val models = models(channels(0).copy(status = ScreenStatus.EMPTY))
        setContent { Frame(models) }
        toLiveTv()
        onNodeWithText("Your provider sent no channels").assertExists()
        onNodeWithTag("show_progress").assertDoesNotExist()
    }

    @Test
    fun settingsShowsOnlyOnceItIsBuiltAndAsksForThePin() = runComposeUiTest {
        val built = models(channels(3), setOf(Feature.SETTINGS))
        setContent { Frame(built) }
        toLiveTv()
        onNodeWithTag("menu_settings").performClick()
        waitForIdle()
        onNodeWithTag("page:pin").assertExists()
        assertEquals("leave()", built.liveTvModel.calls.last())
    }

    @Test
    fun withoutSettingsTheRailHasNoEntryForIt() = runComposeUiTest {
        setContent { Frame(models(channels(3))) }
        toLiveTv()
        onNodeWithTag("menu_live_tv").assertExists()
        onNodeWithTag("menu_settings").assertDoesNotExist()
    }

    @Test
    fun theLayoutIsThatOfTheFrames() {
        val features = setOf(Feature.SETTINGS)
        // The frames cut a long channel name with "…", so no state of long names.
        val states = listOf(
            ScreenState("T1f", "live_empty", longNames = null, open = { compose.toLiveTv() }) { Frame(models("T1f", features)) },
            ScreenState("plain_list", "live_list", longNames = null, open = { compose.toLiveTv() }) { Frame(models(channels(30), features)) },
        )
        checkLayout(Device.TABLET, "T49", states = states)
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TABLET, "T49") { AppOnLiveTv() }
    }
}

private class AppOnLiveTv : AppUnderTest {
    private val models = FakeViewModels(emptySet())

    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        if (row.screen == "live_empty") {
            ExampleStates.frames.getValue("T1f").setUp(models)
        } else {
            models.liveTvModel.state.value = channels(3)
        }
        hand.compose.toLiveTv()
    }

    override fun calls() = models.liveTvModel.calls

    override fun answer(row: ActionRow) {
        models.liveTvModel.playerOpens.tryEmit(Unit)
    }
}
