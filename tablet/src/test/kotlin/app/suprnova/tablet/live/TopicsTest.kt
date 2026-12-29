package app.suprnova.tablet.live

import app.suprnova.tablet.frame.toLiveTv
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.ScopeChoice
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.core.screens.shortName
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.ScopeCount
import app.suprnova.tablet.frame.AppFrame
import org.junit.Assert.assertEquals
import org.junit.Test
import org.robolectric.RuntimeEnvironment

private val example get() = ExampleStates.placeholderLiveTv

/** More regions than the menu can show at once on any of the sizes. */
private val COUNTRIES = listOf("DE", "AT", "BE", "BG", "CH", "CZ", "DK", "ES", "FI", "FR", "GB", "GR", "HR", "HU", "IT", "NL", "NO", "PL", "PT", "SE")

private fun regions(codes: List<String>) = codes.map { ScopeCount(Scope.Country(it), 5) }

/** [count] channels, numbered from 1, built from the first row of the example. */
private fun channels(count: Int, list: ChannelList = example.list): LiveTvState {
    val first = example.rows.first()
    val rows = (1..count).map { first.copy(channel = first.channel.copy(title = TitleId(it.toLong()), number = it, name = "Channel $it")) }
    return example.copy(rows = rows, list = list, playing = null, focused = null)
}

private fun models(state: LiveTvState, features: Set<Feature> = emptySet()) =
    FakeViewModels(features).also { it.liveTvModel.state.value = state }

@Composable
private fun Frame(models: FakeViewModels) {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class TopicsTest : ScreenChecks() {
    private fun ComposeUiTest.has(tag: String) = onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()

    /** Taps every topic and every region, on a narrow tablet through the button that opens the topics. */
    private fun reachesEverything(width: Int, height: Int, isNarrow: Boolean) {
        RuntimeEnvironment.setQualifiers("w${width}dp-h${height}dp-${if (width > height) "land" else "port"}-xhdpi")
        runComposeUiTest {
            val models = models(example.copy(scopes = regions(COUNTRIES)))
            setContent { Frame(models) }
            toLiveTv()
            waitForIdle()
            assertEquals(isNarrow, has("topics"))
            val calls = models.liveTvModel.calls
            for (topic in example.topics) {
                if (isNarrow) onNodeWithTag("topics").performClick()
                waitForIdle()
                onNodeWithTag("topic_${topic.list.shortName}").performScrollTo().performClick()
                waitForIdle()
                assertEquals("open(${topic.list})", calls.last())
                if (isNarrow) onNodeWithTag("panel").assertDoesNotExist()
            }
            val chosen = mutableSetOf<String>()
            for (place in 1..COUNTRIES.size + 1) {
                onNodeWithTag("region").performClick()
                waitForIdle()
                onNodeWithTag("region_$place").performScrollTo().performClick()
                waitForIdle()
                chosen += calls.last()
                onNodeWithTag("menu").assertDoesNotExist()
            }
            val everything = (COUNTRIES.map { Scope.Country(it) } + Scope.Everything).map { "chooseScope(${ScopeChoice.One(it)})" }
            assertEquals(everything.toSet(), chosen)
            // Everything is the last one.
            assertEquals(everything.last(), calls.last())
        }
    }

    @Test
    fun everyTopicAndRegionOnALargeTabletSideways() = reachesEverything(1280, 800, isNarrow = false)

    @Test
    fun everyTopicAndRegionOnALargeTabletUpright() = reachesEverything(800, 1280, isNarrow = false)

    @Test
    fun everyTopicAndRegionOnASmallTabletSideways() = reachesEverything(800, 600, isNarrow = true)

    @Test
    fun everyTopicAndRegionOnASmallTabletUpright() = reachesEverything(600, 960, isNarrow = true)

    @Test
    fun theOpenTopicAndTheRegionInUseAreMarked() = runComposeUiTest {
        val models = models(example.copy(scopes = regions(listOf("FR", "DE"))))
        setContent { Frame(models) }
        toLiveTv()
        onNodeWithTag("topic_favorites").assertIsSelected()
        onNodeWithTag("region").performClick()
        waitForIdle()
        // By name: France, then Germany.
        onNodeWithTag("region_2").assertIsSelected()
        onNodeWithTag("edit_regions").assertDoesNotExist()
    }

    @Test
    fun aNewListStartsWithTheFirstRowOrShowsThePlayingChannel() = runComposeUiTest {
        val models = models(channels(100))
        setContent { Frame(models) }
        toLiveTv()
        waitForIdle()
        onNodeWithTag("list:channels").performScrollToIndex(60)
        models.liveTvModel.state.value = channels(100, ChannelList.All(listOf(Scope.Everything)))
        waitForIdle()
        onNodeWithText("Channel 1").assertIsDisplayed()

        val news = example.topics.first { it.list.shortName == "news" }.list
        models.liveTvModel.state.value = channels(100, news).copy(playing = TitleId(70), focused = TitleId(70))
        waitForIdle()
        onNodeWithText("Channel 70").assertIsDisplayed()
    }

    @Test
    fun turningTheTabletKeepsThePlaceInTheList() = runComposeUiTest {
        var size by mutableStateOf(DpSize(1280.dp, 800.dp))
        val models = models(channels(100))
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Frame(models) } }
        toLiveTv()
        waitForIdle()
        onNodeWithTag("list:channels").performScrollToIndex(60)
        for (turned in listOf(DpSize(800.dp, 1280.dp), DpSize(600.dp, 960.dp), DpSize(1280.dp, 800.dp))) {
            size = turned
            waitForIdle()
            onNodeWithText("Channel 61").assertIsDisplayed()
        }
        assertEquals(emptyList<String>(), models.liveTvModel.calls.filter { it.startsWith("open(") })
    }

    @Test
    fun anEmptyListKeepsTheRegionAndTheTopics() = runComposeUiTest {
        val models = models(channels(0))
        setContent { Frame(models) }
        toLiveTv()
        onNodeWithTag("region").assertIsDisplayed()
        onNodeWithTag("topic_all").assertIsDisplayed()
    }

    @Test
    fun aRegionWhoseTopicsAreNotThereYetKeepsTheOtherRegionsWithinReach() = runComposeUiTest {
        val models = models(channels(0).copy(topics = emptyList(), status = ScreenStatus.LOADING, scopes = regions(listOf("DE"))))
        setContent { Frame(models) }
        toLiveTv()
        onNodeWithTag("region").assertIsDisplayed()
    }

    @Test
    fun theLastRowOfTheRegionsLeadsToTheSettingsOnceTheyAreBuilt() = runComposeUiTest {
        val models = models(example, setOf(Feature.SETTINGS, Feature.SAVED_REGIONS))
        setContent { Frame(models) }
        toLiveTv()
        onNodeWithTag("region").performClick()
        waitForIdle()
        onNodeWithTag("edit_regions").performClick()
        waitForIdle()
        onNodeWithTag("page:pin").assertExists()
    }

    @Test
    fun theLayoutIsThatOfTheFrames() {
        val features = setOf(Feature.SETTINGS, Feature.SAVED_REGIONS)
        fun state(frame: String, screen: String, models: () -> FakeViewModels = { framed(frame, features) }, open: Hand.() -> Unit = {}) =
            ScreenState(
                frame, screen, longNames = null,
                open = {
                    compose.toLiveTv()
                    open()
                },
            ) { Frame(models()) }
        // The frame of the regions has ten rows: eight regions, Everything and the row for the settings in the place of
        // "All my regions", which comes later.
        val manyRegions = {
            framed("T1g", features).also {
                val offered = regions(listOf("DE", "AT", "FR", "IT", "ES", "CH", "NL")) + ScopeCount(Scope.Area("Arabic"), 12)
                it.liveTvModel.state.value = it.liveTvModel.state.value.copy(scopes = offered)
            }
        }
        val states = listOf(
            state("T1", "live_grid"), state("P1", "live_grid"), state("T1d", "live_grid"), state("T1i", "live_grid"), state("P5", "live_grid"),
            state("T1g", "live_regions", manyRegions) { choose("region") },
            // Only a narrow screen has the button. The faults that this gives on the wide ones are left out below.
            state("P5b", "live_topics_open") { if (compose.onAllNodesWithTag("topics").fetchSemanticsNodes().isNotEmpty()) choose("topics") },
        )
        expectOnly(
            // Chips and "All my regions" come with later stories.
            Regex("`chip_all` is missing$"), Regex("`my_regions` is missing$"),
            Regex("""^P5b \(live_topics_open\), (1280|800|960).*no element has the tag screen:live_topics_open$"""),
        ) { checkLayout(Device.TABLET, "T61", setOf("live_grid", "live_topics_open", "live_regions"), states) }
    }

    @Test
    fun theRailAndTheBarAreThoseOfTheFrames() {
        val features = setOf(Feature.SETTINGS, Feature.SAVED_REGIONS)
        fun state(frame: String, screen: String) = ScreenState(frame, screen, longNames = null, open = { compose.toLiveTv() }) { Frame(framed(frame, features)) }
        val states = listOf(
            state("T1", "live_grid"), state("P1", "live_grid"), state("T1i", "live_grid"), state("P5", "live_grid"), state("T1f", "live_empty"),
        )
        // "Only with guide" comes with the grid.
        expectOnly(
            Regex("`only_with_guide` is missing$"),
        ) { checkLayout(Device.TABLET, "T77", setOf("live_grid", "live_empty"), states) }
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        // N102 to N104 need chips and days, N125 the saved regions, N127 the settings.
        val later = setOf("N102", "N103", "N104", "N125", "N127")
        val screens = setOf("live_topics", "live_grid", "live_topics_open", "live_regions")
        val played = checkNavigation(Device.TABLET, "T61", screens, only = { it.id !in later }) { AppOnTopics() }.played
        assertEquals(listOf("N100", "N101", "N105", "N106", "N107", "N108", "N123", "N129"), played)
    }
}

private fun framed(frame: String, features: Set<Feature>) = FakeViewModels(features).also { ExampleStates.frames.getValue(frame).setUp(it) }

/** Runs a layout check of which only the faults in [expected] may come out. They name parts that later stories build. */
private fun expectOnly(vararg expected: Regex, check: () -> Unit) {
    val message = try {
        check()
        return
    } catch (e: AssertionError) {
        e.message.orEmpty()
    }
    val others = message.lines().drop(1).filterNot { fault -> expected.any { it.containsMatchIn(fault) } }
    if (others.isNotEmpty()) throw AssertionError(others.joinToString("\n"))
}

private class AppOnTopics : AppUnderTest {
    private val models = FakeViewModels(emptySet())

    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        ExampleStates.frames.getValue("T1").setUp(models)
        leavesForHome = row.action == "back" && row.next == "home"
        hand.compose.toLiveTv()
        when (row.screen) {
            "live_topics_open" -> hand.choose("topics")
            "live_regions" -> hand.choose("region")
        }
    }

    // Back to Home leaves Live TV (table "What changes in the navigation"), which the row does not name.
    private var leavesForHome = false

    override fun calls() = models.liveTvModel.calls.filterNot { leavesForHome && it == "leave()" }

    override fun answer(row: ActionRow) = Unit
}
