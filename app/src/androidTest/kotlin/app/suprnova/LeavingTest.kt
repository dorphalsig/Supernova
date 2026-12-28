package app.suprnova

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.os.SystemClock
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.graph.CoreGraph
import app.suprnova.core.playback.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the Home button on the TV end a video and free the one connection of the account? */
@RunWith(AndroidJUnit4::class)
class LeavingTest : TvAppTest() {
    private val tuner get() = ((ApplicationProvider.getApplicationContext<Context>() as SuprnovaApp).parts as CoreGraph).tuner

    @Test
    fun homeDuringAVideoStopsTheTuner() {
        start()
        setUp()
        playFocusedChannel()
        assertTrue(provider.state(), "streaming: 1" in provider.state())

        InstrumentationRegistry.getInstrumentation().uiAutomation.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)

        SystemClock.sleep(15 * SECOND)
        for (command in listOf("dumpsys activity activities", "dumpsys window windows", "cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.HOME")) {
            android.os.ParcelFileDescriptor.AutoCloseInputStream(
                InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command),
            ).bufferedReader().readLines().filter { l -> listOf("Hist #", "state=", "mResumed", "mFocused", "fullscreen=", "Stack #", "name=", "Window #", "visible").any { it in l } }
                .take(90).forEach { android.util.Log.i("TestResult", "DIAG $it") }
        }

        // Only Tuner.stop leads to Idle. A channel that ends by itself is Stopped.
        waitFor("the end of the channel") { tuner.state.value == PlayerState.Idle }
        waitFor("the closed connection") { "streaming: 0" in provider.state() }
        val requests = provider.requests.count { it.startsWith("live/") }
        SystemClock.sleep(5 * SECOND)
        assertEquals("Nothing opens a stream while the app is away", requests, provider.requests.count { it.startsWith("live/") })
    }
}
