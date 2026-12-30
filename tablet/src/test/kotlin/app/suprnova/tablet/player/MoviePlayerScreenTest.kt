package app.suprnova.tablet.player

import android.app.Activity
import android.view.WindowInsets
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.suprnova.core.checks.ActionRow
import app.suprnova.core.checks.AppUnderTest
import app.suprnova.core.checks.Device
import app.suprnova.core.checks.Hand
import app.suprnova.core.checks.LONG_NAME
import app.suprnova.core.checks.ScreenChecks
import app.suprnova.core.checks.ScreenState
import app.suprnova.core.checks.checkLayout
import app.suprnova.core.checks.checkNavigation
import app.suprnova.core.common.Feature
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.StopCause
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.MoviePlayerScreenState
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppFrame
import app.suprnova.tablet.frame.AppTheme
import app.suprnova.tablet.frame.Screens
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

private val movie = ExampleStates.playedMovie
private val playing = TitleState.Playing(movie, waiting = false)

private fun models(state: MoviePlayerScreenState = ExampleStates.moviePlayer()) = FakeViewModels().also { it.moviePlayerModel.state.value = state }

private fun FakeViewModels.controls(visible: Boolean) {
    moviePlayerModel.state.value = moviePlayerModel.state.value.copy(controlsVisible = visible)
}

private fun FakeViewModels.show(player: TitleState) {
    val controls = player is TitleState.Playing || player is TitleState.Paused
    moviePlayerModel.state.value = ExampleStates.moviePlayer(player, controlsVisible = controls)
}

@Composable
private fun Player(models: FakeViewModels, features: Set<Feature> = models.features, onBack: () -> Unit = {}) = AppTheme {
    Box(Modifier.fillMaxSize().background(AppColors.Background)) {
        FakeVideoArea().Show(Modifier.fillMaxSize())
        MoviePlayerScreen(models.moviePlayerModel, features, {}, onBack)
    }
}

@OptIn(ExperimentalTestApi::class)
class MoviePlayerScreenTest : ScreenChecks() {
    private fun ComposeUiTest.choose(tag: String) {
        onNodeWithTag(tag).performClick()
        waitForIdle()
    }

    @Test
    fun aPictureThatCannotBePlayedIsSaidAlsoWithoutTheControls() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        val text = "This device can’t show the picture of this movie."
        onNodeWithText(text).assertDoesNotExist()
        models.moviePlayerModel.state.value = models.moviePlayerModel.state.value.let { it.copy(progress = it.progress.copy(pictureNotSupported = true)) }
        waitForIdle()
        onNodeWithText(text).assertExists()
        models.controls(false)
        waitForIdle()
        onNodeWithText(text).assertExists()
        onNodeWithTag("time_bar").assertDoesNotExist()
    }

    @Test
    fun aJumpButtonSaysDirectionAndSeconds() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        waitForIdle()
        onNodeWithTag("jump_back").assertContentDescriptionEquals("Jump back 10 seconds")
        onNodeWithTag("jump_forward").assertContentDescriptionEquals("Jump forward 10 seconds")
    }

    @Test
    fun aTapOnThePictureShowsAndHidesTheControls() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        onNodeWithTag("screen:movie_player").performTouchInput { click(Offset(centerX, height * 0.3f)) }
        waitForIdle()
        assertEquals(listOf("hideControls()"), models.moviePlayerModel.calls.toList())
        models.controls(false)
        waitForIdle()
        for (tag in listOf("back", "title", "pause", "jump_back", "jump_forward", "time_bar", "place")) onNodeWithTag(tag).assertDoesNotExist()
        onNodeWithTag("screen:movie_player").performTouchInput { click() }
        waitForIdle()
        assertEquals("touch()", models.moviePlayerModel.calls.last())
        // A long swipe is no tap.
        onNodeWithTag("screen:movie_player").performTouchInput { swipeUp() }
        waitForIdle()
        assertEquals(2, models.moviePlayerModel.calls.size)
    }

    @Test
    fun aButtonDoesWhatItSaysAndNothingElse() = runComposeUiTest {
        val models = models()
        var left = 0
        setContent { Player(models, onBack = { left++ }) }
        for (tag in listOf("jump_back", "pause", "jump_forward", "back")) choose(tag)
        assertEquals(listOf("jump(false)", "togglePause()", "jump(true)"), models.moviePlayerModel.calls.toList())
        assertEquals(1, left)
        models.show(TitleState.Paused(movie))
        waitForIdle()
        onNodeWithContentDescription("Play").assertExists()
    }

    @Test
    fun theTimeFollowsTheFingerAndTheJumpComesOnceWhenItIsLifted() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        onNodeWithTag("place").assertTextEquals("24:52  /  43:00")
        val bar = onNodeWithTag("time_bar")
        bar.performTouchInput { down(Offset(width * 0.25f, centerY)) }
        waitForIdle()
        onNodeWithTag("place").assertTextEquals("10:45  /  43:00")
        bar.performTouchInput { moveTo(Offset(width * 0.4f, centerY)) }
        // The time for the controls is over, but the finger still holds the bar.
        models.controls(false)
        // The movie goes on below the finger.
        models.moviePlayerModel.state.value = models.moviePlayerModel.state.value.let { it.copy(progress = it.progress.copy(positionMs = 1_500_000)) }
        bar.performTouchInput { moveTo(Offset(width * 0.5f, centerY - 200f)) }
        waitForIdle()
        onNodeWithTag("place").assertTextEquals("21:30  /  43:00")
        assertEquals(emptyList<String>(), models.moviePlayerModel.calls.toList())
        bar.performTouchInput { up() }
        waitForIdle()
        assertEquals(listOf("seekTo(1290000)"), models.moviePlayerModel.calls.toList())
        onNodeWithTag("place").assertDoesNotExist()
    }

    /** The system takes the finger for its own gesture. */
    @Test
    fun aDragThatIsTakenAwayDoesNotJump() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        onNodeWithTag("time_bar").performTouchInput {
            down(Offset(1f, centerY))
            moveTo(Offset(width * 0.5f, centerY))
            cancel()
        }
        waitForIdle()
        assertEquals(emptyList<String>(), models.moviePlayerModel.calls.toList())
        onNodeWithTag("place").assertTextEquals("24:52  /  43:00")
    }

    @Test
    fun aScreenReaderCanSetThePlace() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        onNodeWithTag("time_bar").performSemanticsAction(SemanticsActions.SetProgress) { it(0.5f) }
        waitForIdle()
        assertEquals(listOf("seekTo(1290000)"), models.moviePlayerModel.calls.toList())
    }

    @Test
    fun withoutJumpsThereIsOnlyPause() = runComposeUiTest {
        val models = models(ExampleStates.moviePlayer(canSeek = false))
        setContent { Player(models) }
        onNodeWithTag("pause").assertExists()
        onNodeWithTag("jump_back").assertDoesNotExist()
        onNodeWithTag("jump_forward").assertDoesNotExist()
        onNodeWithTag("time_bar").performTouchInput { click() }
        waitForIdle()
        assertTrue("${models.moviePlayerModel.calls}", models.moviePlayerModel.calls.none { it.startsWith("seekTo") })
        // Without a length there is no bar.
        models.moviePlayerModel.state.value =
            ExampleStates.moviePlayer().copy(progress = Progress(5_000, 0, canSeek = false, soundNotSupported = true))
        waitForIdle()
        onNodeWithTag("time_bar").assertDoesNotExist()
        onNodeWithTag("place").assertTextEquals("0:05")
        onNodeWithText("This device can’t play the sound of this movie.").assertExists()
    }

    @Test
    fun oneVisibleTouchLeadsBackFromEveryState() = runComposeUiTest {
        val models = models()
        var left = 0
        setContent { Player(models, onBack = { left++ }) }
        val causes = listOf(
            StopCause.ChannelNotResponding, StopCause.UserStopped, StopCause.AllConnectionsInUse(1), StopCause.ProviderUnreachable,
            StopCause.NoNetwork, StopCause.LoginRefused, StopCause.AccountExpired(null), StopCause.FormatNotSupported,
            StopCause.ChannelGone, StopCause.LoginUnreadable,
        )
        val states = listOf(TitleState.Idle, TitleState.Loading(movie), playing, TitleState.Paused(movie), TitleState.Reconnecting(movie, 1)) +
            causes.map { TitleState.Stopped(movie, it) }
        for (state in states) {
            models.show(state)
            waitForIdle()
            left = 0
            choose("back")
            assertEquals("$state", 1, left)
        }
        assertEquals(emptyList<String>(), models.moviePlayerModel.calls.toList())
    }

    @Test
    fun eachStateShowsWhatItsRowSays() = runComposeUiTest {
        val models = models()
        var features by mutableStateOf(models.features)
        models.show(TitleState.Loading(movie))
        setContent { Player(models, features) }
        onNodeWithTag("title").assertExists()
        onNodeWithTag("progress").assertExists()
        onNodeWithTag("pause").assertDoesNotExist()
        models.show(playing)
        waitForIdle()
        onNodeWithText("2026").assertExists()
        onNodeWithTag("progress").assertDoesNotExist()
        models.show(playing.copy(waiting = true))
        waitForIdle()
        onNodeWithTag("progress").assertExists()
        models.show(TitleState.Reconnecting(movie, 2))
        waitForIdle()
        onNodeWithText("Reconnecting to Paper Harbor. This can take a moment.").assertExists()
        choose("stop_trying")
        models.show(TitleState.Stopped(movie, StopCause.LoginRefused))
        waitForIdle()
        onNodeWithTag("check_login").assertExists()
        choose("retry")
        assertEquals(listOf("stopTrying()", "retry()"), models.moviePlayerModel.calls.toList())
        features = emptySet()
        waitForIdle()
        onNodeWithTag("check_login").assertDoesNotExist()
        models.show(TitleState.Stopped(null, StopCause.ChannelGone))
        waitForIdle()
        onNodeWithText("This movie is no longer available").assertExists()
    }

    @Test
    fun theSystemBarsShowOnlyWithTheControls() = runComposeUiTest {
        val models = models()
        var activity: Activity? = null
        setContent {
            activity = LocalActivity.current
            Player(models)
        }
        fun visible(): Boolean {
            waitForIdle()
            val insets = checkNotNull(activity).window.decorView.rootWindowInsets
            return insets.isVisible(WindowInsets.Type.statusBars()) && insets.isVisible(WindowInsets.Type.navigationBars())
        }
        assertEquals(true, visible())
        models.controls(false)
        assertEquals(false, visible())
        for (state in listOf(TitleState.Loading(movie), TitleState.Reconnecting(movie, 1), TitleState.Stopped(movie, StopCause.NoNetwork))) {
            models.show(state)
            assertEquals("$state", true, visible())
        }
    }

    @Test
    fun theLayoutIsThatOfTheFrames() {
        val long = PlayableMovie(movie.card.copy(name = movie.card.name.copy(title = LONG_NAME)), movie.account, 1, null)
        fun state(name: String, screen: String, player: (PlayableMovie) -> TitleState, change: MoviePlayerScreenState.() -> MoviePlayerScreenState = { this }) =
            ScreenState(name, screen, longNames = { Player(models(ExampleStates.moviePlayer(player(long)).change())) }) {
                Player(models(ExampleStates.moviePlayer(player(movie)).change()))
            }
        checkLayout(
            Device.TABLET, "S07",
            states = listOf(
                state("T4", "movie_player", { TitleState.Playing(it, waiting = false) }),
                state("P3", "movie_player", { TitleState.Playing(it, waiting = false) }),
                state("movie_hours", "movie_player", { TitleState.Paused(it) }) { copy(progress = Progress(35_999_000, 35_999_000, true, soundNotSupported = true)) },
                state("movie_loading", "movie_player", { TitleState.Loading(it) }) { copy(controlsVisible = false) },
                state("movie_drop", "movie_player_reconnecting", { TitleState.Reconnecting(it, 1) }) { copy(controlsVisible = false) },
                state("movie_problem", "movie_player_problem", { TitleState.Stopped(it, StopCause.UserStopped) }) { copy(controlsVisible = false) },
            ),
        )
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TABLET, "S07", setOf("movie_player", "movie_player_reconnecting", "movie_player_problem")) { AppOnMoviePlayer() }
        // "Check login and address" where the stored login can't be read.
        checkNavigation(Device.TABLET, "S41", setOf("movie_player_problem")) { AppOnMoviePlayer() }
    }

    @Test
    fun turningTheTabletKeepsTheMovie() = runComposeUiTest {
        val app = AppOnMoviePlayer()
        var size by mutableStateOf(DpSize(1280.dp, 772.dp))
        setContent { DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) { app.content() } }
        waitForIdle()
        choose("menu_movies")
        onNodeWithTag("time_bar").assertExists()
        size = DpSize(600.dp, 932.dp)
        waitForIdle()
        onNodeWithTag("time_bar").assertExists()
        onNodeWithTag("page:movie_player").assertExists()
        assertEquals(emptyList<String>(), app.models.moviePlayerModel.calls.toList())
    }

    /** Android's events for the page, without stopping the activity of the test. */
    private class Visit : LifecycleOwner {
        override val lifecycle = LifecycleRegistry(this).apply { currentState = Lifecycle.State.RESUMED }
    }

    /** The movie was still being read when the app was left, so its state never changed. */
    @Test
    fun thePlayerClosesWhenTheUserComesBackAndTheMovieHasStopped() = runComposeUiTest {
        val visit = Visit()
        val app = AppOnMoviePlayer()
        app.models.show(TitleState.Idle)
        setContent { CompositionLocalProvider(LocalLifecycleOwner provides visit) { app.content() } }
        waitForIdle()
        choose("menu_movies")
        onNodeWithTag("page:movie_player").assertExists()
        runOnUiThread {
            visit.lifecycle.currentState = Lifecycle.State.CREATED
            visit.lifecycle.currentState = Lifecycle.State.RESUMED
        }
        waitForIdle()
        onNodeWithTag("page:movie_player").assertDoesNotExist()
        onNodeWithTag("page:movie_page").assertExists()
    }

    @Test
    fun theEndLeadsToThePageOfTheMovie() = runComposeUiTest {
        val app = AppOnMoviePlayer()
        setContent { app.content() }
        waitForIdle()
        choose("menu_movies")
        onNodeWithTag("page:movie_player").assertExists()
        app.models.show(TitleState.Ended(movie))
        waitForIdle()
        onNodeWithTag("page:movie_page").assertExists()
        onNodeWithTag("page:movie_player").assertDoesNotExist()
        assertEquals(listOf("leave()"), app.models.moviePlayerModel.calls.toList())
    }
}

/** The whole frame on the movie player, over the page of the movie. */
private class AppOnMoviePlayer : AppUnderTest {
    val models = models()
    private var opened = false

    override val content: @Composable () -> Unit = {
        CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
            AppFrame(
                models,
                Screens(
                    liveTv = { _, _, _ -> },
                    movies = { _, _, onMovie, _, _, _, _ -> LaunchedEffect(Unit) { onMovie(movie.card.movie) } },
                    // Only the first time, so that Back ends on the page of the movie.
                    moviePage = { _, onPlayer, _ ->
                        LaunchedEffect(Unit) {
                            if (!opened) onPlayer()
                            opened = true
                        }
                    },
                ),
            )
        }
    }

    override fun arrange(row: ActionRow, hand: Hand) {
        hand.choose("menu_movies")
        hand.compose.waitForIdle()
        models.show(
            when (row.screen) {
                "movie_player_reconnecting" -> TitleState.Reconnecting(movie, 1)
                "movie_player_problem" ->
                    TitleState.Stopped(
                        movie,
                        when {
                            row.condition == "LoginUnreadable" -> StopCause.LoginUnreadable
                            row.part == "check_login" -> StopCause.LoginRefused
                            else -> StopCause.ChannelNotResponding
                        },
                    )
                else -> playing
            },
        )
        if (row.condition == "Controls hidden") models.controls(false)
        hand.compose.waitForIdle()
    }

    override fun calls() =
        models.moviePlayerModel.calls.map { "MoviePlayerViewModel.$it" } + models.pinModel.calls.map { "PinViewModel.$it" }

    override fun answer(row: ActionRow) = when {
        row.then == "Paused" -> models.show(TitleState.Paused(movie))
        row.then == "Loading" -> models.show(TitleState.Loading(movie))
        row.then == "controls hidden" -> models.controls(false)
        row.then.startsWith("Stopped") -> models.show(TitleState.Stopped(movie, StopCause.UserStopped))
        else -> models.controls(true)
    }
}
