package app.suprnova

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

/** From the login to a playing channel, and a second start. */
@RunWith(AndroidJUnit4::class)
class FirstJoinTest : TvAppTest() {
    @Test
    fun fromTheFirstStartToAPlayingChannelAndAnotherOne() {
        start()
        setUp()
        val first = playFocusedChannel()

        // Another channel from the list.
        press(KeyEvent.KEYCODE_BACK)
        waitForChannelList()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        val second = playFocusedChannel(not = first)

        // Another one without leaving the player.
        press(KeyEvent.KEYCODE_CHANNEL_DOWN)
        waitForPicture(not = second)

        press(KeyEvent.KEYCODE_BACK)
        waitForChannelList()
    }

    @Test
    fun afterARestartTheChannelsAreThereAtOnce() {
        start()
        setUp()
        end()
        useNewGraph()
        provider.requests.clear()

        start()
        waitForChannelList()
        playFocusedChannel()
    }
}
