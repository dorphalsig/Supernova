package app.suprnova.core.screens

import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Tunables
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeTitlePlayer
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.StopCause
import app.suprnova.core.playback.TitleState
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.test.testTimeSource
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** When do the controls show, how far does a jump go, and what does the player hear? */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalCoroutinesApi::class)
class RealMoviePlayerViewModelTest {
    private val movie = ExampleStates.playedMovie
    private val playing = TitleState.Playing(movie, waiting = false)
    private val calls = Calls()
    private val player = MutableStateFlow<TitleState>(TitleState.Idle)
    private val progress = MutableStateFlow(Progress(600_000, 6_000_000, canSeek = true, soundNotSupported = false))
    private val tracks = MutableStateFlow(MovieTracks(emptyList(), emptyList()))
    private val main = StandardTestDispatcher()
    private val almost = Tunables.CONTROLS_TIME - 1.milliseconds

    @Before fun prepare() {
        Dispatchers.setMain(main)
        calls.set("state", player)
        calls.set("progress", progress)
        calls.set("tracks", tracks)
    }

    @After fun end() = Dispatchers.resetMain()

    /** Also ends the model, so that no test leaves a collector behind. */
    private fun modelTest(test: suspend TestScope.(RealMoviePlayerViewModel) -> Unit) = runTest(main) {
        val store = ViewModelStore()
        val model = RealMoviePlayerViewModel(FakeTitlePlayer(calls), testTimeSource).also { store.put("player", it) }
        runCurrent()
        test(model)
        store.clear()
    }

    private fun TestScope.show(state: TitleState) {
        player.value = state
        runCurrent()
    }

    private fun TestScope.pass(time: kotlin.time.Duration) {
        advanceTimeBy(time)
        runCurrent()
    }

    /** The calls that change something, without the reads of the state. */
    private fun told() = calls.made.filter { it.first != "state" && it.first != "progress" && it.first != "tracks" }

    private fun RealMoviePlayerViewModel.controls() = state.value.controlsVisible

    @Test
    fun theControlsShowAfterTheStartAndAfterEachPressAndThenHide() = modelTest { model ->
        show(TitleState.Loading(movie))
        assertFalse(model.controls())
        show(playing)
        assertTrue(model.controls())
        pass(almost)
        assertTrue(model.controls())
        model.touch()
        pass(almost)
        assertTrue(model.controls())
        pass(1.milliseconds)
        assertFalse(model.controls())
        // Waiting for data is no new start.
        show(playing.copy(waiting = true))
        show(playing)
        assertFalse(model.controls())
        model.touch()
        assertTrue(model.controls())
        model.hideControls()
        assertFalse(model.controls())
    }

    @Test
    fun theControlsStayDuringAPauseAndHideAfterIt() = modelTest { model ->
        show(playing)
        model.togglePause()
        assertEquals("pause", told().last().first)
        show(TitleState.Paused(movie))
        pass(Tunables.CONTROLS_TIME * 3)
        assertTrue(model.controls())
        model.hideControls()
        model.touch()
        pass(Tunables.CONTROLS_TIME * 3)
        assertTrue(model.controls())
        model.togglePause()
        assertEquals("goOn", told().last().first)
        show(playing)
        pass(almost)
        assertTrue(model.controls())
        pass(1.milliseconds)
        assertFalse(model.controls())
    }

    @Test
    fun aDropAProblemAndTheEndHaveNoControls() = modelTest { model ->
        for (state in listOf(
            TitleState.Reconnecting(movie, 1), TitleState.Stopped(movie, StopCause.NoNetwork), TitleState.Ended(movie), TitleState.Idle,
            TitleState.Loading(movie),
        )) {
            show(playing)
            show(state)
            assertEquals(state, model.state.value.player)
            assertFalse("$state", model.controls())
            model.touch()
            model.togglePause()
            assertFalse("$state", model.controls())
        }
        assertEquals(emptyList<Any>(), told())
        // The movie goes on by itself after a drop.
        show(TitleState.Reconnecting(movie, 1))
        show(playing)
        assertFalse(model.controls())
    }

    @Test
    fun theControlsStayWhileTheOptionsAreOpen() = modelTest { model ->
        show(playing)
        model.showOptions()
        assertTrue(model.state.value.optionsOpen)
        pass(Tunables.CONTROLS_TIME * 3)
        assertTrue(model.controls())
        model.hideControls()
        model.touch()
        model.jump(forward = true, held = false)
        pass(Tunables.CONTROLS_TIME * 3)
        assertTrue(model.controls())
        // A pause and its end keep them too.
        show(TitleState.Paused(movie))
        show(playing)
        pass(Tunables.CONTROLS_TIME * 3)
        assertTrue(model.controls())
        assertTrue(model.state.value.optionsOpen)
        model.closeOptions()
        assertFalse(model.state.value.optionsOpen)
        pass(almost)
        assertTrue(model.controls())
        pass(1.milliseconds)
        assertFalse(model.controls())
    }

    @Test
    fun aProblemAndTheEndCloseTheOptions() = modelTest { model ->
        for (state in listOf(TitleState.Reconnecting(movie, 1), TitleState.Stopped(movie, StopCause.NoNetwork), TitleState.Ended(movie))) {
            show(playing)
            model.showOptions()
            show(state)
            assertFalse("$state", model.state.value.optionsOpen)
        }
        show(TitleState.Loading(movie))
        model.showOptions()
        assertFalse(model.state.value.optionsOpen)
    }

    @Test
    fun theTracksAreInTheStateAndAChoiceGoesToThePlayer() = modelTest { model ->
        show(playing)
        val found = ExampleStates.movieTracks
        tracks.value = found
        runCurrent()
        assertEquals(found, model.state.value.tracks)
        model.chooseAudio("1")
        model.chooseSubtitles("2")
        model.chooseSubtitles(null)
        assertEquals(
            listOf("selectAudio" to listOf("1"), "selectSubtitles" to listOf("2"), "selectSubtitles" to listOf(null)),
            told().takeLast(3),
        )
    }

    @Test
    fun aHeldKeyJumpsFurtherAfterAWhile() = modelTest { model ->
        show(playing)
        fun jump(forward: Boolean, held: Boolean): Long {
            val from = progress.value.positionMs
            model.jump(forward, held)
            val to = told().last().second.single() as Long
            progress.value = progress.value.copy(positionMs = to)
            return to - from
        }
        val step = Tunables.SEEK_STEP.inWholeMilliseconds
        val far = Tunables.SEEK_HOLD_STEP.inWholeMilliseconds
        assertEquals(step, jump(forward = true, held = false))
        pass(Tunables.SEEK_HOLD_AFTER - 1.milliseconds)
        assertEquals(step, jump(forward = true, held = true))
        pass(1.milliseconds)
        assertEquals(far, jump(forward = true, held = true))
        // Another press and another direction begin anew.
        assertEquals(step, jump(forward = true, held = false))
        pass(Tunables.SEEK_HOLD_AFTER)
        assertEquals(-step, jump(forward = false, held = true))
        pass(Tunables.SEEK_HOLD_AFTER)
        assertEquals(-far, jump(forward = false, held = true))
        // Each jump is a press for the controls.
        pass(almost)
        assertTrue(model.controls())
        runCurrent()
        assertEquals(progress.value, model.state.value.progress)
    }

    @Test
    fun theOtherCommandsGoToThePlayer() = modelTest { model ->
        show(playing)
        model.seekTo(90_000)
        model.retry()
        model.stopTrying()
        model.leave()
        assertEquals(listOf("seekTo" to listOf<Any?>(90_000L), "retry" to emptyList(), "stopTrying" to emptyList(), "stop" to emptyList()), told())
    }

    @Test
    fun aPlaceHasHoursOnlyFromOneHourOn() {
        assertEquals("24:52", placeText(1_492_999))
        assertEquals("1:24:52", placeText(5_092_000))
        assertEquals("0:05", placeText(5_000))
        assertEquals("0:00", placeText(0))
    }
}
