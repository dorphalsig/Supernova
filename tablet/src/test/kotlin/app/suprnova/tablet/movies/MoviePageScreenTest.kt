package app.suprnova.tablet.movies

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotDisplayed
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Message
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.MoviePageState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.storage.Place
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

@Composable
private fun PageOnly(models: FakeViewModels) = AppTheme {
    // The frame of the app paints the background.
    Box(Modifier.fillMaxSize().background(AppColors.Background)) { MoviePageScreen(models.moviePageModel, {}, {}) }
}

/** A page with [state]. */
private fun page(state: MoviePageState) = FakeViewModels().also { it.moviePageModel.state.value = state }

/** The whole app, ready to go from Live TV to Movies and to the page of a movie. */
private fun appModels() = FakeViewModels().also {
    ExampleStates.frames.getValue("T9").setUp(it)
    ExampleStates.frames.getValue("T3").setUp(it)
    // A page without a saved place. `theButtonsOfASavedPlace...` has one.
    it.moviePageModel.state.value = it.moviePageModel.state.value.copy(place = null)
}

@Composable
private fun Frame(models: FakeViewModels) {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class MoviePageScreenTest : ScreenChecks() {
    private fun AndroidComposeUiTest<ComponentActivity>.tap(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun theLayoutIsThatOfTheFrames() {
        val states = listOf("T3", "P2").map { frame ->
            val models = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }
            ScreenState(frame, "movie_page", longNames = null) { PageOnly(models) }
        }
        checkLayout(Device.TABLET, "S06", states = states)
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TABLET, "S06") { AppOnMoviePage() }
        checkNavigation(Device.TABLET, "S07", setOf("movie_page")) { AppOnMoviePage() }
    }

    @Test
    fun theButtonsOfASavedPlaceAreThoseOfTheFrames() {
        val states = listOf("T3", "P2").map { frame ->
            val models = FakeViewModels().also { ExampleStates.frames.getValue(frame).setUp(it) }
            ScreenState(frame, "movie_page", longNames = null) { PageOnly(models) }
        }
        checkLayout(Device.TABLET, "S08", screens = setOf("movie_page"), states = states)
        checkNavigation(Device.TABLET, "S08", screens = setOf("movie_page")) { AppOnMoviePage(withPlace = true) }
    }

    @Test
    fun theButtonsFollowThePlace() = runAndroidComposeUiTest<ComponentActivity> {
        val example = ExampleStates.moviePage()
        val models = page(example)
        setContent { PageOnly(models) }
        waitForIdle()
        fun show(place: Place?) {
            models.moviePageModel.state.value = example.copy(place = place)
            waitForIdle()
        }
        onNodeWithTag("play").assertTextEquals("Play")
        onNodeWithTag("from_start").assertDoesNotExist()
        show(ExampleStates.place)
        onNodeWithTag("play").assertDoesNotExist()
        onNodeWithTag("resume").assertTextEquals("Resume  ·  48 min left")
        onNodeWithTag("from_start").assertTextEquals("Start from the beginning")
        show(Place(100 * 60_000L, 0))
        onNodeWithTag("resume").assertTextEquals("Resume")
        show(null)
        onNodeWithTag("play").assertTextEquals("Play")
    }

    @Test
    fun aLongPlotShowsInFullAndThePageScrolls() = runAndroidComposeUiTest<ComponentActivity> {
        val long = "A sentence about the harbor and its boats. ".repeat(60)
        val models = page(ExampleStates.moviePage(long))
        setContent { PageOnly(models) }
        waitForIdle()
        val height = onNodeWithTag("plot").getUnclippedBoundsInRoot().let { it.bottom - it.top }
        // 60 sentences are far more than the three lines of the TV.
        assertTrue("$height", height > 200.dp)
        onNodeWithTag("cast").assertIsNotDisplayed()
        onNodeWithTag("cast").performScrollTo().assertIsDisplayed()
        onNodeWithTag("back").assertIsDisplayed()
    }

    @Test
    fun turningTheTabletKeepsTheMovie() = runAndroidComposeUiTest<ComponentActivity> {
        val models = appModels()
        var size by mutableStateOf(DpSize(1280.dp, 772.dp))
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { Frame(models) } }
        waitForIdle()
        tap("menu_movies")
        tap("movie_1")
        fun posterIsBesideTheTitle() =
            onNodeWithTag("poster").getUnclippedBoundsInRoot().right <= onNodeWithTag("title").getUnclippedBoundsInRoot().left
        assertTrue(posterIsBesideTheTitle())
        size = DpSize(600.dp, 932.dp)
        waitForIdle()
        assertTrue(!posterIsBesideTheTitle())
        onNodeWithTag("title").assertTextEquals("Paper Harbor")
        assertEquals(listOf("open(MovieId(value=1))"), models.moviePageModel.calls)
    }

    @Test
    fun aRequestAFailureAMissingPartAndAMovieThatIsGoneShow() = runAndroidComposeUiTest<ComponentActivity> {
        val example = ExampleStates.moviePage()
        val card = example.card
        val models = page(MoviePageState(card, null, reading = true, problem = null))
        setContent { PageOnly(models) }
        waitForIdle()
        fun show(state: MoviePageState) {
            models.moviePageModel.state.value = state
            waitForIdle()
        }
        fun text(id: Int) = checkNotNull(activity).getString(id)
        onNodeWithTag("progress").assertExists()
        show(MoviePageState(card, null, reading = false, problem = Message(R.string.movie_page_failed)))
        onNodeWithTag("progress").assertDoesNotExist()
        onNodeWithTag("problem").assertTextEquals(text(R.string.movie_page_failed))
        show(example.copy(details = example.details!!.copy(plot = null, cast = null)))
        onNodeWithTag("plot").assertDoesNotExist()
        onNodeWithTag("cast").assertDoesNotExist()
        onNodeWithTag("problem").assertDoesNotExist()
        onNodeWithTag("facts").assertExists()
        show(MoviePageState(null, null, reading = false, problem = null))
        onNodeWithTag("message").assertTextEquals(text(R.string.movie_page_gone))
        onNodeWithTag("title").assertDoesNotExist()
        onNodeWithTag("back").assertIsDisplayed()
    }
}

/** The app on the page of the first movie. */
private class AppOnMoviePage(withPlace: Boolean = false) : AppUnderTest {
    private val models = appModels().also {
        if (withPlace) it.moviePageModel.state.value = it.moviePageModel.state.value.copy(place = ExampleStates.place)
    }
    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        hand.choose("menu_movies")
        hand.compose.waitForIdle()
        hand.choose("movie_1")
        hand.compose.waitForIdle()
    }

    /** The calls of the models of the page and of the wall behind it, each added where it is first seen. */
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

    override fun answer(row: ActionRow) = Unit
}
