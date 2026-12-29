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
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import app.suprnova.core.screens.Page
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.MovieId
import android.content.pm.PackageManager
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import app.suprnova.core.checks.LONG_NAME
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.Place
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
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
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.annotation.Config

/** [count] movies, numbered from 1, built from the first of the example. */
private fun wall(count: Int, hasMore: Boolean = false): MoviesState {
    val first = ExampleStates.movies.first()
    val movies = (1..count).map { first.copy(movie = MovieId(it.toLong()), name = first.name.copy(title = "Movie $it")) }
    return MoviesState(Content.MOVIES, emptyList(), movies, hasMore, language = null, languages = emptyList(), own = emptyList(), problem = null)
}

private fun nothing(content: Content) = MoviesState(content, emptyList(), emptyList(), hasMore = false, language = null, languages = emptyList(), own = emptyList(), problem = null)

/** [count] movies of "Continue watching", numbered from 201, half watched. */
private fun inProgress(vararg numbers: Int = intArrayOf(1, 2, 3)): List<MovieInProgress> {
    val first = ExampleStates.inProgress.first()
    return numbers.map {
        val card = first.card.copy(movie = MovieId(200L + it), name = first.card.name.copy(title = "Started $it"))
        first.copy(card = card)
    }
}

/** The presses before which a page arrives: some rows late, one row late, and two pages at once. */
private val PAGE_AT = setOf(14, 21, 35, 36)

/** The size of the TV frames, also for the tests that no check gives a size. */
@OptIn(ExperimentalTestApi::class)
@Composable
private fun AtTvSize(content: @Composable () -> Unit) =
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(960.dp, 540.dp))) { AppTheme(content) }

/** The screen with the closed menu, which the frame draws beside it. */
@Composable
private fun Screen(models: FakeViewModels, onMovie: (MovieId) -> Unit = {}, onMenu: () -> Unit = {}) = AtTvSize {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        MoviesScreen(models.moviesModel, models.features, onMovie, {}, onMenu, {})
        SideMenu(open = false, withSettings = true, page = Page.MOVIES, {}, {}, {}, {}, {})
    }
}

/** The whole app, from Live TV into Movies by the side menu. */
@Composable
private fun Frame(models: FakeViewModels) = AtTvSize {
    CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models) }
}

@OptIn(ExperimentalTestApi::class)
class MoviesScreenTest : ScreenChecks() {
    private fun ComposeUiTest.press(key: Key, times: Int = 1) {
        // The last one, because the screen keeps its focus while the window of the list is open.
        repeat(times) { onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) } }
        waitForIdle()
    }

    private fun AndroidComposeUiTest<ComponentActivity>.back() {
        runOnUiThread { checkNotNull(activity).onBackPressedDispatcher.onBackPressed() }
        waitForIdle()
    }

    private fun ComposeUiTest.focusedOn(number: Int) = onNodeWithTag("movie_$number").assertIsFocused()

    private fun models(state: MoviesState) = FakeViewModels().also {
        it.moviesModel.state.value = state
        ExampleStates.frames.getValue("02d").setUp(it)
    }

    /** Left from the topics and again opens the menu of Live TV. */
    private fun ComposeUiTest.openMovies() {
        toLiveTv()
        press(Key.DirectionLeft)
        press(Key.DirectionLeft)
        onNodeWithTag("menu_movies").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
    }

    @Test
    fun theLayoutIsThatOfTheFrame() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("10").setUp(it) }
        val wall = ScreenState("10", "movies", longNames = null) { Screen(models) }
        checkLayout(Device.TV, "S05", states = listOf(wall))
        val list = ScreenState("10c", "movie_languages", longNames = null, open = { choose("language") }) { Screen(models) }
        checkLayout(Device.TV, "S09", states = listOf(wall, list))
    }

    /** As on a TV, where the focused card is scrolled towards the upper third, so that the rows around it are there. */
    private fun asOnTv() = shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)

    private fun ComposeUiTest.onRail(number: Int) = onNodeWithTag("continue_$number").assertIsFocused().assertIsDisplayed()

    private fun ComposeUiTest.set(models: FakeViewModels, state: MoviesState) {
        models.moviesModel.state.value = state
        waitForIdle()
    }

    @Test
    fun continueWatchingIsThatOfTheFrameAlsoWithLongTitlesAndWithoutALength() {
        val models = FakeViewModels().also { ExampleStates.frames.getValue("10").setUp(it) }
        val long = FakeViewModels().also { ExampleStates.frames.getValue("10").setUp(it) }
        val state = long.moviesModel.state.value
        long.moviesModel.state.value = state.copy(
            continueWatching = state.continueWatching.map {
                it.copy(card = it.card.copy(name = it.card.name.copy(title = LONG_NAME)), place = Place(60_000, 0))
            },
        )
        checkLayout(Device.TV, "S08", screens = setOf("movies"), states = listOf(ScreenState("10", "movies", longNames = { Screen(long) }) { Screen(models) }))
        checkNavigation(Device.TV, "S08", screens = setOf("movies")) { AppOnMovies() }
    }

    @Test
    fun theFocusBeginsOnContinueWatchingAndTheKeysLeadThroughThePage() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        val models = FakeViewModels().also { it.moviesModel.state.value = inLanguages(20).copy(continueWatching = inProgress()) }
        var menus = 0
        var left = 0
        setContent {
            AtTvSize { MoviesScreen(models.moviesModel, models.features, {}, {}, { menus++ }, { left++ }) }
        }
        waitForIdle()
        onRail(1)
        press(Key.DirectionRight, 5)
        onRail(3)
        back()
        onRail(1)
        press(Key.DirectionDown)
        focusedOn(1)
        press(Key.DirectionRight)
        press(Key.DirectionDown, 2)
        press(Key.DirectionUp, 2)
        focusedOn(2)
        press(Key.DirectionUp)
        onRail(1)
        onNodeWithTag("continue_title").assertIsDisplayed()
        press(Key.DirectionUp)
        focused("language")
        press(Key.DirectionDown)
        onRail(1)
        press(Key.DirectionLeft)
        assertEquals(1, menus)
        // Back goes from a movie of the wall to the first card of the page, and from there leaves.
        press(Key.DirectionDown)
        back()
        onRail(1)
        assertEquals(0, left)
        back()
        assertEquals(1, left)
    }

    @Test
    fun aMovieThatMovesOrGoesTakesTheFocusAlongAndTheLastOneLeavesItOnTheWall() = runComposeUiTest {
        asOnTv()
        val state = wall(10).copy(continueWatching = inProgress())
        val models = FakeViewModels().also { it.moviesModel.state.value = state }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionRight, 2)
        onRail(3)
        set(models, state.copy(continueWatching = inProgress(3, 1, 2)))
        onRail(1)
        set(models, state.copy(continueWatching = inProgress(1, 2)))
        onRail(1)
        press(Key.DirectionRight)
        set(models, state.copy(continueWatching = inProgress(1)))
        onRail(1)
        set(models, state.copy(continueWatching = emptyList()))
        focusedOn(1)
    }

    @Test
    fun continueWatchingThatComesLaterWaitsAboveTheWall() = runComposeUiTest {
        asOnTv()
        val state = wall(10)
        val models = FakeViewModels().also { it.moviesModel.state.value = state }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionRight)
        val before = onNodeWithTag("movie_2").getUnclippedBoundsInRoot()
        set(models, state.copy(continueWatching = inProgress()))
        focusedOn(2)
        assertEquals(before, onNodeWithTag("movie_2").getUnclippedBoundsInRoot())
        press(Key.DirectionUp)
        onRail(1)
        press(Key.DirectionDown)
        focusedOn(2)
    }

    @Test
    fun backFromAPageTheFocusIsOnTheSameCardAlsoWhenItMovedOrIsGone() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        val state = wall(10).copy(continueWatching = inProgress())
        val models = models(state)
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        onRail(1)
        press(Key.DirectionRight, 2)
        press(Key.DirectionCenter)
        assertEquals("open(MovieId(value=203))", models.moviePageModel.calls.last())
        // Watched: it is the first one now.
        set(models, state.copy(continueWatching = inProgress(3, 1, 2)))
        back()
        onRail(1)

        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        // Watched to the end: the next one took its place.
        set(models, state.copy(continueWatching = inProgress(3, 2)))
        back()
        onRail(2)

        press(Key.DirectionCenter)
        set(models, state.copy(continueWatching = emptyList()))
        back()
        focusedOn(1)

        // From a movie of the wall, the first place of which is saved, back to the same movie.
        press(Key.DirectionRight)
        press(Key.DirectionCenter)
        set(models, state)
        back()
        focusedOn(2)
        onNodeWithTag("movie_2").assertIsDisplayed()
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TV, "S05") { AppOnMovies() }
        checkNavigation(Device.TV, "S09") { AppOnMovies() }
    }

    /** [count] movies in English, of which there is also a list in German and one in French. */
    private fun inLanguages(count: Int, language: String? = "en") =
        wall(count).copy(language = language, languages = listOf("de", "en", "fr", ""), own = listOf("en"))

    private fun ComposeUiTest.focused(tag: String) = onNodeWithTag(tag).assertIsFocused()

    @Test
    fun upFromTheFirstRowLeadsToTheButtonAndDownBackToTheCard() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = inLanguages(40) }
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithText("English").assertExists()
        press(Key.DirectionRight, 3)
        press(Key.DirectionDown)
        press(Key.DirectionUp)
        focusedOn(4)
        press(Key.DirectionUp)
        focused("language")
        press(Key.DirectionDown)
        focusedOn(4)
    }

    @Test
    fun theListOpensOnTheChosenRowAndLeftClosesItWithoutAChange() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(inLanguages(12, language = "fr"))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        // English, all languages, French, German, not stated.
        focused("language_3")
        press(Key.DirectionLeft)
        onNodeWithTag("screen:movie_languages").assertDoesNotExist()
        focused("language")
        // Back is a row of actions.csv.
        assertEquals(emptyList<String>(), models.moviesModel.calls.filter { it.startsWith("choose") })
    }

    @Test
    fun afterAChoiceTheNewListStartsAtItsTopWithTheFocus() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(inLanguages(300))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        repeat(10) { press(Key.DirectionDown) }
        repeat(11) { press(Key.DirectionUp) }
        focused("language")
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        assertEquals(listOf("chooseLanguage(null)"), models.moviesModel.calls.filter { it.startsWith("choose") })
        focusedOn(1)
        repeat(5) { press(Key.DirectionDown) }
        // The new list arrives later.
        models.moviesModel.state.value = inLanguages(300, language = null)
        waitForIdle()
        onNodeWithText("All languages").assertExists()
        focusedOn(1)
    }

    /** Other movies than those of [wall], as another language or a further read of the first page brings them. */
    private fun MoviesState.withOtherMovies() = copy(movies = movies.map { it.copy(movie = MovieId(it.movie.value + 1_000)) })

    /** Below Android 9 the system gives the focus to the button when the card with the focus goes. */
    private fun afterAChoiceTheFocusIsOnTheFirstCardWheneverTheListArrives() {
        for (withNextPage in listOf(false, true)) for (frames in 0..10) runAndroidComposeUiTest<ComponentActivity> {
            val models = models(inLanguages(60))
            setContent { Frame(models) }
            waitForIdle()
            openMovies()
            press(Key.DirectionUp)
            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            mainClock.autoAdvance = false
            onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
            repeat(frames) { mainClock.advanceTimeByFrame() }
            models.moviesModel.state.value = inLanguages(60, language = null).withOtherMovies()
            if (withNextPage) {
                mainClock.advanceTimeByFrame()
                models.moviesModel.state.value = inLanguages(120, language = null).withOtherMovies()
            }
            mainClock.autoAdvance = true
            waitForIdle()
            onNodeWithText("All languages").assertExists()
            assertEquals("after $frames frames, next page: $withNextPage", listOf("movie_1"), focusedTags())
        }
    }

    private fun ComposeUiTest.focusedTags() =
        onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.TestTag) }

    @Test
    @Config(sdk = [26])
    fun afterAChoiceTheFocusIsOnTheFirstCardOnAndroid8() = afterAChoiceTheFocusIsOnTheFirstCardWheneverTheListArrives()

    @Test
    fun afterAChoiceTheFocusIsOnTheFirstCardOnAndroid15() = afterAChoiceTheFocusIsOnTheFirstCardWheneverTheListArrives()

    /** While the movies load for the first time, the first page is read again, and newer movies can push out the card with the focus. */
    private fun theFocusGoesToTheFirstCardIfItsCardIsGone() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = inLanguages(60) }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown, 4)
        focusedOn(25)
        models.moviesModel.state.value = inLanguages(60).withOtherMovies()
        waitForIdle()
        assertEquals(listOf("movie_1"), focusedTags())
        press(Key.DirectionDown)
        focusedOn(7)
    }

    @Test
    @Config(sdk = [26])
    fun theFocusGoesToTheFirstCardIfItsCardIsGoneOnAndroid8() = theFocusGoesToTheFirstCardIfItsCardIsGone()

    @Test
    fun theFocusGoesToTheFirstCardIfItsCardIsGoneOnAndroid15() = theFocusGoesToTheFirstCardIfItsCardIsGone()

    private fun aNewListLeavesTheFocusInTheMenuThatWasOpenedFromACard() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(inLanguages(60))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionDown, 2)
        press(Key.DirectionLeft)
        focused("menu_movies")
        models.moviesModel.state.value = inLanguages(60).withOtherMovies()
        waitForIdle()
        focused("menu_movies")
        models.moviesModel.state.value = inLanguages(60, language = "de")
        waitForIdle()
        focused("menu_movies")
        press(Key.DirectionRight)
        focusedOn(1)
    }

    @Test
    @Config(sdk = [26])
    fun aNewListLeavesTheFocusInTheMenuOnAndroid8() = aNewListLeavesTheFocusInTheMenuThatWasOpenedFromACard()

    @Test
    fun aNewListLeavesTheFocusInTheMenuOnAndroid15() = aNewListLeavesTheFocusInTheMenuThatWasOpenedFromACard()

    @Test
    fun aLanguageThatChangesByItselfLeavesTheFocusOnTheButtonAndInTheMenu() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(inLanguages(60, language = null))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionUp)
        focused("language")
        models.moviesModel.state.value = inLanguages(60)
        waitForIdle()
        focused("language")
        press(Key.DirectionLeft)
        focused("menu_movies")
        models.moviesModel.state.value = inLanguages(60, language = "de")
        waitForIdle()
        focused("menu_movies")
        press(Key.DirectionRight)
        focused("language")
    }

    @Test
    fun thereIsNoButtonWithOneLanguage() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(12).copy(languages = listOf("en"), own = listOf("en")) }
        setContent { Screen(models) }
        waitForIdle()
        onNodeWithTag("language").assertDoesNotExist()
        press(Key.DirectionUp)
        focusedOn(1)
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
    fun backGoesToTheFirstCardAndThenHome() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(300))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        repeat(10) { press(Key.DirectionDown) }
        focusedOn(61)
        back()
        focusedOn(1)
        back()
        onNodeWithTag("page:home").assertExists()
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

    /** A fast remote can reach the last row while the next page is still being read. */
    @Test
    fun downInTheLastRowGoesOnWhenTheNextPageArrives() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        setContent { Screen(models) }
        waitForIdle()
        // Row 10 is the last one, so two of the presses have no row yet.
        press(Key.DirectionDown, 11)
        focusedOn(55)
        models.moviesModel.state.value = wall(120, hasMore = true)
        waitForIdle()
        focusedOn(67)
    }

    /** The next page may arrive at any moment while Down is pressed again and again. */
    @Test
    fun noPressOfDownIsLostWhilePagesArrive() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        val state = models.moviesModel.state
        setContent { Screen(models) }
        waitForIdle()
        mainClock.autoAdvance = false
        for (n in 1..40) {
            if (n in PAGE_AT) state.value = wall(state.value.movies.size + 60, hasMore = true)
            mainClock.advanceTimeByFrame()
            onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
        }
        mainClock.autoAdvance = true
        waitForIdle()
        focusedOn(241)
    }

    /** The second page arrives while the focus is still on its way to the first one. */
    @Test
    fun downWorksAfterTwoPagesInQuickSuccession() {
        for (between in 0..5) for (after in 0..5) runComposeUiTest {
            val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
            setContent { Screen(models) }
            waitForIdle()
            press(Key.DirectionDown, 12)
            focusedOn(55)
            mainClock.autoAdvance = false
            models.moviesModel.state.value = wall(120, hasMore = true)
            repeat(between) { mainClock.advanceTimeByFrame() }
            models.moviesModel.state.value = wall(180, hasMore = true)
            repeat(after) { mainClock.advanceTimeByFrame() }
            onNode(isFocused()).performKeyInput { pressKey(Key.DirectionDown) }
            mainClock.autoAdvance = true
            waitForIdle()
            press(Key.DirectionDown, 3)
            assertEquals("$between frames between the pages, $after after them", listOf("movie_97"), focusedTags())
        }
    }

    /** Runs [then] at each moment while the focus catches up with the 3 presses that were made before the page came. */
    private fun whileCatchingUp(then: ComposeUiTest.(FakeViewModels) -> Unit) {
        for (frames in 0..6) runComposeUiTest {
            val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
            setContent { Screen(models) }
            waitForIdle()
            press(Key.DirectionDown, 12)
            mainClock.autoAdvance = false
            models.moviesModel.state.value = wall(120, hasMore = true)
            repeat(frames) { mainClock.advanceTimeByFrame() }
            then(models)
        }
    }

    private fun ComposeUiTest.row() = (checkNotNull(focusedTags().single()).removePrefix("movie_").toInt() - 1) / 6 + 1

    /** Any other key ends the way down: it starts at the card that has the focus, and nothing moves the focus after it. */
    @Test
    fun upWhileTheFocusCatchesUpEndsTheWayDown() = whileCatchingUp {
        val before = row()
        onNode(isFocused()).performKeyInput { pressKey(Key.DirectionUp) }
        mainClock.autoAdvance = true
        waitForIdle()
        assertEquals(before - 1, row())
        it.moviesModel.state.value = wall(180, hasMore = true)
        waitForIdle()
        assertEquals(before - 1, row())
        press(Key.DirectionDown)
        assertEquals(before, row())
    }

    @Test
    fun rememberedPressesEndAtTheEndOfTheList() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown, 14)
        focusedOn(55)
        // Two rows of the five that were asked for, and the list is at its end.
        models.moviesModel.state.value = wall(72)
        waitForIdle()
        focusedOn(67)
        press(Key.DirectionDown, 3)
        focusedOn(67)
        press(Key.DirectionUp)
        focusedOn(61)
        press(Key.DirectionDown)
        focusedOn(67)
        models.moviesModel.state.value = wall(132)
        waitForIdle()
        focusedOn(67)
    }

    /** The last page can bring nothing new: then only [MoviesState.hasMore] changes. */
    @Test
    fun anEmptyLastPageEndsTheWait() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown, 12)
        models.moviesModel.state.value = wall(60)
        waitForIdle()
        models.moviesModel.state.value = wall(120)
        waitForIdle()
        focusedOn(55)
    }

    /** The app was left with the Home key of the remote, which no app sees, and the page came meanwhile. */
    @Test
    fun pressesAreForgottenWhenTheAppIsLeft() = runAndroidComposeUiTest<ComponentActivity> {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown, 12)
        val lifecycle = checkNotNull(activity).lifecycle as LifecycleRegistry
        runOnUiThread { lifecycle.currentState = Lifecycle.State.CREATED }
        models.moviesModel.state.value = wall(120, hasMore = true)
        waitForIdle()
        runOnUiThread { lifecycle.currentState = Lifecycle.State.RESUMED }
        waitForIdle()
        focusedOn(55)
        press(Key.DirectionDown)
        focusedOn(61)
    }

    /** The page of the movie opens while presses are remembered, and the next page of the wall comes meanwhile. */
    @Test
    fun theFocusComesBackToTheOpenedCardIfAPageCameMeanwhile() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(wall(60, hasMore = true))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionDown, 12)
        press(Key.DirectionCenter)
        onNodeWithTag("page:movie_page").assertExists()
        models.moviesModel.state.value = wall(120, hasMore = true)
        waitForIdle()
        back()
        focusedOn(55)
    }

    @Test
    fun aPageThatArrivesDoesNotMoveTheFocusAfterAnotherKeyOrWithoutDown() = runComposeUiTest {
        val models = FakeViewModels().also { it.moviesModel.state.value = wall(60, hasMore = true) }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown, 9)
        models.moviesModel.state.value = wall(120, hasMore = true)
        waitForIdle()
        focusedOn(55)
        press(Key.DirectionDown, 11)
        press(Key.DirectionRight)
        focusedOn(116)
        models.moviesModel.state.value = wall(180, hasMore = true)
        waitForIdle()
        focusedOn(116)
    }

    private fun ComposeUiTest.assertFocus(tag: String, message: String) {
        waitForIdle()
        assertEquals(message, listOf(tag), focusedTags())
        // Below the title of the page, and not cut by it.
        assertTrue("$message: $tag is cut", onNodeWithTag(tag).getUnclippedBoundsInRoot().top >= 76.dp)
    }

    /** "Continue watching" above the wall is one more row, which can come or go at each moment of the way down. */
    private fun noPressOfDownIsLostBelowContinueWatching() {
        for (before in listOf(true, false)) for (after in listOf(true, false)) for (frames in 0..6) runComposeUiTest {
            asOnTv()
            fun state(count: Int, withRail: Boolean) =
                wall(count, hasMore = true).copy(continueWatching = if (withRail) inProgress() else emptyList())
            val models = FakeViewModels().also { it.moviesModel.state.value = state(60, before) }
            setContent { Screen(models) }
            waitForIdle()
            if (before) press(Key.DirectionDown)
            press(Key.DirectionDown, 12)
            focusedOn(55)
            mainClock.autoAdvance = false
            models.moviesModel.state.value = state(120, before)
            repeat(frames) { mainClock.advanceTimeByFrame() }
            models.moviesModel.state.value = state(120, after)
            mainClock.autoAdvance = true
            assertFocus("movie_73", "row before: $before, after: $after, $frames frames")
            press(Key.DirectionDown)
            assertFocus("movie_79", "row before: $before, after: $after, $frames frames, and one more")
        }
    }

    @Test
    @Config(sdk = [26])
    fun noPressOfDownIsLostBelowContinueWatchingOnAndroid8() = noPressOfDownIsLostBelowContinueWatching()

    @Test
    fun noPressOfDownIsLostBelowContinueWatchingOnAndroid15() = noPressOfDownIsLostBelowContinueWatching()

    private fun afterAChoiceTheFocusIsOnContinueWatchingWheneverTheListArrives() {
        for (frames in 0..10) runAndroidComposeUiTest<ComponentActivity> {
            asOnTv()
            val models = models(inLanguages(60).copy(continueWatching = inProgress()))
            setContent { Frame(models) }
            waitForIdle()
            openMovies()
            press(Key.DirectionRight)
            press(Key.DirectionUp)
            press(Key.DirectionCenter)
            press(Key.DirectionDown)
            mainClock.autoAdvance = false
            onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.DirectionCenter) }
            repeat(frames) { mainClock.advanceTimeByFrame() }
            models.moviesModel.state.value = inLanguages(60, language = null).withOtherMovies().copy(continueWatching = inProgress())
            mainClock.autoAdvance = true
            assertFocus("continue_1", "after $frames frames")
            press(Key.DirectionDown)
            assertFocus("movie_1", "after $frames frames, Down")
        }
    }

    @Test
    @Config(sdk = [26])
    fun afterAChoiceTheFocusIsOnContinueWatchingOnAndroid8() = afterAChoiceTheFocusIsOnContinueWatchingWheneverTheListArrives()

    @Test
    fun afterAChoiceTheFocusIsOnContinueWatchingOnAndroid15() = afterAChoiceTheFocusIsOnContinueWatchingWheneverTheListArrives()

    /** A list that changes by itself takes only the focus of its own cards. */
    private fun aNewListBelowContinueWatching() = runComposeUiTest {
        asOnTv()
        val state = inLanguages(60).copy(continueWatching = inProgress())
        val models = FakeViewModels().also { it.moviesModel.state.value = state }
        setContent { Screen(models) }
        waitForIdle()
        press(Key.DirectionDown, 4)
        press(Key.DirectionUp, 4)
        press(Key.DirectionRight)
        assertFocus("continue_2", "before")
        set(models, state.withOtherMovies())
        assertFocus("continue_2", "a new list, focus above it")
        set(models, inLanguages(60, language = "de").copy(continueWatching = inProgress()))
        assertFocus("continue_2", "another language, focus above it")
        press(Key.DirectionDown, 4)
        assertFocus("movie_19", "before")
        set(models, inLanguages(60, language = "de").copy(continueWatching = inProgress()).withOtherMovies())
        assertFocus("continue_1", "a new list, focus on it")
        press(Key.DirectionDown, 4)
        // Both change at once: the card goes, and so does "Continue watching".
        set(models, inLanguages(60, language = "en"))
        assertFocus("movie_1", "a new list without Continue watching")
        press(Key.DirectionDown)
        assertFocus("movie_7", "Down")
    }

    @Test
    @Config(sdk = [26])
    fun aNewListBelowContinueWatchingOnAndroid8() = aNewListBelowContinueWatching()

    @Test
    fun aNewListBelowContinueWatchingOnAndroid15() = aNewListBelowContinueWatching()

    /** The focus is on the wall, in a row near the top or far down. It stays, and no card is cut. */
    private fun continueWatchingComesAndGoesAboveTheFocus() {
        for (row in 1..5) runComposeUiTest {
            asOnTv()
            val with = wall(60).copy(continueWatching = inProgress(1))
            val models = FakeViewModels().also { it.moviesModel.state.value = with }
            setContent { Screen(models) }
            waitForIdle()
            press(Key.DirectionDown, row)
            val card = "movie_${row * 6 - 5}"
            assertFocus(card, "before")
            set(models, wall(60))
            assertFocus(card, "gone")
            set(models, with)
            assertFocus(card, "there again")
            press(Key.DirectionUp, row)
            assertFocus("continue_1", "Up")
        }
    }

    @Test
    @Config(sdk = [26])
    fun continueWatchingComesAndGoesAboveTheFocusOnAndroid8() = continueWatchingComesAndGoesAboveTheFocus()

    @Test
    fun continueWatchingComesAndGoesAboveTheFocusOnAndroid15() = continueWatchingComesAndGoesAboveTheFocus()

    /** The second change comes while the focus is still on its way after the first. */
    private fun twoQuickChangesOfContinueWatchingKeepTheFocus() {
        for (frames in 1..5) for (last in listOf(true, false)) runComposeUiTest {
            asOnTv()
            val state = wall(10).copy(continueWatching = inProgress())
            val models = FakeViewModels().also { it.moviesModel.state.value = state }
            setContent { Screen(models) }
            waitForIdle()
            press(Key.DirectionRight, 2)
            mainClock.autoAdvance = false
            models.moviesModel.state.value = state.copy(continueWatching = inProgress(1, 2))
            repeat(frames) { mainClock.advanceTimeByFrame() }
            models.moviesModel.state.value = state.copy(continueWatching = if (last) inProgress(2, 1) else emptyList())
            mainClock.autoAdvance = true
            waitForIdle()
            // Android 8 may have given the focus to the other card before the second change, which is as good.
            if (last) assertTrue("after $frames frames: ${focusedTags()}", focusedTags().single() in setOf("continue_1", "continue_2"))
            else assertFocus("movie_1", "after $frames frames")
        }
    }

    @Test
    @Config(sdk = [26])
    fun twoQuickChangesOfContinueWatchingKeepTheFocusOnAndroid8() = twoQuickChangesOfContinueWatchingKeepTheFocus()

    @Test
    fun twoQuickChangesOfContinueWatchingKeepTheFocusOnAndroid15() = twoQuickChangesOfContinueWatchingKeepTheFocus()

    private fun changesLeaveTheFocusInTheMenuOpenedFromContinueWatching() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        val state = inLanguages(60).copy(continueWatching = inProgress())
        val models = models(state)
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionLeft)
        focused("menu_movies")
        set(models, state.copy(continueWatching = inProgress(3, 1, 2)))
        focused("menu_movies")
        set(models, inLanguages(60, language = "de").withOtherMovies().copy(continueWatching = inProgress(3)))
        focused("menu_movies")
        press(Key.DirectionRight)
        assertFocus("continue_1", "Right")
    }

    @Test
    @Config(sdk = [26])
    fun changesLeaveTheFocusInTheMenuOpenedFromContinueWatchingOnAndroid8() = changesLeaveTheFocusInTheMenuOpenedFromContinueWatching()

    @Test
    fun changesLeaveTheFocusInTheMenuOpenedFromContinueWatchingOnAndroid15() = changesLeaveTheFocusInTheMenuOpenedFromContinueWatching()

    /** The only started movie is watched to its end from its card on the wall, and a further page has come meanwhile. */
    private fun backFromAPageWhileContinueWatchingAndTheWallChanged() = runAndroidComposeUiTest<ComponentActivity> {
        asOnTv()
        val state = wall(60, hasMore = true).copy(continueWatching = inProgress(1))
        val models = models(state)
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        set(models, wall(120, hasMore = true))
        back()
        assertFocus("movie_1", "gone meanwhile")
        // From far down, with presses that wait for the next page, and the movie is the first in progress now.
        press(Key.DirectionDown, 22)
        focusedOn(115)
        press(Key.DirectionCenter)
        set(models, wall(180, hasMore = true).copy(continueWatching = inProgress(1, 2)))
        back()
        assertFocus("movie_115", "there meanwhile")
        press(Key.DirectionDown)
        assertFocus("movie_121", "Down")
    }

    @Test
    @Config(sdk = [26])
    fun backFromAPageWhileContinueWatchingAndTheWallChangedOnAndroid8() = backFromAPageWhileContinueWatchingAndTheWallChanged()

    @Test
    fun backFromAPageWhileContinueWatchingAndTheWallChangedOnAndroid15() = backFromAPageWhileContinueWatchingAndTheWallChanged()

    /** A card that has the focus does not report it again, so the screen must not forget it when it sends the focus there. */
    private fun theFirstCardThatKeptTheFocusCanGo() = runAndroidComposeUiTest<ComponentActivity> {
        val models = models(inLanguages(60))
        setContent { Frame(models) }
        waitForIdle()
        openMovies()
        press(Key.DirectionUp)
        press(Key.DirectionCenter)
        press(Key.DirectionDown)
        press(Key.DirectionCenter)
        // The other language begins with the same movie, and a further read of its first page drops it.
        val list = inLanguages(60, language = null)
        set(models, list)
        assertFocus("movie_1", "the new list")
        set(models, list.copy(movies = list.movies.drop(1)))
        assertFocus("movie_1", "its first movie gone")
        press(Key.DirectionRight)
        focusedOn(2)
    }

    @Test
    @Config(sdk = [26])
    fun theFirstCardThatKeptTheFocusCanGoOnAndroid8() = theFirstCardThatKeptTheFocusCanGo()

    @Test
    @Config(sdk = [35])
    fun theFirstCardThatKeptTheFocusCanGoOnAndroid15() = theFirstCardThatKeptTheFocusCanGo()

    /**
     * Left on a card of the first column, and [change] arrives [frames] later: in the same frame for 0, or before Left for a
     * negative number. The menu keeps the focus, Back closes it, and the focus is on a card again.
     */
    private fun theMenuKeepsTheFocus(
        start: MoviesState, keys: ComposeUiTest.() -> Unit, change: MoviesState, frames: IntRange,
    ) {
        for (frame in frames) runAndroidComposeUiTest<ComponentActivity> {
            asOnTv()
            val models = models(start)
            setContent { Frame(models) }
            waitForIdle()
            openMovies()
            keys()
            mainClock.autoAdvance = false
            if (frame < 0) {
                models.moviesModel.state.value = change
                repeat(-frame) { mainClock.advanceTimeByFrame() }
            }
            // Without a card that has the focus there is nothing to press Left on.
            val pressed = onAllNodes(isFocused()).fetchSemanticsNodes().isNotEmpty()
            if (pressed) onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.DirectionLeft) }
            if (frame >= 0) {
                repeat(frame) { mainClock.advanceTimeByFrame() }
                models.moviesModel.state.value = change
            }
            mainClock.autoAdvance = true
            waitForIdle()
            if (!pressed) return@runAndroidComposeUiTest
            assertEquals("$frame frames", listOf("menu_movies"), focusedTags())
            back()
            onNodeWithTag("screen:live_menu").assertDoesNotExist()
            // The card that was left may be gone, and then Android 8 gives the focus to the button.
            val tag = focusedTags().singleOrNull().orEmpty()
            assertTrue(
                "$frame frames, after Back: ${focusedTags()}",
                tag == "language" || tag.startsWith("movie_") || tag.startsWith("continue_"),
            )
        }
    }

    private fun aListInTheSameFrameLeavesTheFocusInTheMenu() {
        val list = inLanguages(60)
        theMenuKeepsTheFocus(list, { press(Key.DirectionDown, 2) }, list.withOtherMovies(), 0..2)
        val withRail = list.copy(continueWatching = inProgress())
        theMenuKeepsTheFocus(withRail, { press(Key.DirectionDown, 3) }, withRail.withOtherMovies(), 0..2)
    }

    @Test
    @Config(sdk = [26])
    fun aListInTheSameFrameLeavesTheFocusInTheMenuOnAndroid8() = aListInTheSameFrameLeavesTheFocusInTheMenu()

    @Test
    @Config(sdk = [35])
    fun aListInTheSameFrameLeavesTheFocusInTheMenuOnAndroid15() = aListInTheSameFrameLeavesTheFocusInTheMenu()

    private fun continueWatchingThatChangesInTheSameFrameLeavesTheFocusInTheMenu() {
        val state = inLanguages(60).copy(continueWatching = inProgress())
        for (rail in listOf(inProgress(3, 1, 2), inProgress(2, 3), emptyList())) {
            theMenuKeepsTheFocus(state, {}, state.copy(continueWatching = rail), 0..2)
        }
    }

    @Test
    @Config(sdk = [26])
    fun continueWatchingThatChangesInTheSameFrameLeavesTheFocusInTheMenuOnAndroid8() =
        continueWatchingThatChangesInTheSameFrameLeavesTheFocusInTheMenu()

    @Test
    @Config(sdk = [35])
    fun continueWatchingThatChangesInTheSameFrameLeavesTheFocusInTheMenuOnAndroid15() =
        continueWatchingThatChangesInTheSameFrameLeavesTheFocusInTheMenu()

    /** The focus is on its way after a change when Left opens the menu. */
    private fun aMoveThatIsOnItsWayLeavesTheFocusInTheMenu() {
        val list = inLanguages(60)
        theMenuKeepsTheFocus(list, { press(Key.DirectionDown, 2) }, inLanguages(60, language = "de"), -4..-1)
        val withRail = list.copy(continueWatching = inProgress())
        theMenuKeepsTheFocus(
            withRail, { press(Key.DirectionDown, 3) }, inLanguages(60, language = "de").copy(continueWatching = inProgress()), -4..-1,
        )
        theMenuKeepsTheFocus(withRail, {}, withRail.copy(continueWatching = inProgress(2, 3)), -4..-1)
    }

    @Test
    @Config(sdk = [26])
    fun aMoveThatIsOnItsWayLeavesTheFocusInTheMenuOnAndroid8() = aMoveThatIsOnItsWayLeavesTheFocusInTheMenu()

    @Test
    @Config(sdk = [35])
    fun aMoveThatIsOnItsWayLeavesTheFocusInTheMenuOnAndroid15() = aMoveThatIsOnItsWayLeavesTheFocusInTheMenu()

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
    }

    override val content: @Composable () -> Unit = { Frame(models) }

    override fun arrange(row: ActionRow, hand: Hand) {
        fun key(name: String) {
            hand.key(name)
            hand.compose.waitForIdle()
        }
        hand.compose.toLiveTv()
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
        if (row.screen == "movie_languages") {
            hand.choose("language")
            hand.compose.waitForIdle()
        }
        if (row.condition == "Not on the first card") key("key_right")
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
