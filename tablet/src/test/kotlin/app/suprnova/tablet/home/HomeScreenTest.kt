package app.suprnova.tablet.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.LONG_NAME
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.HomeState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.Page
import app.suprnova.core.storage.ChannelCard
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import app.suprnova.tablet.frame.MainNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val TOPICS: HomeState get() = home("T21b")

private fun home(frame: String) = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }.homeModel.state.value

private fun models(state: HomeState) = FakeViewModels().also { it.homeModel.state.value = state }

/** [count] channels, built from the first of the example. */
private fun channels(count: Int, name: String? = null): List<ChannelCard> {
    val first = ExampleStates.homeWithChannels.recent.first()
    return (1..count).map { first.copy(title = TitleId(it.toLong()), name = name ?: "Channel $it") }
}

/** The screen inside the rail or the bar, as the frame shows it. */
@Composable
private fun Screen(models: FakeViewModels) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        MainNavigation(Page.HOME, withSettings = true, {}, {}, {}, {}) {
            HomeScreen(models.homeModel, {}, {}, {}, {}, {}, {})
        }
    }
}

@OptIn(ExperimentalTestApi::class)
class HomeScreenTest : ScreenChecks() {
    @Test
    fun theLayoutIsThatOfTheFrames() {
        fun state(name: String, screen: String, state: HomeState, long: HomeState? = null) = ScreenState(
            name, screen, longNames = long?.let { { Screen(models(it)) } },
        ) { Screen(models(state)) }
        val withChannels = ExampleStates.homeWithChannels
        val long = withChannels.copy(recent = channels(3, LONG_NAME), favorites = channels(3, LONG_NAME))
        val states = listOf(
            state("T21", "home", home("T21")),
            state("P6", "home", home("P6")),
            state("T21b", "home", TOPICS),
            state("T21c", "home_empty", home("T21c")),
            // States without a row in layout.csv: only the checks of every screen run for them.
            state("channels", "home", withChannels, long),
            state("nothing", "home_empty", home("T21c").copy(progress = null)),
        )
        val failure = runCatching {
            checkLayout(Device.TABLET, task = null, screens = setOf("home", "home_empty"), states = states)
        }.exceptionOrNull() ?: return
        // A long name ends with "…", and no frame of Home shows a channel card, so `layout.csv` has no row for its `may_cut`.
        // Upright the bar stands where the rail was, and `layout.csv` compares the sideways left edges also upright.
        // It also compares the upright frame P6 with the sideways screen, which has the rail and not the bar.
        // The time left of a card of "Continue watching" may be cut, as on Movies. Frames T21 and P6 have no `may_cut` for it.
        val expected = Regex(
            """in `(recent|favorite|continue)_\d+` is cut off|(600x932|800x1252), .*(distance to the left edge|`menu_\w+`: width)""" +
                """|^P6 \(home\), 960x572, .*(distance to the (left|right) edge|distance from the middle|`menu_\w+`: width)""",
        )
        val faults = failure.message.orEmpty().lines().drop(1).filterNot { expected.containsMatchIn(it) }
        assertEquals("", faults.joinToString("\n"))
    }

    /** `AppFrame` with the fakes, brought to the screen and the condition of a row. */
    private class Frame : AppUnderTest {
        private val models = FakeViewModels()

        override val content: @Composable () -> Unit = {
            CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
        }

        override fun arrange(row: ActionRow, hand: Hand) {
            models.homeModel.state.value = when {
                row.screen == "home_empty" -> home("T21c")
                // Topics show only while there is no channel.
                row.part == "topic_1" || row.part == "loading_progress" -> TOPICS
                row.part == "continue_1" -> home("T21")
                else -> ExampleStates.homeWithChannels
            }
        }

        private val seen = mutableListOf<String>()
        private val taken = IntArray(5)

        override fun calls(): List<String> {
            val sources = listOf(
                models.liveTvModel.calls,
                // `open` of Home is what the frame does each time Home shows.
                models.homeModel.calls,
                models.moviesModel.calls.map { "MoviesViewModel.$it" }, models.moviePageModel.calls.map { "MoviePageViewModel.$it" },
                models.pinModel.calls.map { "PinViewModel.$it" },
            )
            sources.forEachIndexed { index, calls ->
                val new = calls.drop(taken[index])
                seen += if (index == 1) new.filterNot { it == "open()" } else new
                taken[index] = calls.size
            }
            return seen.toList()
        }

        override fun answer(row: ActionRow) {
            if (row.then == "playerOpens") models.homeModel.playerOpens.tryEmit(Unit)
        }
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TABLET, "S54", setOf("home", "home_empty")) { Frame() }
    }

    private fun ComposeUiTest.top(tag: String) = onNodeWithTag(tag).getBoundsInRoot().top

    private fun ComposeUiTest.left(tag: String) = onNodeWithTag(tag).getBoundsInRoot().left

    /** The screen in a window that the test can change, as turning the tablet does. */
    private class Window(width: Int, height: Int) {
        var size by mutableStateOf(DpSize(width.dp, height.dp))

        @Composable
        fun Show(models: FakeViewModels) =
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Screen(models) }
    }

    @Test
    fun aRowThatAppearsAboveDoesNotMoveWhatTheUserLooksAt() = runComposeUiTest {
        val models = models(TOPICS)
        val window = Window(960, 400)
        setContent { window.Show(models) }
        waitForIdle()
        // The movies are at the top of the page.
        onNodeWithTag("list:home").performScrollToIndex(1)
        waitForIdle()
        val before = top("movie_1")
        models.homeModel.state.value = TOPICS.copy(recent = channels(2), favorites = channels(2))
        waitForIdle()
        assertEquals(before, top("movie_1"))
    }

    @Test
    fun aPageAndARowThatWereNotScrolledShowWhatComesIn() = runComposeUiTest {
        val models = models(TOPICS)
        setContent { Window(960, 572).Show(models) }
        waitForIdle()
        val before = top("topics_title")
        models.homeModel.state.value = TOPICS.copy(recent = channels(2))
        waitForIdle()
        assertEquals(before, top("recent_title"))
        val first = left("recent_1")
        // The channel that was watched last comes first.
        val watched = channels(3).last().copy(name = "Just watched")
        models.homeModel.state.value = TOPICS.copy(recent = listOf(watched) + channels(2))
        waitForIdle()
        onNodeWithText("Just watched").assertIsDisplayed()
        assertEquals(first, left("recent_1"))
    }

    @Test
    fun aCardThatComesIntoAScrolledRowDoesNotMoveIt() = runComposeUiTest {
        val models = models(ExampleStates.homeWithChannels.copy(recent = channels(12)))
        setContent { Window(960, 572).Show(models) }
        waitForIdle()
        onNodeWithTag("list:recent").performScrollToIndex(4)
        waitForIdle()
        val before = onNodeWithText("Channel 5").getBoundsInRoot()
        val new = channels(13).last()
        models.homeModel.state.value = models.homeModel.state.value.copy(recent = listOf(new) + channels(12))
        waitForIdle()
        assertEquals(before, onNodeWithText("Channel 5").getBoundsInRoot())
    }

    @Test
    fun turningTheTabletKeepsThePlaceOfThePageAndOfEachRow() = runComposeUiTest {
        val models = models(ExampleStates.homeWithChannels.copy(recent = channels(12)))
        val window = Window(960, 400)
        setContent { window.Show(models) }
        waitForIdle()
        onNodeWithTag("list:recent").performScrollToIndex(4)
        onNodeWithTag("list:home").performScrollToIndex(1)
        onNodeWithTag("list:movies").performScrollToIndex(3)
        waitForIdle()
        // The favorites are at the top of the page.
        val page = top("favorites_title")
        val row = left("movie_4")
        // Upright, and still too low for all rows, so that the page can keep its place.
        window.size = DpSize(500.dp, 550.dp)
        waitForIdle()
        assertEquals(page, top("favorites_title"))
        // The margin of the screen is the same, and the rail has gone.
        assertEquals(row - 96.dp, left("movie_4"))
        onNodeWithTag("list:home").performScrollToIndex(0)
        waitForIdle()
        assertEquals(left("favorites_title"), left("recent_5"))
    }

    @Test
    fun continueWatchingThatArrivesLaterShowsAtTheStartAndDoesNotMoveAScrolledPage() = runComposeUiTest {
        val some = ExampleStates.homeWithChannels
        val models = models(some)
        setContent { Window(960, 400).Show(models) }
        waitForIdle()
        val start = top("recent_title")
        models.homeModel.state.value = some.copy(continueWatching = ExampleStates.inProgress)
        waitForIdle()
        assertEquals(start, top("continue_title"))
        models.homeModel.state.value = some
        waitForIdle()
        onNodeWithTag("list:home").performScrollToIndex(1)
        waitForIdle()
        val before = top("favorites_title")
        models.homeModel.state.value = some.copy(continueWatching = ExampleStates.inProgress)
        waitForIdle()
        assertEquals(before, top("favorites_title"))
    }

    @Test
    fun aLongChannelNameEndsWithDots() = runComposeUiTest {
        val models = models(ExampleStates.homeWithChannels.copy(recent = channels(1, LONG_NAME), favorites = emptyList()))
        setContent { Screen(models) }
        waitForIdle()
        val layouts = mutableListOf<TextLayoutResult>()
        onNodeWithText(LONG_NAME, useUnmergedTree = true).performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        assertTrue(layouts.single().isLineEllipsized(0))
    }

    @Test
    fun homeSaysWhatIsLoadingAndWhatIsNotThere() = runComposeUiTest {
        val models = models(home("T21c"))
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithText("Your channels and movies are loading").assertIsDisplayed()
        onNodeWithText("Channels  ·  3,000 channels so far").assertIsDisplayed()
        models.homeModel.state.value = home("T21c").copy(progress = null)
        waitForIdle()
        onNodeWithText("Your provider has no channels and no movies.").assertIsDisplayed()
        onNodeWithTag("loading_progress").assertDoesNotExist()
        models.homeModel.state.value = home("T21c").copy(content = HomeState.Content.READING)
        waitForIdle()
        onNodeWithTag("title").assertIsDisplayed()
        onNodeWithTag("loading_title").assertDoesNotExist()
    }
}
