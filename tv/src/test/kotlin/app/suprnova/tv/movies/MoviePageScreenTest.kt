package app.suprnova.tv.movies

import app.suprnova.tv.frame.toLiveTv
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import app.suprnova.core.R
import app.suprnova.core.catalog.MovieName
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Message
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.MoviePageState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.storage.Place
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.FakeVideoArea
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
@Composable
private fun TvSize(content: @Composable () -> Unit) =
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(960.dp, 540.dp))) { AppTheme(content) }

@Composable
private fun PageOnly(models: FakeViewModels) = TvSize {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { MoviePageScreen(models.moviePageModel, {}, {}) }
}

private fun example() = ExampleStates.moviePage()

/** A page with [state]. */
private fun page(state: MoviePageState) = FakeViewModels().also { it.moviePageModel.state.value = state }

/** The whole app, ready to go from Live TV to Movies, with the page of a movie that has a long plot. */
private fun appModels() = FakeViewModels().also {
    ExampleStates.frames.getValue("10").setUp(it)
    ExampleStates.frames.getValue("02d").setUp(it)
    ExampleStates.frames.getValue("04").setUp(it)
    // The wall without "Continue watching" and a page without a saved place. `theSavedPlace...` has both.
    it.moviesModel.state.value = it.moviesModel.state.value.copy(continueWatching = emptyList())
    it.moviePageModel.state.value = it.moviePageModel.state.value.copy(place = null)
}

@Composable
private fun Frame(models: FakeViewModels) = TvSize {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class MoviePageScreenTest : ScreenChecks() {
    private fun ComposeUiTest.press(key: Key, times: Int = 1) {
        repeat(times) { onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) } }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.back() {
        runOnUiThread { checkNotNull(activity).onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun ComposeUiTest.textOf(tag: String): String? = onAllNodes(androidx.compose.ui.test.hasTestTag(tag))
        .fetchSemanticsNodes().singleOrNull()?.config?.getOrNull(SemanticsProperties.Text)?.joinToString()

    @Test
    fun theLayoutIsThatOfTheFrame() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("04").setUp(it) }
        checkLayout(Device.TV, "S06", states = listOf(ScreenState("04", "movie_page", longNames = null) { PageOnly(models) }))
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TV, "S06") { AppOnMoviePage() }
    }

    @Test
    fun playLeadsToThePlayer() {
        checkNavigation(Device.TV, "S07", screens = setOf("movie_page")) { AppOnMoviePage() }
    }

    @Test
    fun theButtonsOfASavedPlaceAreThoseOfTheFrame() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("04").setUp(it) }
        checkLayout(Device.TV, "S08", screens = setOf("movie_page"), states = listOf(ScreenState("04", "movie_page", longNames = null) { PageOnly(models) }))
        checkNavigation(Device.TV, "S08", screens = setOf("movie_page")) { AppOnMoviePage(withPlace = true) }
    }

    @Test
    fun aPlaceThatArrivesOrGoesLeavesTheFocusOnTheFirstButton() = runAndroidComposeUiTest<ComponentActivity> {
        val models = page(example())
        setContent { PageOnly(models) }
        waitForIdle()
        fun show(place: Place?) {
            models.moviePageModel.state.value = example().copy(place = place)
            waitForIdle()
        }
        onNodeWithTag("play").assertIsFocused()
        onNodeWithTag("from_start").assertDoesNotExist()

        show(ExampleStates.place)
        onNodeWithTag("resume").assertIsFocused()
        assertEquals("Resume  ·  48 min left", textOf("resume"))
        press(Key.DirectionRight)
        onNodeWithTag("from_start").assertIsFocused()

        // Watched on: the text follows, and the focus stays.
        show(Place(100 * 60_000L, 110 * 60_000L))
        assertEquals("Resume  ·  10 min left", textOf("resume"))
        onNodeWithTag("from_start").assertIsFocused()

        show(Place(100 * 60_000L, 0))
        assertEquals("Resume", textOf("resume"))

        show(null)
        onNodeWithTag("play").assertIsFocused()
    }

    @Test
    fun okShowsAllOfALongPlotAndBackReturnsToTheSameCard() = runAndroidComposeUiTest<ComponentActivity> {
        val models = appModels()
        setContent { Frame(models) }
        waitForIdle()
        toLiveTv()
        press(Key.DirectionLeft, 2)
        onNodeWithTag("menu_movies").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        press(Key.DirectionRight, 4)
        press(Key.DirectionCenter)
        assertEquals(listOf("open(MovieId(value=5))"), models.moviePageModel.calls)
        onNodeWithTag("play").assertIsFocused()
        press(Key.DirectionUp)
        onNodeWithTag("plot").assertIsFocused()
        val short = onNodeWithTag("plot").getUnclippedBoundsInRoot().height
        val cast = onNodeWithTag("cast").getUnclippedBoundsInRoot().top
        press(Key.DirectionCenter)
        onNodeWithTag("plot").assertIsFocused()
        val all = onNodeWithTag("plot").getUnclippedBoundsInRoot().height
        assertTrue("$all after $short", all > short)
        // What is below moves down by as much.
        assertEquals((all - short).value, (onNodeWithTag("cast").getUnclippedBoundsInRoot().top - cast).value, 1f)
        back()
        onNodeWithTag("movie_5").assertIsFocused()
    }

    @Test
    fun aPlotThatIsHigherThanTheScreenScrolls() = runComposeUiTest {
        val long = "A sentence about the harbor and its boats. ".repeat(60)
        setContent { PageOnly(page(ExampleStates.moviePage(long))) }
        waitForIdle()
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        val top = onNodeWithTag("plot").getUnclippedBoundsInRoot().top
        press(Key.DirectionDown, 10)
        assertTrue(onNodeWithTag("plot").getUnclippedBoundsInRoot().top < top)
        onNodeWithTag("cast").assertIsDisplayed()
        press(Key.DirectionUp, 10)
        assertEquals(top, onNodeWithTag("plot").getUnclippedBoundsInRoot().top)
    }

    @Test
    fun aShortPlotTakesNoFocusAndPlayKeepsIt() = runComposeUiTest {
        setContent { PageOnly(page(example())) }
        waitForIdle()
        onNodeWithTag("play").assertIsFocused()
        press(Key.DirectionUp)
        onNodeWithTag("play").assertIsFocused()
    }

    @Test
    fun playShowsBeforeTheDetailsAndKeepsTheFocusWhenTheyCome() = runComposeUiTest {
        val full = appModels().moviePageModel.state.value
        val models = page(full.copy(details = null, reading = true))
        setContent { PageOnly(models) }
        waitForIdle()
        onNodeWithTag("play").assertIsFocused()
        models.moviePageModel.state.value = full
        waitForIdle()
        onNodeWithTag("play").assertIsFocused()
        models.moviePageModel.state.value = MoviePageState(null, null, reading = false, problem = null)
        waitForIdle()
        onNodeWithTag("play").assertDoesNotExist()
    }

    @Test
    fun everyMissingFactIsLeftOutWithItsDot() = runComposeUiTest {
        val full = example().let { it.copy(card = it.card!!.copy(name = MovieName("Paper Harbor", "4K", null, "Cut"))) }
        val card = full.card!!
        val told = full.details!!
        val models = page(full)
        setContent { PageOnly(models) }
        fun facts(state: MoviePageState): String? {
            models.moviePageModel.state.value = state
            waitForIdle()
            return textOf("facts")
        }
        fun line(vararg parts: String) = parts.joinToString("  ·  ")
        assertEquals(line("2024", "Drama, Mystery", "1 h 50 min", "7.4", "4K", "Cut"), facts(full))
        // What the details do not say comes from the list.
        assertEquals(line("2024", "Drama, Mystery", "1 h 50 min", "7.4", "4K", "Cut"), facts(full.copy(details = told.copy(year = null))))
        assertEquals(line("2024", "Drama", "1 h 50 min", "7.4", "4K", "Cut"), facts(full.copy(details = told.copy(genre = null))))
        assertEquals(line("2024", "Drama, Mystery", "1 h 50 min", "7.0", "4K", "Cut"), facts(full.copy(details = told.copy(rating = null))))
        val bare = card.copy(year = null, genre = null, rating = null, name = MovieName("Paper Harbor", null, null, null))
        fun without(details: MovieDetails) = facts(full.copy(card = bare, details = details))
        assertEquals(line("Drama, Mystery", "1 h 50 min", "7.4"), without(told.copy(year = null)))
        assertEquals(line("2024", "1 h 50 min", "7.4"), without(told.copy(genre = null)))
        assertEquals(line("2024", "Drama, Mystery", "7.4"), without(told.copy(seconds = null)))
        assertEquals(line("2024", "Drama, Mystery", "1 h 50 min"), without(told.copy(rating = null)))
        assertEquals(line("2024", "Drama, Mystery", "1 h 50 min"), without(told.copy(rating = 0.0)))
        assertEquals(line("2024", "Drama, Mystery", "7.4"), without(told.copy(seconds = 10)))
        assertEquals(line("2024", "Drama, Mystery", "2 h", "7.4"), without(told.copy(seconds = 7200)))
        assertEquals(line("2024", "Drama, Mystery", "45 min", "7.4"), without(told.copy(seconds = 2700)))
        assertEquals(null, facts(MoviePageState(bare, null, reading = false, problem = null)))
        onNodeWithTag("plot").assertDoesNotExist()
        onNodeWithTag("cast").assertDoesNotExist()
        onNodeWithTag("problem").assertDoesNotExist()
        onNodeWithTag("progress").assertDoesNotExist()
        assertEquals("Paper Harbor", textOf("title"))
        facts(full.copy(details = told.copy(plot = null)))
        onNodeWithTag("plot").assertDoesNotExist()
        onNodeWithTag("cast").assertExists()
        facts(full.copy(details = told.copy(cast = null)))
        onNodeWithTag("cast").assertDoesNotExist()
    }

    @Test
    fun aRequestAFailureAndAMovieThatIsGoneShow() = runAndroidComposeUiTest<ComponentActivity> {
        val card = example().card
        val models = page(MoviePageState(card, null, reading = true, problem = null))
        setContent { PageOnly(models) }
        waitForIdle()
        onNodeWithTag("progress").assertExists()
        fun show(state: MoviePageState) {
            models.moviePageModel.state.value = state
            waitForIdle()
        }
        fun text(id: Int) = checkNotNull(activity).getString(id)
        show(MoviePageState(card, null, reading = false, problem = Message(R.string.movie_page_failed)))
        onNodeWithTag("progress").assertDoesNotExist()
        assertEquals(text(R.string.movie_page_failed), textOf("problem"))
        show(MoviePageState(null, null, reading = false, problem = null))
        assertEquals(text(R.string.movie_page_gone), textOf("message"))
        onNodeWithTag("title").assertDoesNotExist()
    }
}

/** The app on the page of the first movie. */
private class AppOnMoviePage(withPlace: Boolean = false) : AppUnderTest {
    private val models = appModels().also {
        if (withPlace) it.moviePageModel.state.value = it.moviePageModel.state.value.copy(place = ExampleStates.place)
    }
    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        fun step(action: () -> Unit) {
            action()
            hand.compose.waitForIdle()
        }
        step { hand.key("key_left") }
        step { hand.key("key_left") }
        step { hand.choose("menu_movies") }
        step { hand.choose("movie_1") }
    }

    /** The calls of the models that the page and the wall behind it use, each added where it is first seen. */
    private val seen = mutableListOf<String>()
    private val taken = IntArray(2)

    override fun calls(): List<String> {
        listOf(models.moviesModel.calls.map { "MoviesViewModel.$it" }, models.moviePageModel.calls.map { "MoviePageViewModel.$it" })
            .forEachIndexed { index, calls ->
                seen += calls.drop(taken[index])
                taken[index] = calls.size
            }
        return seen.toList()
    }

    override fun answer(row: ActionRow) {
        models.moviePlayerModel.state.value = ExampleStates.moviePlayer(TitleState.Loading(ExampleStates.playedMovie), controlsVisible = false)
    }
}
