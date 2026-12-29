package app.suprnova.tv.live

import app.suprnova.tv.frame.toLiveTv
import android.view.KeyEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.LONG_NAME
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.ScreenTables
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Feature
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.ScopeChoice
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.screens.shortName
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.GridRow
import app.suprnova.core.storage.ScopeCount
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.FakeVideoArea
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val DE = listOf(Scope.Country("DE"))

/** The topics and regions in the whole frame of the app, because the side menu belongs to it. */
@OptIn(ExperimentalTestApi::class)
class MenuTest : ScreenChecks() {
    private val models = FakeViewModels()
    private val live get() = models.liveTvModel

    private fun use(frame: String) {
        ExampleStates.frames.getValue(frame).setUp(models)
    }

    @Composable
    private fun App() = CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }

    private fun ComposeUiTest.press(key: Key) {
        front().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /** The element with the focus. The panel of the regions is a window in front of the topics, which keep their own focus. */
    private fun ComposeUiTest.front() = onAllNodes(isFocused()).onLast()

    private fun ComposeUiTest.focus(): String? =
        front().fetchSemanticsNode().config.getOrNull(SemanticsProperties.TestTag)

    /** Presses [key] until the focus no longer moves, and returns every part on the way. */
    private fun ComposeUiTest.walk(key: Key): List<String?> {
        val seen = mutableListOf(focus())
        while (seen.size < 100) {
            press(key)
            if (focus() == seen.last()) return seen
            seen += focus()
        }
        throw AssertionError("The focus never stops: $seen")
    }

    private fun rows(numbers: IntRange): List<GridRow> {
        val row = live.state.value.rows.first()
        return numbers.map { row.copy(channel = row.channel.copy(title = TitleId(it.toLong()), number = it, name = "Channel $it"), programs = emptyList()) }
    }

    /** What the real view model does after `open`. */
    private fun show(topic: Topic, rows: List<GridRow>, focused: Long) {
        live.state.value = live.state.value.copy(
            list = ChannelList.InTopic(DE, topic), layout = LiveTvState.Layout.PLAIN_LIST, rows = rows, focused = TitleId(focused),
        )
    }

    // The way with the direction keys

    @Test
    fun theKeysReachEveryTopicAndComeBackToTheTopicTheyLeft() = runComposeUiTest {
        use("02d")
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        assertEquals("topic_sports", focus())

        val topics = live.state.value.topics.map { "topic_${it.list.shortName}" }
        assertEquals(16, topics.size)
        assertEquals("region", walk(Key.DirectionUp).last())
        assertEquals(listOf("region") + topics, walk(Key.DirectionDown))

        repeat(3) { press(Key.DirectionUp) }
        val left = focus()
        assertEquals("topic_local", left)
        press(Key.DirectionLeft)
        assertEquals("menu_live_tv", focus())
        press(Key.DirectionRight)
        assertEquals(left, focus())
    }

    @Test
    fun theKeysReachEveryRegionAndBackLeadsToTheButton() = runComposeUiTest {
        use("02c")
        val countries = listOf("AT", "BE", "CH", "DE", "DK", "ES", "FI", "FR", "GB", "GR", "IE", "IT", "NL", "NO", "PL", "PT", "SE")
        live.state.value = live.state.value.copy(
            scopes = (countries.map { Scope.Country(it) } + Scope.Area("Arabic") + Scope.Everything).map { ScopeCount(it, 5) },
        )
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        walk(Key.DirectionUp)
        press(Key.DirectionCenter)
        // The region in use, by name: Arabic, Austria, Belgium, Denmark, Finland, France, Germany.
        assertEquals("region_7", focus())
        assertEquals("region_1", walk(Key.DirectionUp).last())
        assertEquals((1..19).map { "region_$it" } + "edit_regions", walk(Key.DirectionDown))
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        assertEquals("edit_regions", focus())
        val window = (front().fetchSemanticsNode().root as ViewRootForTest).view
        runOnUiThread { listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).forEach { window.rootView.dispatchKeyEvent(KeyEvent(it, KeyEvent.KEYCODE_BACK)) } }
        waitForIdle()
        assertEquals("region", focus())
        assertEquals(emptyList<String>(), live.calls.filter { it.startsWith("chooseScope") })
    }

    @Test
    fun theLastRegionIsEverythingAndACountryIsChosenByItsName() = runComposeUiTest {
        use("02c")
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        walk(Key.DirectionUp)
        press(Key.DirectionCenter)
        onNodeWithText("Arabic").assertExists()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals("chooseScope(${ScopeChoice.One(Scope.Everything)})", live.calls.last { it.startsWith("chooseScope") })
        assertEquals("region", focus())
        live.state.value = live.state.value.copy(scope = ScopeChoice.One(Scope.Everything))
        waitForIdle()
        onNodeWithText("Everything").assertExists()
    }

    // After a choice

    @Test
    fun afterAChoiceThePlayingChannelHasTheFocus() = runComposeUiTest {
        use("02d")
        live.state.value = live.state.value.copy(rows = rows(1..40), playing = TitleId(25), focused = TitleId(25))
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals("open(${ChannelList.InTopic(DE, Topic.NEWS)})", live.calls.last { it.startsWith("open") })
        // The topics stay until the rows of the new list are there.
        assertEquals("topic_news", focus())
        show(Topic.NEWS, rows(20..60), focused = 25)
        waitForIdle()
        assertEquals("row_6", focus())
        onNodeWithTag("screen:live_topics").assertDoesNotExist()
    }

    @Test
    fun withoutThePlayingChannelTheFirstRowHasTheFocus() = runComposeUiTest {
        use("02d")
        live.state.value = live.state.value.copy(rows = rows(1..40), playing = TitleId(25), focused = TitleId(25))
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        // Channel 25 is gone, and channel 30 is in both lists.
        show(Topic.NEWS, rows(30..60), focused = 30)
        waitForIdle()
        assertEquals("row_1", focus())
        onNodeWithTag("row_1").assertIsFocused()
        press(Key.DirectionLeft)
        assertEquals("topic_news", focus())
    }

    @Test
    fun theSameTopicOfAnotherRegionWaitsForItsRows() = runComposeUiTest {
        use("02d")
        val old = ChannelList.InTopic(listOf(Scope.Country("FR")), Topic.SPORTS)
        live.state.value = live.state.value.copy(list = old)
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        press(Key.DirectionCenter)
        assertEquals("topic_sports", focus())
        // The region has no Sports, so the model opens All topics.
        live.state.value = live.state.value.copy(list = ChannelList.All(DE), rows = rows(1..5), focused = TitleId(1))
        waitForIdle()
        assertEquals("row_1", focus())
    }

    @Test
    fun theListBesideTheTopicsNeverTakesTheFocus() = runComposeUiTest {
        use("02d")
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        // Another region: other rows, and the topic with the focus is gone.
        val state = live.state.value
        live.state.value = state.copy(
            topics = state.topics.filterNot { it.list.shortName == "sports" }, rows = rows(1..9), focused = TitleId(4), list = ChannelList.All(DE),
        )
        waitForIdle()
        assertEquals("topic_all", focus())
        press(Key.DirectionDown)
        assertEquals("topic_entertainment", focus())
    }

    @Test
    fun theFocusStaysOnTheButtonWhileTheChosenRegionIsRead() = runComposeUiTest {
        use("02d")
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        walk(Key.DirectionUp)
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        val row = live.state.value.rows.first()
        // What the real view model does: the name at once and no rows, then the list of the new region.
        val everything = Scope.Everything
        live.state.value = live.state.value.copy(scope = ScopeChoice.One(everything), rows = emptyList(), focused = null)
        waitForIdle()
        assertEquals("region", focus())
        onNodeWithTag("row_1").assertDoesNotExist()
        onNodeWithTag("screen:live_empty").assertDoesNotExist()
        // A topic that is chosen meanwhile keeps the focus until its rows are there.
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals("topic_favorites", focus())
        live.state.value = live.state.value.copy(list = ChannelList.All(listOf(everything)), rows = listOf(row), focused = null)
        waitForIdle()
        assertEquals("row_1", focus())
    }

    @Test
    fun aListWithoutRowsShowsTheTopics() = runComposeUiTest {
        use("02d")
        live.state.value = live.state.value.copy(rows = emptyList())
        setContent { App() }
        toLiveTv()
        assertEquals("topic_sports", focus())
    }

    @Test
    fun editRegionsNeedsTheSavedRegions() = runComposeUiTest {
        use("02c")
        models.features = Feature.entries.toSet() - Feature.SAVED_REGIONS
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        walk(Key.DirectionUp)
        press(Key.DirectionCenter)
        onNodeWithTag("region_1").assertExists()
        onNodeWithTag("edit_regions").assertDoesNotExist()
    }

    @Test
    fun leftOpensTheSideMenuAlsoWithoutChannels() = runComposeUiTest {
        use("02r")
        live.state.value = live.state.value.copy(status = ScreenStatus.EMPTY)
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        assertEquals("menu_live_tv", focus())
    }

    @Test
    fun inLocalEachStateHasAHeading() = runComposeUiTest {
        use("02f")
        setContent { App() }
        toLiveTv()
        // Once each: a second one would be a second node.
        listOf("Baden-Württemberg", "Bavaria", "Other").forEach { state ->
            assertEquals(state, 1, headings(state))
        }
        live.state.value = live.state.value.copy(list = ChannelList.InTopic(DE, Topic.NEWS))
        waitForIdle()
        assertEquals(0, headings("Other"))
    }

    /** How many headings the list has with this text. The chips above the list have the same names. */
    private fun ComposeUiTest.headings(text: String): Int =
        onAllNodes(hasText(text), useUnmergedTree = true).fetchSemanticsNodes()
            .count { it.positionInRoot.y / it.layoutInfo.density.density >= 200 }

    // The tables of the build spec

    @Test
    fun layoutOfTheFrames() {
        val openTopics: Hand.() -> Unit = {
            compose.toLiveTv()
            key("key_left")
        }
        fun state(name: String, frame: String, screen: String, open: Hand.() -> Unit) = ScreenState(
            name, screen, open = open, content = { use(frame); App() },
            longNames = {
                use(frame)
                live.state.value = live.state.value.let { shown ->
                    shown.copy(rows = shown.rows.map { it.copy(channel = it.channel.copy(name = LONG_NAME), programs = it.programs.map { on -> on.copy(name = LONG_NAME) }) })
                }
                App()
            },
        )
        checkLayout(
            Device.TV, "T56", setOf("live_topics", "live_regions"),
            listOf(
                state("02d", "02d", "live_topics", openTopics),
                state("02c", "02c", "live_regions") { openTopics(); choose("region") },
                // The open menu covers the topics, so it is the screen to look at.
                state("01b open", "01b", "live_menu") { openTopics(); key("key_left") },
            ),
        )
    }

    /** The rows of T76 in the two frames. Its other two parts of 02d, the details and the time buttons, come with S27. */
    @Test
    fun theSideMenuHasTheSizeOfItsFrames() = runComposeUiTest {
        use("02d")
        setContent { App() }
        toLiveTv()
        press(Key.DirectionLeft)
        assertSideMenu("02d")
        press(Key.DirectionLeft)
        assertSideMenu("01b")
    }

    private fun ComposeUiTest.assertSideMenu(frame: String) {
        val wanted = ScreenTables.layout.single { it.frame == frame && it.part == "side_menu" }.box
        val now = onNodeWithTag("side_menu").getUnclippedBoundsInRoot()
        // The height is that of the window of the test, which is higher than a TV.
        val root = onRoot().getUnclippedBoundsInRoot()
        assertTrue("$frame: ${now.left} and ${now.width}", now.left == 0.dp && abs(now.width.value - wanted.width) <= 3)
        assertEquals(root.height, now.height)
    }

    @Test
    fun navigationOfTheTopicsAndRegions() {
        // N054 and N057 need the grid (GUIDE). N124 needs the saved regions, which the state does not name.
        val played = checkNavigation(Device.TV, "T56", setOf("live_topics", "live_regions"), only = { it.id !in setOf("N054", "N057", "N124") }) { app() }.played
        assertEquals(listOf("N053", "N055", "N056", "N058", "N059", "N122", "N126", "N128"), played)
    }

    @Test
    fun navigationOfTheSideMenuAndTheList() {
        val screens = setOf("live_menu", "live_empty")
        assertEquals(listOf("N049", "N050", "N051", "N052", "N378"), checkNavigation(Device.TV, "T76", screens) { app() }.played)
        assertEquals(listOf("N085", "N087"), checkNavigation(Device.TV, "T76", setOf("live_list"), only = { it.id in setOf("N085", "N087") }) { app() }.played)
    }

    private fun app(): AppUnderTest {
        val models = FakeViewModels()
        val live = models.liveTvModel
        return object : AppUnderTest {
            override val content: @Composable () -> Unit = { CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) } }

            // Back to Home leaves Live TV (table "What changes in the navigation"), which the row does not name.
            private var leavesForHome = false

            override fun arrange(row: ActionRow, hand: Hand) {
                leavesForHome = row.action == "back" && row.next == "home"
                ExampleStates.frames.getValue(if (row.screen == "live_empty") "02r" else "02d").setUp(models)
                hand.compose.toLiveTv()
                if (row.screen in setOf("live_empty", "live_list")) return
                hand.key("key_left")
                hand.compose.waitForIdle()
                when (row.screen) {
                    "live_menu" -> hand.key("key_left")
                    "live_regions" -> hand.choose("region")
                    else -> if ("plain list" in row.condition) hand.focus("topic_radio")
                }
            }

            override fun calls() = live.calls.filterNot { leavesForHome && it == "leave()" } + models.pinModel.calls.map { "PinViewModel.$it" }

            override fun answer(row: ActionRow) {
                live.state.value = live.state.value.copy(list = ChannelList.InTopic(DE, Topic.RADIO), layout = LiveTvState.Layout.PLAIN_LIST)
            }
        }
    }
}
