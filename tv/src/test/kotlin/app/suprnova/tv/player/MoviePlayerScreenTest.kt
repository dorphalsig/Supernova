package app.suprnova.tv.player

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.pressKey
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
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.StopCause
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.MoviePlayerScreenState
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.tv.frame.AppFrame
import app.suprnova.tv.frame.AppTheme
import app.suprnova.tv.frame.Screens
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

@OptIn(ExperimentalTestApi::class)
@Composable
private fun Player(models: FakeViewModels, onBack: () -> Unit = {}) =
    DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(DpSize(960.dp, 540.dp))) {
        AppTheme {
            Box {
                FakeVideoArea().Show(Modifier)
                MoviePlayerScreen(models.moviePlayerModel, models.features, {}, onBack)
            }
        }
    }

@OptIn(ExperimentalTestApi::class)
class MoviePlayerScreenTest : ScreenChecks() {
    private fun ComposeUiTest.press(key: Key) {
        onAllNodes(isFocused()).onLast().performKeyInput { pressKey(key) }
        waitForIdle()
    }

    /** The calls of a press of [key] while the controls are [visible], with the focus on Pause. */
    private fun ComposeUiTest.callsOf(models: FakeViewModels, key: Key, visible: Boolean): List<String> {
        models.controls(false)
        waitForIdle()
        models.controls(visible)
        waitForIdle()
        models.moviePlayerModel.calls.clear()
        press(key)
        return models.moviePlayerModel.calls.toList()
    }

    @Test
    fun theKeysWithHiddenControlsAreThoseOfTheTable() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        val expected = mapOf(
            Key.DirectionCenter to "togglePause()", Key.MediaPlay to "togglePause()", Key.MediaPause to "togglePause()",
            Key.MediaPlayPause to "togglePause()", Key.DirectionLeft to "jump(false)", Key.DirectionRight to "jump(true)",
            Key.MediaRewind to "jump(false)", Key.MediaFastForward to "jump(true)", Key.DirectionUp to "touch()", Key.DirectionDown to "touch()",
        )
        for ((key, call) in expected) assertEquals("$key", listOf(call), callsOf(models, key, visible = false))
    }

    @Test
    fun theKeysWithVisibleControlsAreThoseOfTheTable() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        val expected = mapOf(
            Key.DirectionCenter to "togglePause()", Key.MediaPlay to "togglePause()", Key.MediaPause to "togglePause()",
            Key.MediaPlayPause to "togglePause()", Key.MediaRewind to "jump(false)", Key.MediaFastForward to "jump(true)",
            Key.DirectionLeft to "touch()", Key.DirectionRight to "touch()", Key.DirectionUp to "touch()", Key.DirectionDown to "touch()",
        )
        for ((key, call) in expected) assertEquals("$key", listOf(call), callsOf(models, key, visible = true))
    }

    @Test
    fun theControlsOpenWithTheFocusThatTheKeyAsksFor() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        val expected = mapOf(
            Key.DirectionCenter to "pause", Key.DirectionLeft to "jump_back", Key.DirectionRight to "jump_forward",
            Key.DirectionUp to "pause", Key.DirectionDown to "pause",
        )
        for ((key, part) in expected) {
            callsOf(models, key, visible = false)
            models.controls(true)
            waitForIdle()
            onNodeWithTag(part).assertIsFocused()
        }
    }

    @Test
    fun theArrowsMoveBetweenTheButtonsAndTheBar() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        waitForIdle()
        onNodeWithTag("pause").assertIsFocused()
        press(Key.DirectionLeft)
        onNodeWithTag("jump_back").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("jump(false)", models.moviePlayerModel.calls.last())
        press(Key.DirectionRight)
        press(Key.DirectionRight)
        onNodeWithTag("jump_forward").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("jump(true)", models.moviePlayerModel.calls.last())
        press(Key.DirectionUp)
        onNodeWithTag("time_bar").assertIsFocused()
        models.moviePlayerModel.calls.clear()
        press(Key.DirectionLeft)
        press(Key.DirectionRight)
        assertEquals(listOf("jump(false)", "jump(true)"), models.moviePlayerModel.calls.toList())
        onNodeWithTag("time_bar").assertIsFocused()
        press(Key.DirectionDown)
        onNodeWithTag("pause").assertIsFocused()
    }

    /** The controls show with the first press and take the focus, and the key is still down. */
    @Test
    fun aHeldKeyGoesOnJumpingWhenTheControlsShow() = runComposeUiTest {
        val models = models(ExampleStates.moviePlayer(controlsVisible = false))
        setContent { Player(models) }
        waitForIdle()
        onAllNodes(isFocused()).onLast().performKeyInput { keyDown(Key.DirectionRight) }
        models.controls(true)
        waitForIdle()
        onNodeWithTag("jump_forward").assertIsFocused().performKeyInput {
            advanceEventTime(1_000)
            keyUp(Key.DirectionRight)
        }
        waitForIdle()
        val calls = models.moviePlayerModel.calls.toList()
        assertEquals("jump(true)", calls.first())
        assertTrue("$calls", calls.size > 3 && calls.drop(1).all { it == "jumpHeld(true)" })
    }

    @Test
    fun okThatShowsTheControlsPausesOnlyOnce() = runComposeUiTest {
        val models = models(ExampleStates.moviePlayer(controlsVisible = false))
        setContent { Player(models) }
        waitForIdle()
        onAllNodes(isFocused()).onLast().performKeyInput { keyDown(Key.DirectionCenter) }
        models.show(TitleState.Paused(movie))
        waitForIdle()
        onNodeWithTag("pause").assertIsFocused().performKeyInput { keyUp(Key.DirectionCenter) }
        waitForIdle()
        assertEquals(listOf("togglePause()"), models.moviePlayerModel.calls.toList())
        onNodeWithContentDescription("Play").assertExists()
    }

    @Test
    fun withoutJumpsThereIsOnlyPause() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        waitForIdle()
        press(Key.DirectionLeft)
        onNodeWithTag("jump_back").assertIsFocused()
        models.moviePlayerModel.state.value = ExampleStates.moviePlayer(canSeek = false)
        waitForIdle()
        onNodeWithTag("jump_back").assertDoesNotExist()
        onNodeWithTag("jump_forward").assertDoesNotExist()
        onNodeWithTag("pause").assertIsFocused()
        press(Key.DirectionUp)
        onNodeWithTag("pause").assertIsFocused()
        // A jump key still shows the controls.
        callsOf(models, Key.DirectionLeft, visible = false)
        models.controls(true)
        waitForIdle()
        onNodeWithTag("pause").assertIsFocused()
        // Without a length there is no bar.
        models.moviePlayerModel.state.value = models.moviePlayerModel.state.value.copy(progress = Progress(5_000, 0, canSeek = false, soundNotSupported = true))
        waitForIdle()
        onNodeWithTag("time_bar").assertDoesNotExist()
        onNodeWithTag("length").assertDoesNotExist()
        onNodeWithText("This device can’t play the sound of this movie.").assertExists()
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
    fun eachStateShowsWhatItsRowSays() = runComposeUiTest {
        val models = models()
        models.show(TitleState.Loading(movie))
        setContent { Player(models) }
        waitForIdle()
        onNodeWithTag("title").assertExists()
        onNodeWithTag("progress").assertExists()
        onNodeWithTag("pause").assertDoesNotExist()
        models.show(playing)
        waitForIdle()
        onNodeWithText("24:52").assertExists()
        onNodeWithText("43:00").assertExists()
        onNodeWithText("2026").assertExists()
        onNodeWithTag("progress").assertDoesNotExist()
        models.show(playing.copy(waiting = true))
        waitForIdle()
        onNodeWithTag("progress").assertExists()
        models.controls(false)
        waitForIdle()
        onNodeWithTag("title").assertDoesNotExist()
        models.show(TitleState.Reconnecting(movie, 2))
        waitForIdle()
        onNodeWithText("Stream interrupted").assertExists()
        onNodeWithText("Reconnecting to Paper Harbor. This can take a moment.").assertExists()
        models.show(TitleState.Stopped(movie, StopCause.FormatNotSupported))
        waitForIdle()
        onNodeWithText("This device can’t play this movie").assertExists()
        onNodeWithTag("retry").assertDoesNotExist()
        models.show(TitleState.Stopped(null, StopCause.ChannelGone))
        waitForIdle()
        onNodeWithText("This movie is no longer available").assertExists()
        models.show(TitleState.Stopped(movie, StopCause.AccountExpired(null)))
        waitForIdle()
        onNodeWithText("Your account has ended. Renew it with the provider.").assertExists()
        // The movie loads again, and the keys belong to the player again.
        onNodeWithTag("retry").performSemanticsAction(SemanticsActions.OnClick)
        models.show(playing)
        waitForIdle()
        onNodeWithTag("pause").assertIsFocused()
        models.show(TitleState.Idle)
        waitForIdle()
        onNodeWithTag("title").assertDoesNotExist()
    }

    private fun withTracks(tracks: MovieTracks = ExampleStates.movieTracks) = ExampleStates.moviePlayer().copy(tracks = tracks)

    private fun FakeViewModels.options(open: Boolean) {
        moviePlayerModel.state.value = moviePlayerModel.state.value.copy(optionsOpen = open)
    }

    @Test
    fun eachButtonForSoundAndSubtitlesShowsOnlyWithItsSection() = runComposeUiTest {
        val models = models()
        setContent { Player(models) }
        waitForIdle()
        onNodeWithTag("audio").assertDoesNotExist()
        onNodeWithTag("subtitles").assertDoesNotExist()
        models.moviePlayerModel.state.value = withTracks(ExampleStates.movieTracks.copy(subtitles = emptyList()))
        waitForIdle()
        onNodeWithTag("audio").assertExists()
        onNodeWithTag("subtitles").assertDoesNotExist()
        models.moviePlayerModel.state.value = withTracks(ExampleStates.movieTracks.copy(audio = emptyList()))
        waitForIdle()
        onNodeWithTag("audio").assertDoesNotExist()
        onNodeWithTag("subtitles").assertExists()
    }

    @Test
    fun theOptionsOpenAtTheSectionOfTheButtonAndTheFocusGoesBackToIt() = runComposeUiTest {
        val models = models(withTracks())
        setContent { Player(models) }
        waitForIdle()
        for (part in listOf("jump_forward", "audio", "subtitles")) {
            press(Key.DirectionRight)
            onNodeWithTag(part).assertIsFocused()
        }
        press(Key.DirectionCenter)
        assertEquals("showOptions()", models.moviePlayerModel.calls.last())
        models.options(true)
        waitForIdle()
        // "Off"
        onNodeWithTag("subtitles_1").assertIsFocused()
        press(Key.DirectionUp)
        onNodeWithTag("audio_2").assertIsFocused()
        press(Key.DirectionCenter)
        assertEquals("chooseAudio(1)", models.moviePlayerModel.calls.last())
        models.moviePlayerModel.calls.clear()
        press(Key.MediaPlayPause)
        press(Key.MediaRewind)
        press(Key.DirectionLeft)
        assertEquals(listOf("togglePause()", "jump(false)", "closeOptions()"), models.moviePlayerModel.calls.toList())
        onNodeWithTag("panel").assertDoesNotExist()
        onNodeWithTag("subtitles").assertIsFocused()
    }

    @Test
    fun theOptionsHaveTheLayoutOfTheFrames() {
        val long = ExampleStates.movieTracks.let { tracks -> tracks.copy(audio = tracks.audio.map { it.copy(label = LONG_NAME) }) }
        val states = listOf(
            ScreenState("12e", "movie_player", longNames = null) { Player(models(withTracks())) },
            ScreenState("12f", "movie_player_options", longNames = { Player(models(withTracks(long).copy(optionsOpen = true))) }) {
                Player(models(withTracks().copy(optionsOpen = true)))
            },
        )
        checkLayout(Device.TV, "S12", setOf("movie_player", "movie_player_options"), states)
    }

    @Test
    fun theActionsOfTheOptionsAreThoseOfTheTable() {
        checkNavigation(Device.TV, "S12", setOf("movie_player", "movie_player_options")) { AppOnMoviePlayer() }
    }

    @Test
    fun theLayoutIsThatOfTheFrame() {
        val long = PlayableMovie(movie.card.copy(name = movie.card.name.copy(title = LONG_NAME)), movie.account, 1, null)
        fun state(name: String, screen: String, player: (PlayableMovie) -> TitleState, change: MoviePlayerScreenState.() -> MoviePlayerScreenState = { this }) =
            ScreenState(name, screen, longNames = { Player(models(ExampleStates.moviePlayer(player(long)).change())) }) {
                Player(models(ExampleStates.moviePlayer(player(movie)).change()))
            }
        checkLayout(
            Device.TV, "S07",
            states = listOf(
                state("12", "movie_player", { TitleState.Playing(it, waiting = false) }),
                state("movie_hours", "movie_player", { TitleState.Paused(it) }) { copy(progress = Progress(35_999_000, 35_999_000, true, soundNotSupported = true)) },
                state("movie_loading", "movie_player", { TitleState.Loading(it) }) { copy(controlsVisible = false) },
                state("movie_drop", "movie_player_reconnecting", { TitleState.Reconnecting(it, 1) }) { copy(controlsVisible = false) },
                state("movie_problem", "movie_player_problem", { TitleState.Stopped(it, StopCause.UserStopped) }) { copy(controlsVisible = false) },
            ),
        )
    }

    @Test
    fun theActionsAreThoseOfTheTable() {
        checkNavigation(Device.TV, "S07", setOf("movie_player", "movie_player_reconnecting", "movie_player_problem")) { AppOnMoviePlayer() }
        // "Check login and address" where the stored login can't be read.
        checkNavigation(Device.TV, "S41", setOf("movie_player_problem")) { AppOnMoviePlayer() }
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
        onNodeWithTag("menu_movies").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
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
        app.models.show(playing)
        setContent { app.content() }
        waitForIdle()
        onNodeWithTag("menu_movies").performSemanticsAction(SemanticsActions.OnClick)
        waitForIdle()
        onNodeWithTag("page:movie_player").assertExists()
        app.models.show(TitleState.Ended(movie))
        waitForIdle()
        onNodeWithTag("page:movie_page").assertExists()
        onNodeWithTag("page:movie_player").assertDoesNotExist()
        assertEquals("leave()", app.models.moviePlayerModel.calls.last())
        app.models.show(TitleState.Idle)
        waitForIdle()
        onNodeWithTag("page:movie_page").assertExists()
    }
}

/** The whole frame, so that Back leads to the page of the movie. Movies in the menu opens the movie player. */
private class AppOnMoviePlayer : AppUnderTest {
    val models = FakeViewModels()
    private var opened = false

    override val content: @Composable () -> Unit = {
        CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) {
            AppFrame(
                models,
                Screens(home = { _, events -> LaunchedEffect(Unit) { events.onMenu() } }, movies = { _, _, onMovie, _, _, _ ->
                    LaunchedEffect(Unit) { onMovie(movie.card.movie) }
                }, moviePage = { _, onPlayer, _ ->
                    LaunchedEffect(Unit) {
                        if (!opened) onPlayer()
                        opened = true
                    }
                }),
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
        if (row.screen.startsWith("movie_player") && row.task == "S12") {
            models.moviePlayerModel.state.value = models.moviePlayerModel.state.value.copy(
                tracks = ExampleStates.movieTracks, optionsOpen = row.screen == "movie_player_options",
            )
        }
        if (row.condition == "Controls hidden") models.controls(false)
        hand.compose.waitForIdle()
        if (row.condition == "Focus on the bar") hand.focus("time_bar")
    }

    override fun calls() =
        models.moviePlayerModel.calls.map { "MoviePlayerViewModel.$it" } + models.pinModel.calls.map { "PinViewModel.$it" }

    override fun answer(row: ActionRow) = when {
        row.call == "showOptions" -> models.moviePlayerModel.state.value = models.moviePlayerModel.state.value.copy(optionsOpen = true)
        row.then == "Paused" -> models.show(TitleState.Paused(movie))
        row.then == "Loading" -> models.show(TitleState.Loading(movie))
        row.then.startsWith("Stopped") -> models.show(TitleState.Stopped(movie, StopCause.UserStopped))
        else -> models.controls(true)
    }
}
