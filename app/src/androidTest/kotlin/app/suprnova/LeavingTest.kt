package app.suprnova

import android.content.Context
import android.content.Intent
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.playback.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the way to the home screen of the TV end a video and free the one connection of the account? */
@RunWith(AndroidJUnit4::class)
class LeavingTest : TvAppTest() {
    private val app = ApplicationProvider.getApplicationContext<Context>() as SuprnovaApp
    private val tuner get() = (app.parts as CoreGraph).tuner

    @Test
    fun leavingDuringAVideoStopsTheTuner() {
        start()
        setUp()
        playFocusedChannel()
        assertTrue(provider.state(), "streaming: 1" in provider.state())

        // What the Home button does. The emulator ignores the button itself when a test presses it.
        app.startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))

        // Only Tuner.stop leads to Idle. A channel that ends by itself is Stopped.
        waitFor("the end of the channel") { tuner.state.value == PlayerState.Idle }
        waitFor("the closed connection") { "streaming: 0" in provider.state() }
        val requests = provider.requests.count { it.startsWith("live/") }
        SystemClock.sleep(5 * SECOND)
        assertEquals("Nothing opens a stream while the app is away", requests, provider.requests.count { it.startsWith("live/") })
    }
}
