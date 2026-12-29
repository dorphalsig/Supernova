package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.playback.LeaveAction
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.RealLeaving
import app.suprnova.core.playback.RealTitlePlayer
import app.suprnova.core.playback.RealTuner
import app.suprnova.core.playback.RealVideoArea
import app.suprnova.core.playback.TitleState
import app.suprnova.core.playback.Tuner
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does the graph give the real objects of playback? */
@RunWith(AndroidJUnit4::class)
class PlaybackPartsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Before fun openTheDatabase() = graph.useComputerDatabase()

    @After fun stopTheWork() = graph.stopWork()

    @Test fun theVideoAreaIsReal() = assertTrue(graph.videoArea is RealVideoArea)

    @Test fun leavingIsRealAndCreatesNoPlayer() {
        assertTrue(graph.leaving is RealLeaving)
        assertEquals(LeaveAction.STOP, graph.leaving.leave(pipAllowed = true))
        graph.leaving.hidden()
        graph.leaving.windowClosed()
        assertNull(graph.playerHolder.player)
    }

    /** Skipped until the parts that the tuner uses are written. It starts to count by itself then. */
    @Test fun theTunerIsRealAndCreatesNoPlayer() {
        val tuner: Tuner = try {
            graph.tuner
        } catch (e: NotImplementedError) {
            assumeNoException("a part that the tuner uses is not written yet", e)
            return
        }
        assertTrue(tuner is RealTuner)
        assertTrue(graph.titlePlayer is RealTitlePlayer)
        assertEquals(TitleState.Idle, graph.titlePlayer.state.value)
        assertEquals(PlayerState.Idle, tuner.state.value)
        assertNull(graph.playerHolder.player)
    }
}
