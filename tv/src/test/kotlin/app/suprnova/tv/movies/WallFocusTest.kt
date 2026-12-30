package app.suprnova.tv.movies

import android.content.pm.PackageManager
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.AndroidComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.v2.runAndroidComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.tv.frame.AppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

private const val UP = KeyEvent.KEYCODE_DPAD_UP
private const val DOWN = KeyEvent.KEYCODE_DPAD_DOWN
private const val LEFT = KeyEvent.KEYCODE_DPAD_LEFT
private const val RIGHT = KeyEvent.KEYCODE_DPAD_RIGHT
private const val OK = KeyEvent.KEYCODE_DPAD_CENTER

/** The frames between two presses. With 1 and 2 the page still scrolls when the next one comes. */
private val GAPS = listOf(1, 2, 3, 20)
private const val PAGE = 60

/**
 * The rule of [WallFocus] with quick presses. They are sent as key events to the activity, as Android does, because `performKeyInput`
 * waits until the page is still and hides what goes wrong while it scrolls (#328).
 */
@OptIn(ExperimentalTestApi::class)
class WallFocusTest : ScreenChecks() {
    /** Movies on a TV with six columns, used one frame after another. */
    private class Remote(val ui: AndroidComposeUiTest<ComponentActivity>, val models: FakeViewModels, private val pageAfter: Int?) {
        var menus = 0
        val opened = mutableListOf<Long>()
        private var asked = 0
        private var due = -1

        var state
            get() = models.moviesModel.state.value
            set(value) { models.moviesModel.state.value = value }

        /** One frame. A page that was asked for arrives [pageAfter] frames later. */
        fun frame() {
            ui.mainClock.advanceTimeByFrame()
            ui.waitForIdle()
            val calls = models.moviesModel.calls.count { it == "showMore()" }
            if (pageAfter != null && calls > asked && due < 0) {
                asked = calls
                due = pageAfter
            }
            if (due == 0) nextPage()
            if (due >= 0) due--
        }

        fun nextPage() {
            state = state.copy(movies = movies(state.movies.size + PAGE))
        }

        fun press(key: Int, times: Int = 1, gap: Int) = repeat(times) {
            ui.runOnUiThread {
                val activity = checkNotNull(ui.activity)
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, key))
                activity.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, key))
            }
            repeat(gap) { frame() }
        }

        /** Until nothing moves any more. */
        fun rest() = repeat(60) { frame() }

        fun back() = ui.runOnUiThread { checkNotNull(ui.activity).onBackPressedDispatcher.onBackPressed() }

        /** The focus is on [tag] alone, and the page has come to rest with that element on the screen. */
        fun assertFocus(tag: String, message: String) {
            rest()
            val focused = ui.onAllNodes(isFocused()).fetchSemanticsNodes().map { it.config.getOrNull(SemanticsProperties.TestTag) }
            assertEquals(message, listOf(tag), focused)
            ui.onNodeWithTag(tag).assertIsDisplayed()
            if (tag != "language") assertTrue("$message: $tag is cut", ui.onNodeWithTag(tag).getUnclippedBoundsInRoot().top >= 76.dp)
        }
    }

    private fun onWall(state: MoviesState, pageAfter: Int? = null, test: Remote.() -> Unit) = runAndroidComposeUiTest<ComponentActivity> {
        // As on a TV, where the focused card is scrolled towards the upper third.
        shadowOf(RuntimeEnvironment.getApplication().packageManager).setSystemFeature(PackageManager.FEATURE_LEANBACK, true)
        val models = FakeViewModels().also { it.moviesModel.state.value = state }
        val remote = Remote(this, models, pageAfter)
        setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(960.dp, 540.dp))) {
                AppTheme {
                    MoviesScreen(models.moviesModel, models.features, { remote.opened += it.value }, {}, { remote.menus++ }, {})
                }
            }
        }
        waitForIdle()
        mainClock.autoAdvance = false
        remote.test()
    }

    private fun quickPressesOfDownStayInTheColumn() {
        for (gap in GAPS) for (rail in listOf(false, true)) for (column in listOf(1, 4)) onWall(state(400, rail)) {
            if (rail) press(DOWN, gap = 20)
            press(RIGHT, column - 1, gap)
            press(DOWN, 20, gap)
            assertFocus("movie_${120 + column}", "$gap frames, row above: $rail, column $column")
        }
    }

    @Test
    @Config(sdk = [26])
    fun quickPressesOfDownStayInTheColumnOnAndroid8() = quickPressesOfDownStayInTheColumn()

    @Test
    @Config(sdk = [35])
    fun quickPressesOfDownStayInTheColumnOnAndroid15() = quickPressesOfDownStayInTheColumn()

    /** Down from "Continue watching" at once, and pages that come at any moment, some later than the presses. */
    private fun quickPressesOfDownWhilePagesArrive() {
        for (gap in GAPS) for (rail in listOf(false, true)) for (late in listOf(0, 1, 2, 7, 30)) {
            onWall(state(PAGE, rail, hasMore = true), pageAfter = late) {
                press(RIGHT, 2, gap)
                press(DOWN, 25, gap)
                // From "Continue watching" the first press leads into the first row, at its first card.
                val expected = if (rail) 24 * 6 + 1 else 25 * 6 + 3
                assertFocus("movie_$expected", "$gap frames, row above: $rail, pages after $late frames")
            }
        }
    }

    @Test
    @Config(sdk = [26])
    fun quickPressesOfDownWhilePagesArriveOnAndroid8() = quickPressesOfDownWhilePagesArrive()

    @Test
    @Config(sdk = [35])
    fun quickPressesOfDownWhilePagesArriveOnAndroid15() = quickPressesOfDownWhilePagesArrive()

    private fun downAndUpAgainEndsWhereItBegan() {
        for (gap in GAPS) for (rail in listOf(false, true)) onWall(state(400, rail, languages = listOf("de", "en"))) {
            val top = if (rail) "continue_1" else "movie_1"
            press(DOWN, 9, gap)
            press(UP, 9, gap)
            assertFocus(top, "$gap frames, row above: $rail")
            press(DOWN, 3, gap)
            press(UP, 1, gap)
            press(DOWN, 1, gap)
            press(UP, 7, gap)
            assertFocus("language", "$gap frames, row above: $rail, further up")
            press(DOWN, 1, gap)
            assertFocus(top, "$gap frames, row above: $rail, down from the button")
        }
    }

    @Test
    @Config(sdk = [26])
    fun downAndUpAgainEndsWhereItBeganOnAndroid8() = downAndUpAgainEndsWhereItBegan()

    @Test
    @Config(sdk = [35])
    fun downAndUpAgainEndsWhereItBeganOnAndroid15() = downAndUpAgainEndsWhereItBegan()

    /** 40 movies: the seventh row has four cards. Down from the fifth column leads to the last of them, and further presses do nothing. */
    private fun theLastRowWithAGapTakesItsLastCard() {
        for (gap in GAPS) for (rail in listOf(false, true)) onWall(state(40, rail)) {
            if (rail) press(DOWN, gap = 20)
            press(RIGHT, 4, gap)
            press(DOWN, 9, gap)
            assertFocus("movie_40", "$gap frames, row above: $rail")
            press(RIGHT, 1, gap)
            assertFocus("movie_40", "$gap frames, row above: $rail, Right")
            press(UP, 1, gap)
            assertFocus("movie_34", "$gap frames, row above: $rail, Up")
        }
    }

    @Test
    @Config(sdk = [26])
    fun theLastRowWithAGapTakesItsLastCardOnAndroid8() = theLastRowWithAGapTakesItsLastCard()

    @Test
    @Config(sdk = [35])
    fun theLastRowWithAGapTakesItsLastCardOnAndroid15() = theLastRowWithAGapTakesItsLastCard()

    /** While more is to come, a short last row is not the end: the press waits for the card below. */
    @Test
    fun aGapThatTheNextPageFillsKeepsTheColumn() = onWall(state(58, hasMore = true)) {
        press(RIGHT, 5, gap = 1)
        press(DOWN, 10, gap = 1)
        assertFocus("movie_54", "before the page")
        nextPage()
        assertFocus("movie_66", "after the page")
    }

    /** On Android 16 Back is no key press, only a call of the dispatcher (#289). */
    private fun nothingIsCarriedOutAfterBack() {
        for (rail in listOf(false, true)) for (frames in 0..3) onWall(state(PAGE, rail, hasMore = true)) {
            press(DOWN, 12 + if (rail) 1 else 0, gap = 1)
            back()
            repeat(frames) { frame() }
            nextPage()
            assertFocus(if (rail) "continue_1" else "movie_1", "$frames frames, row above: $rail")
        }
    }

    @Test
    @Config(sdk = [26])
    fun nothingIsCarriedOutAfterBackOnAndroid8() = nothingIsCarriedOutAfterBack()

    @Test
    @Config(sdk = [35])
    fun nothingIsCarriedOutAfterBackOnAndroid15() = nothingIsCarriedOutAfterBack()

    /** Another key counts from the goal of the presses before it, also if the focus is not there yet. */
    private fun otherKeysCountFromWhereThePressesLead() {
        for (gap in GAPS) onWall(state(400)) {
            press(DOWN, 5, gap)
            press(RIGHT, 3, gap)
            press(DOWN, 5, gap)
            press(OK, gap = gap)
            assertEquals("$gap frames", listOf(64L), opened)
            press(LEFT, 3, gap)
            assertEquals(0, menus)
            press(DOWN, 1, gap)
            press(LEFT, 1, gap)
            assertEquals("$gap frames", 1, menus)
        }
    }

    @Test
    @Config(sdk = [26])
    fun otherKeysCountFromWhereThePressesLeadOnAndroid8() = otherKeysCountFromWhereThePressesLead()

    @Test
    @Config(sdk = [35])
    fun otherKeysCountFromWhereThePressesLeadOnAndroid15() = otherKeysCountFromWhereThePressesLead()

    /** A service such as TalkBack gives the focus to a card, and the keys go on from there. */
    @Test
    fun theKeysGoOnFromACardThatAServiceChose() = onWall(state(400)) {
        ui.onNodeWithTag("movie_9").performSemanticsAction(SemanticsActions.RequestFocus)
        assertFocus("movie_9", "chosen")
        press(DOWN, 2, gap = 1)
        assertFocus("movie_21", "Down")
    }
}

private fun movies(count: Int) = ExampleStates.movies.first().let { first ->
    (1..count).map { first.copy(movie = MovieId(it.toLong()), name = first.name.copy(title = "Movie $it")) }
}

private fun state(count: Int, withRail: Boolean = false, hasMore: Boolean = false, languages: List<String> = emptyList()) = MoviesState(
    Content.MOVIES, if (withRail) ExampleStates.inProgress else emptyList(), movies(count), hasMore,
    language = languages.firstOrNull(), languages = languages, own = languages.take(1), problem = null,
)
