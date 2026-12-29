package app.suprnova.tv.home

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.semantics.SemanticsProperties
import android.view.KeyEvent
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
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
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.HomeState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.Page
import app.suprnova.core.storage.ChannelCard
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import app.suprnova.tv.frame.SideMenu
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.Shadows.shadowOf
import org.robolectric.RuntimeEnvironment

private fun home(frame: String) = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }.homeModel.state.value

private val TOPICS: HomeState get() = home("01d")

private fun models(state: HomeState) = FakeViewModels().also { it.homeModel.state.value = state }

/** [count] channels, built from the first of the example. */
private fun channels(count: Int, name: String? = null): List<ChannelCard> {
    val first = ExampleStates.homeWithChannels.recent.first()
    return (1..count).map { first.copy(title = TitleId(it.toLong()), name = name ?: "Channel $it") }
}

private fun withChannels(recent: Int = 3, favorites: Int = 2) =
    ExampleStates.homeWithChannels.copy(recent = channels(recent), favorites = channels(favorites))

@OptIn(ExperimentalTestApi::class)
@Composable
private fun AtTvSize(content: @Composable () -> Unit) =
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(960.dp, 540.dp))) { AppTheme(content) }

/** The screen with the closed menu, which the frame draws beside it. */
@Composable
private fun Screen(models: FakeViewModels, onMenu: () -> Unit = {}, onLeaveApp: () -> Unit = {}) = AtTvSize {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        HomeScreen(models.homeModel, {}, {}, {}, {}, onMenu, onLeaveApp)
        SideMenu(open = false, withSettings = true, page = Page.HOME, {}, {}, {}, {}, {})
    }
}

@Composable
private fun Frame(models: FakeViewModels) = AtTvSize {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class HomeScreenTest : ScreenChecks() {
    @Test
    fun theLayoutIsThatOfTheFramesAndEveryCardIsReached() {
        fun state(name: String, screen: String, state: HomeState, long: HomeState? = null) = ScreenState(
            name, screen, longNames = long?.let { { Screen(models(it)) } },
        ) { Screen(models(state)) }
        val some = ExampleStates.homeWithChannels
        val long = some.copy(recent = channels(3, LONG_NAME), favorites = channels(3, LONG_NAME))
        val states = listOf(
            state("01c", "home", home("01c")),
            state("01d", "home", TOPICS),
            state("01e", "home_empty", home("01e")),
            // States without a row in layout.csv: only the checks of every screen run for them.
            state("channels", "home", some, long),
            state("loading", "home", withChannels(recent = 7, favorites = 1).copy(progress = TOPICS.progress)),
            state("nothing", "home_empty", home("01e").copy(progress = null)),
        )
        checkLayout(Device.TV, task = null, screens = setOf("home", "home_empty"), states = states)
    }

    /** `AppFrame` with the fakes, brought to the screen and the condition of a row. */
    private class App : AppUnderTest {
        private val models = FakeViewModels()

        override val content: @Composable () -> Unit = { Frame(models) }

        override fun arrange(row: ActionRow, hand: Hand) {
            models.homeModel.state.value = when {
                row.screen == "home_empty" -> home("01e")
                // Topics show only while there is no channel.
                row.part == "topic_1" || row.part == "loading_progress" -> TOPICS
                row.part == "continue_1" -> home("01c")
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
        checkNavigation(Device.TV, "S54", setOf("home", "home_empty")) { App() }
    }

    /** The device of the tests is not a TV. Without this, Compose does not scroll to the focus as on one. */
    private fun asOnTv() = shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    /** Home after some use with the movies [numbers] of the example to go on with, in this order. */
    private fun inProgress(vararg numbers: Int) =
        withChannels().copy(continueWatching = numbers.map { ExampleStates.inProgress[it - 1] })

    private fun ComposeUiTest.press(key: Key, times: Int = 1) {
        repeat(times) {
            onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
            waitForIdle()
        }
    }

    private fun ComposeUiTest.focused(tag: String) {
        onNodeWithTag(tag).assertIsFocused()
        onNodeWithTag(tag).assertIsDisplayed()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.back() {
        runOnUiThread { checkNotNull(activity).onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun ComposeUiTest.set(models: FakeViewModels, state: HomeState) {
        models.homeModel.state.value = state
        waitForIdle()
    }

    @Test
    fun theArrowKeysLeadThroughFullRowsAndToTheProgressPlace() = runComposeUiTest {
        asOnTv()
        val state = withChannels(recent = 20, favorites = 2).copy(progress = TOPICS.progress)
        setContent { Screen(models(state)) }
        waitForIdle()
        focused("recent_1")
        press(Key.DirectionRight, 25)
        focused("recent_20")
        press(Key.DirectionDown)
        focused("favorite_2")
        press(Key.DirectionRight)
        focused("favorite_2")
        press(Key.DirectionDown)
        press(Key.DirectionUp, 2)
        onNodeWithTag("recent_title").assertIsDisplayed()
        press(Key.DirectionUp)
        focused("loading_progress")
        press(Key.DirectionUp)
        focused("loading_progress")
        press(Key.DirectionDown)
        onNodeWithTag("recent_title").assertIsDisplayed()
    }

    @Test
    fun downPressedQuicklyLosesNoPress() = runComposeUiTest {
        asOnTv()
        setContent { Screen(models(withChannels())) }
        waitForIdle()
        onNodeWithTag("recent_1").performKeyInput {
            pressKey(Key.DirectionDown)
            pressKey(Key.DirectionDown)
        }
        waitForIdle()
        focused("movie_1")
    }

    @Test
    fun theFocusStaysOnItsCardWhenRowsAndCardsComeAndGo() = runComposeUiTest {
        val models = models(TOPICS.copy(progress = null))
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionRight, 2)
        focused("movie_3")
        // Rows appear above, the topics go.
        set(models, withChannels())
        focused("movie_3")
        set(models, withChannels().copy(progress = TOPICS.progress))
        focused("movie_3")
        press(Key.DirectionUp)
        press(Key.DirectionLeft)
        focused("favorite_1")
        // The channel moves to the second place of its row.
        val favorites = channels(3).drop(2) + channels(2)
        set(models, withChannels().copy(favorites = favorites))
        focused("favorite_2")
    }

    @Test
    fun theFocusGoesToTheFirstCardOfTheRowIfItsCardIsGone() = runComposeUiTest {
        val models = models(withChannels(recent = 3, favorites = 3))
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionRight, 2)
        focused("favorite_3")
        set(models, withChannels(recent = 3, favorites = 2))
        focused("favorite_1")
        // The row is gone: the first card of the first row.
        press(Key.DirectionRight)
        set(models, withChannels(favorites = 0))
        focused("recent_1")
    }

    @Test
    fun theProgressPlaceKeepsTheFocusWhileHomeFills() = runComposeUiTest {
        val models = models(home("01e"))
        setContent { Screen(models) }
        waitForIdle()
        focused("loading_progress")
        set(models, TOPICS)
        focused("loading_progress")
        press(Key.DirectionDown)
        onNodeWithTag("topic_1").assertExists()
        press(Key.DirectionUp, 3)
        focused("loading_progress")
        // The first load ends.
        set(models, TOPICS.copy(progress = null))
        onNodeWithTag("loading_progress").assertDoesNotExist()
        assertTrue(onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty())
    }

    @Test
    fun leftFromTheFirstCardOfEachRowOpensTheMenuAndBackLeavesTheApp() = runAndroidComposeUiTest<ComponentActivity> {
        var menus = 0
        var left = 0
        val models = models(withChannels())
        setContent { Screen(models, onMenu = { menus++ }, onLeaveApp = { left++ }) }
        waitForIdle()
        press(Key.DirectionLeft)
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        focused("favorite_1")
        assertEquals(2, menus)
        back()
        press(Key.DirectionDown)
        back()
        assertEquals(2, left)
    }

    @Test
    fun anOpenMenuKeepsTheFocusWhenRowsChangeAndGivesItBack() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(withChannels(favorites = 3))
        setContent { Frame(models) }
        waitForIdle()
        press(Key.DirectionDown)
        press(Key.DirectionRight)
        press(Key.DirectionLeft, 2)
        focused("menu_home")
        set(models, withChannels(favorites = 2))
        focused("menu_home")
        press(Key.DirectionRight)
        focused("favorite_1")
    }

    @Test
    fun theFocusComesBackToItsCardAfterTheMoviePageAndThePlayer() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(withChannels())
        setContent { Frame(models) }
        waitForIdle()
        press(Key.DirectionRight)
        focused("recent_2")
        press(Key.DirectionCenter)
        models.homeModel.playerOpens.tryEmit(Unit)
        waitForIdle()
        onNodeWithTag("page:player").assertExists()
        back()
        focused("recent_2")
        press(Key.DirectionDown, 2)
        press(Key.DirectionRight, 15)
        focused("movie_12")
        press(Key.DirectionCenter)
        onNodeWithTag("page:movie_page").assertExists()
        back()
        focused("movie_12")
    }

    @Test
    fun aCardThatIsGoneAfterAnotherPageGivesTheFocusToTheFirstOfItsRow() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(withChannels())
        setContent { Frame(models) }
        waitForIdle()
        press(Key.DirectionDown, 2)
        press(Key.DirectionRight, 2)
        press(Key.DirectionCenter)
        set(models, withChannels().copy(movies = ExampleStates.movies.filterNot { it.movie == MovieId(3) }.take(2)))
        back()
        focused("movie_1")
    }

    @Test
    fun theFirstFocusIsOnContinueWatchingAndTheArrowKeysLeadThroughItsRow() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        var menus = 0
        setContent { Screen(models(inProgress(1, 2, 3, 4).copy(progress = TOPICS.progress)), onMenu = { menus++ }) }
        waitForIdle()
        focused("continue_1")
        press(Key.DirectionLeft)
        assertEquals(1, menus)
    }

    @Test
    fun upAndDownThroughAllRowsComesToRestAndShowsEachHeading() = runComposeUiTest {
        asOnTv()
        setContent { Screen(models(inProgress(1, 2))) }
        waitForIdle()
        for (row in listOf("recent" to "recent_1", "favorites" to "favorite_1")) {
            press(Key.DirectionDown)
            focused(row.second)
            onNodeWithTag("${row.first}_title").assertIsDisplayed()
        }
        press(Key.DirectionDown)
        onNodeWithTag("movies_title").assertIsDisplayed()
        press(Key.DirectionUp, 3)
        focused("continue_1")
        onNodeWithTag("continue_title").assertIsDisplayed()
    }

    @Test
    fun aRowThatArrivesLaterLeavesTheFocusOnWhatTheUserLooksAt() = runComposeUiTest {
        asOnTv()
        val models = models(withChannels())
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionRight)
        set(models, inProgress(1, 2))
        focused("recent_2")
        onNodeWithTag("continue_title").assertExists()
        set(models, withChannels())
        press(Key.DirectionDown, 2)
        focused("movie_3")
        set(models, inProgress(1, 2))
        focused("movie_3")
        // Up leads to the row that came.
        press(Key.DirectionUp, 3)
        focused("continue_2")
    }

    @Test
    fun afterTheMoviePageTheFocusIsOnTheSameCardAlsoWhenItMovedOrIsGone() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        val models = models(inProgress(1, 2, 3, 4))
        setContent { Frame(models) }
        waitForIdle()
        focused("continue_1")
        press(Key.DirectionRight, 3)
        press(Key.DirectionCenter)
        onNodeWithTag("page:movie_page").assertExists()
        assertEquals("open(${ExampleStates.inProgress[3].card.movie})", models.moviePageModel.calls.last())
        // Watched: the movie is now the first of the row.
        set(models, inProgress(4, 1, 2, 3))
        back()
        focused("continue_1")
        press(Key.DirectionRight, 2)
        press(Key.DirectionCenter)
        // Watched to its end: it has gone, and the first of the row has the focus.
        set(models, inProgress(4, 1, 3))
        back()
        focused("continue_1")
        press(Key.DirectionCenter)
        set(models, withChannels())
        back()
        focused("recent_1")
    }

    @Test
    fun theFirstMovieThatWasWatchedShowsOnTopWhileTheFocusStaysOnItsPoster() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        val models = models(withChannels())
        setContent { Frame(models) }
        waitForIdle()
        press(Key.DirectionDown, 2)
        press(Key.DirectionRight, 3)
        press(Key.DirectionCenter)
        set(models, inProgress(1))
        back()
        focused("movie_4")
        press(Key.DirectionUp, 3)
        focused("continue_1")
        onNodeWithTag("continue_title").assertIsDisplayed()
    }

    /**
     * Presses that come while the page still scrolls, as key events to the activity (#328): each one goes one row or one card. Up and
     * Down lead to the nearest card on the screen, so which card of the row it is depends on how far the row has scrolled sideways.
     */
    @Test
    fun quickPressesGoOneRowOrOneCardEach() {
        val keys = List(3) { KeyEvent.KEYCODE_DPAD_RIGHT } + List(5) { KeyEvent.KEYCODE_DPAD_DOWN } +
            List(2) { KeyEvent.KEYCODE_DPAD_RIGHT } + List(5) { KeyEvent.KEYCODE_DPAD_UP }
        val ways = listOf(20, 1, 2, 3).associateWith { gap ->
            val way = mutableListOf<String?>()
            runAndroidComposeUiTest<ComponentActivity> {
                asOnTv()
                setContent { Screen(models(inProgress(1, 2, 3, 4).copy(recent = channels(9), favorites = channels(9)))) }
                waitForIdle()
                mainClock.autoAdvance = false
                for (key in keys) {
                    runOnUiThread {
                        for (action in listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP)) checkNotNull(activity).dispatchKeyEvent(KeyEvent(action, key))
                    }
                    way += onNode(isFocused()).fetchSemanticsNode().config.getOrNull(SemanticsProperties.TestTag)
                    repeat(gap) { mainClock.advanceTimeByFrame() }
                }
            }
            way.toList()
        }
        val down = listOf("recent", "favorite", "movie", "movie", "movie")
        val up = listOf("favorite", "recent", "continue", "continue", "continue")
        for ((gap, way) in ways) {
            val cards = way.map { checkNotNull(it).substringBefore("_") to it.substringAfter("_").toInt() }
            assertEquals("$gap frames: $way", List(3) { "continue" } + down + List(2) { "movie" } + up, cards.map { it.first })
            assertEquals("$gap frames: $way", listOf(2, 3, 4), cards.take(3).map { it.second })
            assertEquals("$gap frames: $way", listOf(1, 2), cards.subList(8, 10).map { it.second - cards[7].second })
        }
    }
}
