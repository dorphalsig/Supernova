package app.suprnova

import android.app.UiAutomation
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowInsets
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.fakeprovider.FakeProvider
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * From the first start on a tablet to a channel on the full screen: a tap plays it, a swipe plays the next one, turning the
 * tablet and dark mode keep it, the system bars are hidden meanwhile, and Back leads to the list.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletWatchTest : TabletAppTest() {
    /** Android explains full screen the first time, in a window that lies over the app. */
    @Before
    fun noHintAboutFullScreen() {
        automation.executeShellCommand("settings put secure immersive_mode_confirmations confirmed").close()
    }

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
        val wasUpright = isUpright()
        // Which rotation is upright depends on the natural orientation of the device, so both are tried.
        automation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        if (!turnedFrom(wasUpright)) automation.setRotation(UiAutomation.ROTATION_FREEZE_0)
        waitFor("the screen to turn") { isUpright() != wasUpright }
        steady { window { it.width to it.height } }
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

    private fun setUp() {
        type(text(R.string.common_server_address), provider.address)
        type(text(R.string.common_username), FakeProvider.USER)
        type(text(R.string.common_password), FakeProvider.PASSWORD)
        hideKeyboard()
        tap(button(R.string.common_continue))
        for (title in listOf(R.string.setup_choose_pin_title, R.string.setup_repeat_pin_title)) {
            waitFor("\"${text(title)}\"") { sees(title) }
            "1234".forEach { tap(button(it.toString())) }
        }
        waitFor("the start button", LONG) { button(R.string.loading_start)() != null }
        tap(button(R.string.loading_start))
        waitFor("the channels of Live TV", LONG) { channel()() != null }
    }

    private fun playing(): TitleId? {
        var channel: TitleId? = null
        instrumentation.runOnMainSync { channel = (graph.tuner.state.value as? PlayerState.Playing)?.channel?.card?.title }
        return channel
    }

    /** Waits until a channel other than [not] plays and its picture is on the screen. */
    private fun waitForPicture(not: TitleId? = null): TitleId {
        var channel: TitleId? = null
        waitFor("a playing channel other than $not", LONG) {
            channel = playing()
            channel != null && channel != not
        }
        waitFor("the picture of the channel", LONG) { showsPicture() }
        Log.i("TestResult", "Channel ${channel?.value} plays, and its picture is on the screen")
        return checkNotNull(channel)
    }

    /** Is the middle of the screen a picture? Without one it is black, but for the small progress ring. */
    private fun showsPicture(): Boolean {
        val screen = automation.takeScreenshot() ?: return false
        val middle = Rect(screen.width / 4, screen.height / 4, screen.width * 3 / 4, screen.height * 3 / 4)
        val points = (0 until 400).map { screen.getPixel(middle.left + it % 20 * middle.width() / 20, middle.top + it / 20 * middle.height() / 20) }
        return points.count { maxOf(Color.red(it), Color.green(it), Color.blue(it)) > 60 } > points.size / 4
    }

    private fun isUpright(): Boolean = window { view -> view.height > view.width }

    /** Whether the screen turns away from [upright] within a few seconds. */
    private fun turnedFrom(upright: Boolean): Boolean {
        val end = SystemClock.uptimeMillis() + 5_000
        while (SystemClock.uptimeMillis() < end) {
            if (isUpright() != upright) return true
            SystemClock.sleep(200)
        }
        return false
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
