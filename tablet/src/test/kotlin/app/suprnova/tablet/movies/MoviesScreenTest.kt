package app.suprnova.tablet.movies

import app.suprnova.tablet.frame.toLiveTv
import app.suprnova.core.screens.Page
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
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
import app.suprnova.core.common.MovieId
import app.suprnova.core.checks.LONG_NAME
import app.suprnova.core.storage.Place
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.StartScreen
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import app.suprnova.tablet.frame.MainNavigation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** [count] movies, numbered from 1, built from the first of the example. */
private fun wall(count: Int, hasMore: Boolean = false): MoviesState {
    val first = ExampleStates.movies.first()
    val movies = (1..count).map { first.copy(movie = MovieId(it.toLong()), name = first.name.copy(title = "Movie $it")) }
    return MoviesState(Content.MOVIES, emptyList(), movies, hasMore, language = null, languages = emptyList(), own = emptyList(), problem = null)
}

/** Two movies of "Continue watching", numbered from 201. */
private fun inProgress() = (1..2).map {
    val first = ExampleStates.inProgress.first()
    first.copy(card = first.card.copy(movie = MovieId(200L + it), name = first.card.name.copy(title = "Started $it")))
}

/** The screen inside the rail or the bar, as the frame shows it. */
@Composable
private fun Screen(models: FakeViewModels) = AppTheme {
    // The frame of the app paints the background.
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        MainNavigation(Page.MOVIES, withSettings = true, {}, {}, {}, {}) { MoviesScreen(models.moviesModel, models.features, {}, {}, {}, {}) }
    }
}

/** The whole app. */
@Composable
private fun Frame(models: FakeViewModels) {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class MoviesScreenTest : ScreenChecks() {
    private fun models(state: MoviesState) = FakeViewModels().also {
        it.moviesModel.state.value = state
    }

    private fun AndroidComposeUiTest<ComponentActivity>.back() {
        runOnUiThread { checkNotNull(activity).onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.tap(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun theLayoutIsThatOfTheFrame() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("T9").setUp(it) }
        val wall = ScreenState("T9", "movies", longNames = null) { Screen(models) }
        checkLayout(Device.TABLET, "S05", states = listOf(wall))
        checkLayout(Device.TABLET, "S09", states = listOf(wall))
        // The menu has no frame, so only the general checks apply to it.
        val menu = ScreenState("T9 languages", "movie_languages", longNames = null, open = { choose("language") }) { Screen(models) }
        checkLayout(Device.TABLET, task = null, screens = setOf("movie_languages"), states = listOf(menu))
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        // N396 starts on the sections of Settings, which the tablet does not draw yet.
        checkNavigation(Device.TABLET, "S05", only = { it.id != "N396" }) { AppOnMovies() }
        checkNavigation(Device.TABLET, "S09") { AppOnMovies() }
    }

    @Test
    fun continueWatchingIsThatOfTheFrameAlsoWithLongTitlesAndWithoutALength() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("T9").setUp(it) }
        val long = FakeViewModels().also { ExampleStates.frames.getValue("T9").setUp(it) }
        val state = long.moviesModel.state.value
        long.moviesModel.state.value = state.copy(
            continueWatching = state.continueWatching.map {
                it.copy(card = it.card.copy(name = it.card.name.copy(title = LONG_NAME)), place = Place(60_000, 0))
            },
        )
        val wall = ScreenState("T9", "movies", longNames = { Screen(long) }) { Screen(models) }
        checkLayout(Device.TABLET, "S08", screens = setOf("movies"), states = listOf(wall))
        checkNavigation(Device.TABLET, "S08", screens = setOf("movies")) { AppOnMovies() }
    }

    @Test
    fun continueWatchingShowsAboveTheWallAndGoesWithoutAMovie() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(12).copy(continueWatching = inProgress()))
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithTag("continue_1").assertIsDisplayed()
        onNodeWithText("Started 1").assertIsDisplayed()
        assertTrue(onNodeWithTag("continue_2").getBoundsInRoot().bottom < onNodeWithTag("movie_1").getBoundsInRoot().top)
        models.moviesModel.state.value = wall(12)
        waitForIdle()
        onNodeWithTag("continue_title").assertDoesNotExist()
        onNodeWithTag("movie_1").assertIsDisplayed()
    }

    @Test
    fun continueWatchingThatComesLaterDoesNotPushTheWallDown() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(60))
        setContent { Screen(models) }
        waitForIdle()
        val before = onNodeWithTag("movie_1").getBoundsInRoot()
        models.moviesModel.state.value = wall(60).copy(continueWatching = inProgress())
        waitForIdle()
        assertEquals(before, onNodeWithTag("movie_1").getBoundsInRoot())
        onNodeWithTag("list:movies").performScrollToIndex(0)
        onNodeWithTag("continue_1").assertIsDisplayed()
    }

    @Test
    fun backFromAPageTheScrolledWallStaysAlsoWhenContinueWatchingCame() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(300))
        setContent { Frame(models) }
        toLiveTv()
        tap("menu_movies")
        // The title of the wall is the item before the movies.
        onNodeWithTag("list:movies").performScrollToIndex(201)
        waitForIdle()
        val before = onNodeWithTag("movie_201").getBoundsInRoot()
        tap("movie_201")
        models.moviesModel.state.value = wall(300).copy(continueWatching = inProgress())
        back()
        assertEquals(before, onNodeWithTag("movie_201").getBoundsInRoot())
    }

    @Test
    fun anotherLanguageStartsAtTheTopOfItsList() = runAndroidComposeUiTest<ComponentActivity> {
        fun inLanguages(language: String?) = wall(300).copy(language = language, languages = listOf("de", "en"), own = listOf("en"))
        val models = models(inLanguages("en"))
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithTag("list:movies").performScrollToIndex(200)
        tap("language")
        onNodeWithTag("language_1").assertIsSelected()
        // English, all languages, German.
        tap("language_3")
        onNodeWithTag("screen:movie_languages").assertDoesNotExist()
        assertEquals(listOf("chooseLanguage(de)"), models.moviesModel.calls.filter { it.startsWith("choose") })
        // The old posters stay until the new ones are there.
        onNodeWithTag("movie_201").assertIsDisplayed()
        models.moviesModel.state.value = inLanguages("de")
        waitForIdle()
        onNodeWithText("German").assertIsDisplayed()
        onNodeWithTag("movie_1").assertIsDisplayed()
    }

    @Test
    fun thereIsNoButtonWithOneLanguage() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(12).copy(languages = listOf("en"), own = listOf("en")))
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithTag("language").assertDoesNotExist()
    }

    @Test
    fun theRailOpensMoviesStopsTheChannelAndComesBackToTheSamePlace() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(300))
        setContent { Frame(models) }
        toLiveTv()
        tap("menu_movies")
        onNodeWithTag("menu_movies").assertIsSelected()
        assertEquals(listOf("leave()"), models.liveTvModel.calls.filter { it == "leave()" })
        onNodeWithTag("list:movies").performScrollToIndex(200)
        waitForIdle()
        tap("movie_201")
        onNodeWithTag("page:movie_page").assertExists()
        onNodeWithTag("screen:movie_page").assertExists()
        back()
        onNodeWithTag("movie_201").assertIsDisplayed()
        assertEquals(listOf("open()"), models.moviesModel.calls.filter { it == "open()" })

        back()
        onNodeWithTag("page:home").assertExists()
        // A new visit reads again and starts at the top.
        tap("menu_movies")
        assertEquals(listOf("open()", "open()"), models.moviesModel.calls.filter { it == "open()" })
        onNodeWithTag("movie_1").assertIsDisplayed()
    }

    private fun columns(width: Int, height: Int, expected: Int, left: Int) = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(60))
        setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(width.dp, height.dp))) { Screen(models) }
        }
        waitForIdle()
        val first = onNodeWithTag("movie_1").getBoundsInRoot()
        val inFirstRow = (1..expected + 1).count { onNodeWithTag("movie_$it").getBoundsInRoot().top == first.top }
        assertEquals(expected, inFirstRow)
        assertTrue("starts at ${first.left}", kotlin.math.abs((first.left - left.dp).value) < 1)
    }

    @Test
    fun eightColumnsSideways() = columns(1280, 772, 8, 120)

    @Test
    fun fiveColumnsUpright() = columns(800, 1252, 5, 24)

    @Test
    fun theNextPageIsAskedForNearTheEndOnly() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(120, hasMore = true))
        setContent { Screen(models) }
        waitForIdle()
        assertEquals(emptyList<String>(), models.moviesModel.calls)
        onNodeWithTag("list:movies").performScrollToIndex(100)
        waitForIdle()
        assertEquals(listOf("showMore()"), models.moviesModel.calls)
    }

    @Test
    fun scrollingAcrossMovieInitialsShowsAndUpdatesTheLetterBubble() = runAndroidComposeUiTest<ComponentActivity> {
        val state = wall(120)
        val movies = state.movies.mapIndexed { index, movie ->
            movie.copy(name = movie.name.copy(title = if (index < 30) "Alpha $index" else "Beta $index"))
        }
        val models = models(state.copy(movies = movies))
        setContent { Screen(models) }
        waitForIdle()

        onNodeWithTag("list:movies").performScrollToIndex(40)
        onNodeWithTag("letter_bubble").assertIsDisplayed()
        onNodeWithText("B").assertIsDisplayed()

        onNodeWithTag("list:movies").performScrollToIndex(10)
        onNodeWithText("A").assertIsDisplayed()
    }

    private fun says(content: Content, message: String?) = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(MoviesState(content, emptyList(), emptyList(), hasMore = false, language = null, languages = emptyList(), own = emptyList(), problem = null))
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithTag("title").assertIsDisplayed()
        if (message != null) onNodeWithText(message).assertIsDisplayed()
        onNodeWithText("Recently added").assertDoesNotExist()
    }

    @Test
    fun whileReadingOnlyTheTitleShows() = says(Content.READING, null)

    @Test
    fun loadingIsSaid() = says(Content.LOADING, "Your movies are still loading. This can take a few minutes.")

    @Test
    fun failureIsSaid() = says(Content.FAILED, "Your movies could not be loaded. The app tries again by itself.")

    @Test
    fun noMoviesIsSaid() = says(Content.NONE, "Your provider has no movies.")
}

private class AppOnMovies : AppUnderTest {
    private val models = FakeViewModels().also {
        ExampleStates.frames.getValue("T9").setUp(it)
    }

    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        if (row.screen == "live_grid") return hand.compose.toLiveTv()
        hand.choose("menu_movies")
        hand.compose.waitForIdle()
        if (row.screen == "movie_languages") {
            hand.choose("language")
            hand.compose.waitForIdle()
        }
    }

    /** The calls of all models in the order in which they were first seen: each model adds to the end. */
    private val seen = mutableListOf<String>()
    private val taken = IntArray(4)

    override fun calls(): List<String> {
        val sources = listOf(
            models.liveTvModel.calls, models.moviesModel.calls.map { "MoviesViewModel.$it" },
            models.moviePageModel.calls.map { "MoviePageViewModel.$it" }, models.pinModel.calls.map { "PinViewModel.$it" },
        )
        sources.forEachIndexed { index, calls ->
            seen += calls.drop(taken[index])
            taken[index] = calls.size
        }
        return seen.toList()
    }

    override fun answer(row: ActionRow) = Unit
}
