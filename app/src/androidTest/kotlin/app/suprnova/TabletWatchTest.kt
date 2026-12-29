package app.suprnova

import android.content.res.Configuration
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.MotionEvent
import android.view.WindowInsets
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.playback.PlayerState
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * From the first start on a tablet to a channel on the full screen and back. The controls and the hint show, a tap removes
 * the hint, the buttons and a swipe change the channel, turning the tablet and dark mode keep it, the system bars are
 * hidden with the controls, and the arrow and a swipe from the side lead to the list.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletWatchTest : TabletAppTest() {
    @Test
    fun aChannelIsWatchedChangedAndLeft() {
        start()
        setUp()

        tap(channel())
        waitFor("the controls and the hint") { button(R.string.common_back)() != null && sees(R.string.player_tap_hint) }
        val first = waitForPicture()
        waitForNoControls()
        assertTrue("The hint left with the controls", sees(R.string.player_tap_hint))

        tapThePicture()
        waitFor("the controls without the hint") { !sees(R.string.player_tap_hint) && button(R.string.common_back)() != null }
        tapAtOnce(button(R.string.player_channel_up))
        val second = waitForPicture(not = first)
        swipeUp()
        val third = waitForPicture(not = second)
        waitForNoControls()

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
            assertEquals(third, playing())
            waitForPicture()
            assertEquals("visible system bars", 0, visibleBars())
        } finally {
            setDark(wasDark)
        }
        following.cancel()
        assertEquals(emptyList<PlayerState>(), states.filterNot { it is PlayerState.Playing && it.channel.card.title == third })

        val name = playingName()
        tapThePicture()
        tapAtOnce(button(R.string.common_back))
        waitForTheList(name)
    }

    @Test
    fun aSwipeFromTheLeftLeavesTheChannel() {
        val before = shell("settings get secure navigation_mode")
        try {
            shell("cmd overlay enable-exclusive --category $NAVIGATION.gestural")
            val gestures = isInTime { shell("settings get secure navigation_mode") == GESTURES }
            if (!gestures) Log.i("TestResult", "The emulator has no gesture navigation")
            assumeTrue("The emulator has no gesture navigation", gestures)
            start()
            setUp()
            tap(channel())
            waitForPicture()
            waitForNoControls()
            val name = playingName()
            // The first tap removes the hint and shows the controls, and with them the bars.
            tapThePicture()
            waitFor("the controls and the bars") { button(R.string.common_back)() != null && visibleBars() == 2 }
            swipeFromTheLeft()
            waitForTheList(name)
        } finally {
            if (before != GESTURES) shell("cmd overlay enable-exclusive --category $NAVIGATION.threebutton")
        }
    }

    private fun waitForNoControls() = waitFor("the controls and the system bars to hide") {
        button(R.string.common_back)() == null && visibleBars() == 0
    }

    /** The list, with [name] in view, after the channel has stopped. */
    private fun waitForTheList(name: String) {
        waitFor("the list with $name in view", LONG) { nodes().any { it.isClickable && it.isVisibleToUser && name in it.texts() } }
        waitFor("the channel to stop", LONG) { playing() == null }
        waitFor("the system bars to come back") { visibleBars() == 2 }
    }

    private fun playingName(): String {
        var name = ""
        instrumentation.runOnMainSync { name = (graph.tuner.state.value as PlayerState.Playing).channel.card.name }
        return name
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
        move(width / 2f, height * 0.7f, width / 2f, height * 0.3f)
    }

    /** A finger that moves from the left edge to the middle: the Back gesture. */
    private fun swipeFromTheLeft() {
        val (width, height) = window { it.width to it.height }
        move(1f, height / 2f, width / 2f, height / 2f)
    }

    private fun tapThePicture() {
        val (width, height) = window { it.width to it.height }
        move(width / 2f, height / 2f, width / 2f, height / 2f, steps = 0)
    }

    /**
     * Taps [node] as soon as it is there. [tap] waits a second for the screen to come to rest, which is long for controls
     * that hide after a few seconds, and they do not move.
     */
    private fun tapAtOnce(node: () -> AccessibilityNodeInfo?) {
        var found: AccessibilityNodeInfo? = null
        waitFor("something to tap") {
            found = node()
            found != null
        }
        val bounds = checkNotNull(found).bounds()
        move(bounds.exactCenterX(), bounds.exactCenterY(), bounds.exactCenterX(), bounds.exactCenterY(), steps = 0)
    }

    /** A finger that goes down, moves in [steps] and is lifted. Without steps it is a tap. */
    private fun move(fromX: Float, fromY: Float, toX: Float, toY: Float, steps: Int = 10) {
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, x: Float, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, x, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, fromX, fromY)
        for (step in 1..steps) {
            // The system takes a gesture from the edge by its speed, so the finger takes its time.
            SystemClock.sleep(16)
            send(MotionEvent.ACTION_MOVE, fromX + (toX - fromX) * step / steps, fromY + (toY - fromY) * step / steps)
        }
        send(MotionEvent.ACTION_UP, toX, toY)
        instrumentation.waitForIdleSync()
    }

    /** Runs a command and returns what it says, once it has ended. */
    private fun shell(command: String): String =
        ParcelFileDescriptor.AutoCloseInputStream(automation.executeShellCommand(command)).bufferedReader().use { it.readText().trim() }

    private fun isInTime(isSo: () -> Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 10_000
        while (!isSo()) {
            if (SystemClock.uptimeMillis() > end) return false
            SystemClock.sleep(200)
        }
        return true
    }

    private companion object {
        const val NAVIGATION = "com.android.internal.systemui.navbar"

        /** The value of navigation_mode with gesture navigation. */
        const val GESTURES = "2"
    }
}
