package app.suprnova

import android.content.res.Configuration
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.playback.PlayerState
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith

/**
 * From the first start on a tablet to a channel on the full screen: a tap plays it, a swipe plays the next one, turning the
 * tablet and dark mode keep it, the system bars are hidden meanwhile, and Back leads to the list.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletWatchTest : TabletAppTest() {
    @Test
    fun aTapPlaysAChannelAndASwipeTheNextOne() {
        start()
        setUp()

        tap(channel())
        val first = waitForPicture()
        swipeUp()
        val second = waitForPicture(not = first)
        waitFor("the system bars to hide") { visibleBars() == 0 }

        // Every state of the player while the tablet turns. A stop or a new start would show in them.
        val states = CopyOnWriteArrayList<PlayerState>()
        val following = graph.scope.launch(Dispatchers.Main) { graph.tuner.state.collect { states += it } }
        turn(upright = !standsUpright())
        waitForPicture()

        // Dark mode changes, as in the evening. The activity and the stream stay.
        val shown = window { it }
        val streams = streamRequests()
        val wasDark = isDark()
        try {
            setDark(!wasDark)
            steady { streamRequests() to playing() }
            assertSame("The activity started again", shown, window { it })
            assertEquals(streams, streamRequests())
            assertEquals(second, playing())
            waitForPicture()
            assertEquals("visible system bars", 0, visibleBars())
        } finally {
            setDark(wasDark)
        }
        following.cancel()
        assertEquals(emptyList<PlayerState>(), states.filterNot { it is PlayerState.Playing && it.channel.card.title == second })

        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { channel()() != null }
        waitFor("the channel to stop", LONG) { playing() == null }
        waitFor("the system bars to come back") { visibleBars() == 2 }
    }

    /** How many of the status bar and the navigation bar are visible. */
    private fun visibleBars(): Int = window { view ->
        listOf(WindowInsets.Type.statusBars(), WindowInsets.Type.navigationBars()).count { view.rootWindowInsets.isVisible(it) }
    }

    private fun streamRequests(): List<String> = provider.requests.filter { it.startsWith("live/") }

    private fun isDark(): Boolean = window {
        it.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    }

    private fun setDark(dark: Boolean) {
        automation.executeShellCommand("cmd uimode night ${if (dark) "yes" else "no"}").close()
        waitFor("dark mode to be $dark") { isDark() == dark }
    }

    /** A finger that moves from the lower part of the screen upwards. */
    private fun swipeUp() {
        val (width, height) = window { it.width to it.height }
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, width / 2f, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, height * 0.7f)
        for (step in 1..10) send(MotionEvent.ACTION_MOVE, height * (0.7f - 0.04f * step))
        send(MotionEvent.ACTION_UP, height * 0.3f)
        instrumentation.waitForIdleSync()
    }
}
