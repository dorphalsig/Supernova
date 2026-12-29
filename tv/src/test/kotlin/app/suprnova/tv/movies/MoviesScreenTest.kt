package app.suprnova.tv.movies

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.StartScreen
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import app.suprnova.tv.frame.SideMenu
import org.junit.Assert.assertEquals
import org.junit.Test

/** [count] movies, numbered from 1, built from the first of the example. */
private fun wall(count: Int, hasMore: Boolean = false): MoviesState {
    val first = ExampleStates.movies.first()
    val movies = (1..count).map { first.copy(movie = MovieId(it.toLong()), name = first.name.copy(title = "Movie $it")) }
    return MoviesState(Content.MOVIES, emptyList(), movies, hasMore, language = null, languages = emptyList(), own = emptyList())
}

private fun nothing(content: Content) = MoviesState(content, emptyList(), emptyList(), hasMore = false, language = null, languages = emptyList(), own = emptyList())

/** The size of the TV frames, also for the tests that no check gives a size. */
@OptIn(ExperimentalTestApi::class)
@Composable
private fun AtTvSize(content: @Composable () -> Unit) =
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(960.dp, 540.dp))) { AppTheme(content) }

/** The screen with the closed menu, which the frame draws beside it. */
@Composable
private fun Screen(models: FakeViewModels, onMovie: (MovieId) -> Unit = {}, onMenu: () -> Unit = {}) = AtTvSize {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        MoviesScreen(models.moviesModel, onMovie, onMenu, {})
        SideMenu(open = false, withSettings = true, onMoviesPage = true, {}, {}, {}, {})
    }
}

/** The whole app, from Live TV into Movies by the side menu. */
@Composable
private fun Frame(models: FakeViewModels) = AtTvSize {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

/** Runs a layout check of which only the faults in [expected] may come out. */
private fun expectOnly(vararg expected: Regex, check: () -> Unit) {
    val message = try {
        check()
        return
    } catch (e: AssertionError) {
        e.message.orEmpty()
    }
    val faults = message.lines().drop(1)
    assertEquals(message, emptyList<String>(), faults.filterNot { fault -> expected.any { it.containsMatchIn(fault) } })
}

@OptIn(ExperimentalTestApi::class)
class MoviesScreenTest : ScreenChecks() {
    private fun ComposeUiTest.press(key: Key, times: Int = 1) {
        repeat(times) { onAllNodes(isFocused())[0].performKeyInput { pressKey(key) } }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.back() {
        runOnUiThread { checkNotNull(activity).onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun ComposeUiTest.focusedOn(number: Int) = onNodeWithTag("movie_$number").assertIsFocused()

    private fun models(state: MoviesState) = FakeViewModels().also {
        it.moviesModel.state.value = state
        it.appModel.start.value = StartScreen.LIVE_TV
        ExampleStates.frames.getValue("02d").setUp(it)
    }

    /** Left from the topics and again opens the menu of Live TV. */
    private fun ComposeUiTest.openMovies() {
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        onNodeWithTag("menu_movies").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }

    @Test
    fun theLayoutIsThatOfTheFrame() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("10").setUp(it) }
        // The rows of the cards do not say that their texts may be cut: the title by screens.md, the second line in en-XA.
        expectOnly(Regex("the text .* in `movie_\\d+` is cut off")) {
            checkLayout(Device.TV, "S05", states = listOf(ScreenState("10", "movies", longNames = null) { Screen(models) }))
        }
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        // N397 opens the model of the movie page, which S06 writes.
        checkNavigation(Device.TV, "S05", only = { it.id != "N397" }) { AppOnMovies() }
    }

    @Test
    fun theMenuStopsTheChannelAndReadsTheMoviesOnce() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(12))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        assertEquals(listOf("leave()"), models.liveTvModel.calls.filter { it == "leave()" })
        focusedOn(1)
        press(Key.DirectionCenter)
        onNodeWithTag("page:movie_page").assertExists()
        onNodeWithText("Not built yet").assertExists()
        back()
        focusedOn(1)
        assertEquals(listOf("open()"), models.moviesModel.calls.filter { it == "open()" })
    }

    @Test
    fun theFocusComesBackToTheSameCardFarDownTheList() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(300))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        repeat(20) { press(Key.DirectionDown) }
        press(Key.DirectionRight, 2)
        // Six cards in a row.
        focusedOn(123)
        press(Key.DirectionCenter)
        onNodeWithTag("page:movie_page").assertExists()
        back()
        focusedOn(123)
    }

    @Test
    fun backGoesToTheFirstCardAndThenToLiveTv() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(300))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        repeat(10) { press(Key.DirectionDown) }
        focusedOn(61)
        back()
        focusedOn(1)
        back()
        onNodeWithTag("page:live_tv").assertExists()
    }

    @Test
    fun theNextPageIsAskedForNearTheEndOnly() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        setContent { Screen(models) }
        waitForIdle()
        assertEquals(emptyList<String>(), models.moviesModel.calls)
        press(Key.DirectionDown, 1)
        repeat(8) { press(Key.DirectionDown) }
        assertEquals(listOf("showMore()"), models.moviesModel.calls)
    }

    @Test
    fun onlyTheFirstColumnOpensTheMenu() = runComposeUiTest {
        var menus = 0
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(20) }
        setContent { Screen(models, onMenu = { menus++ }) }
        waitForIdle()
        press(Key.DirectionRight)
        press(Key.DirectionLeft)
        assertEquals(0, menus)
        press(Key.DirectionDown)
        press(Key.DirectionLeft)
        assertEquals(1, menus)
    }

    private fun says(content: Content, message: String?) = runComposeUiTest {
        var menus = 0
        val models = FakeViewModels().also { it.moviesModel.state.value = nothing(content) }
        setContent { Screen(models, onMenu = { menus++ }) }
        waitForIdle()
        onNodeWithText("Movies").assertExists()
        if (message != null) onNodeWithText(message).assertExists()
        onNodeWithText("Recently added").assertDoesNotExist()
        press(Key.DirectionLeft)
        assertEquals(1, menus)
    }

    @Test
    fun whileReadingOnlyTheTitleShows() = says(Content.READING, null)

    @Test
    fun loadingIsSaid() = says(Content.LOADING, "Your movies are still loading. This can take a few minutes.")

    @Test
    fun failureIsSaid() = says(Content.FAILED, "Your movies could not be loaded. The app tries again by itself.")

    @Test
    fun noMoviesIsSaid() = says(Content.NONE, "Your provider has no movies.")

    @Test
    fun theWallThatArrivesTakesTheFocus() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = nothing(Content.LOADING) }
        setContent { Screen(models) }
        waitForIdle()
        models.moviesModel.state.value = wall(12)
        waitForIdle()
        focusedOn(1)
    }
}

private class AppOnMovies : AppUnderTest {
    private val models = FakeViewModels().also {
        ExampleStates.frames.getValue("10").setUp(it)
        ExampleStates.frames.getValue("02d").setUp(it)
        it.appModel.start.value = StartScreen.LIVE_TV
    }

    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        fun key(name: String) {
            hand.key(name)
            hand.compose.waitForIdle()
        }
        if (row.screen == "live_menu" && row.condition.isEmpty()) {
            key("key_left")
            key("key_left")
            return
        }
        key("key_left")
        key("key_left")
        hand.choose("menu_movies")
        hand.compose.waitForIdle()
        if (row.screen == "live_menu") key("key_left")
        if (row.condition == "Not on the first card") key("key_right")
    }

    /** The calls of all models in the order in which they were first seen: each model adds to the end. */
    private val seen = mutableListOf<String>()
    private val taken = IntArray(3)

    override fun calls(): List<String> {
        val sources = listOf(
            models.liveTvModel.calls, models.moviesModel.calls.map { "MoviesViewModel.$it" }, models.pinModel.calls.map { "PinViewModel.$it" },
        )
        sources.forEachIndexed { index, calls ->
            seen += calls.drop(taken[index])
            taken[index] = calls.size
        }
        return seen.toList()
    }

    override fun answer(row: ActionRow) = Unit
}
