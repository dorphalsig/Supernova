package app.suprnova

import android.view.KeyEvent
import app.suprnova.core.R
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Test
import org.junit.runner.RunWith

/** From the login, with a look at the Privacy page, to a playing channel, and a second start. */
@RunWith(AndroidJUnit4::class)
class FirstJoinTest : TvAppTest() {
    @Test
    fun fromTheFirstStartToAPlayingChannelAndAnotherOne() {
        start()
        setUp(withAddress = ::readThePrivacyPage)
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

    /** Left from the form to "Privacy", the page and back. The typed address is still there. */
    private fun readThePrivacyPage() {
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("\"Privacy\"") { text(R.string.setup_privacy) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForText(R.string.setup_privacy_address_note)
        waitForFocus("\"Back\"") { text(R.string.common_back) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForFocus("\"Privacy\" again") { text(R.string.setup_privacy) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForFocus("the typed address") { node -> node.isEditable && node.texts().any { provider.address in it } }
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
