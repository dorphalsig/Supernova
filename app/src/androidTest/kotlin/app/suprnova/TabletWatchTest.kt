package app.suprnova

import android.app.UiAutomation
import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.playback.PlayerState
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * From the first start on a tablet to a channel on the full screen: a tap plays it, a swipe plays the next one, turning the
 * tablet keeps it, and Back leads to the list.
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

        // Every state of the player while the tablet turns. A stop or a new start would show in them.
        val states = CopyOnWriteArrayList<PlayerState>()
        val following = graph.scope.launch(Dispatchers.Main) { graph.tuner.state.collect { states += it } }
        turn(upright = !standsUpright())
        waitForPicture()
        following.cancel()
        assertEquals(emptyList<PlayerState>(), states.filterNot { it is PlayerState.Playing && it.channel.card.title == second })

        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { channel()() != null }
        waitFor("the channel to stop", LONG) { playing() == null }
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
