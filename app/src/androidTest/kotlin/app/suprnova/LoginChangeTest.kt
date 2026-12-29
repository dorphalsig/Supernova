package app.suprnova

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The provider refuses the login on a TV: "Check login and address" leads over the PIN to the form, the new password is
 * saved, the same channel plays, and the favorite is still there. With the keys of a remote only.
 */
@RunWith(AndroidJUnit4::class)
class LoginChangeTest : TvAppTest() {
    @Test
    fun theNewPasswordIsSavedAndTheFavoriteStays() {
        start()
        setUp()
        waitFor("the first load", LONG) { parts.hasLoaded() }
        val channel = playFocusedChannel()
        val favorites = parts.markFavorite(channel)
        press(KeyEvent.KEYCODE_BACK)
        waitForChannelList()

        provider.password = NEW_PASSWORD
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForText(R.string.common_login_refused)
        waitForFocus("\"Retry\"") { text(R.string.common_retry) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForFocus("\"Check login and address\"") { text(R.string.common_check_login) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        waitForText(R.string.pin_enter_for_settings)
        waitForFocus("the 1 of the number pad") { "1" in it.texts() }
        for (key in listOf(KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2, KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4)) press(key)

        waitForFocus("the saved address") { node -> node.isEditable && node.texts().any { "127.0.0.1" in it } }
        moveDownTo(R.string.settings_new_password)
        type(NEW_PASSWORD)
        moveDownTo(R.string.settings_save)
        provider.requests.clear()
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        waitForFocus("\"Edit\" of the account", LONG) { text(R.string.settings_edit_login) in it.texts() }
        waitFor("the load with the new password", LONG) { provider.wasAskedForChannels() && parts.hasLoaded() }
        parts.assertNewPasswordAndSameFavorites(favorites)

        // Back to the list of the sections, then out of Settings.
        press(KeyEvent.KEYCODE_BACK)
        waitForFocus("the section Account") { text(R.string.settings_account) in it.texts() }
        press(KeyEvent.KEYCODE_BACK)
        waitForChannelList()
        assertEquals(channel, playFocusedChannel())
        parts.assertNewPasswordAndSameFavorites(favorites)
    }
}
