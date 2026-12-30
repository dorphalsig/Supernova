package app.suprnova

import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.playback.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The provider refuses the login on a tablet: "Check login and address" leads over the PIN to the form, the new password
 * is saved, the same channel plays, and the favorite is still there. By touch.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletLoginChangeTest : TabletAppTest() {
    @Test
    fun theNewPasswordIsSavedAndTheFavoriteStays() {
        start()
        setUp()
        waitFor("the first load", LONG) { graph.hasLoaded() }
        tap(channel())
        val channel = waitForPicture()
        var name = ""
        instrumentation.runOnMainSync { name = (graph.tuner.state.value as PlayerState.Playing).channel.card.name }
        val favorites = graph.markFavorite(channel)
        val row: () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isClickable && name in it.texts() } }
        leaveThePlayer(row)

        provider.password = NEW_PASSWORD
        tap(row)
        waitFor("the refused login", LONG) { sees(R.string.common_login_refused) }
        tap(button(R.string.common_check_login))

        waitFor("the PIN prompt") { sees(R.string.pin_enter_for_settings) }
        "1234".forEach { tap(button(it.toString())) }

        val password = text(R.string.settings_new_password)
        waitFor("the form") { field(password)() != null }
        type(password, NEW_PASSWORD)
        hideKeyboard()
        provider.requests.clear()
        tap(button(R.string.settings_save))

        waitFor("the account without the form", LONG) { field(password)() == null && button(R.string.settings_edit_login)() != null }
        waitFor("the load with the new password", LONG) { provider.wasAskedForChannels() && graph.hasLoaded() }
        graph.assertNewPasswordAndSameFavorites(favorites)

        press(KeyEvent.KEYCODE_BACK)
        // Held upright, Back leads to the list of sections first.
        if (standsUpright()) {
            waitFor("the list of sections") { button(R.string.settings_about)() != null }
            press(KeyEvent.KEYCODE_BACK)
        }
        waitForHome()
        openLiveTv()
        tap(row)
        assertEquals(channel, waitForPicture())
        graph.assertNewPasswordAndSameFavorites(favorites)
    }

    private fun leaveThePlayer(row: () -> AccessibilityNodeInfo?) {
        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { row() != null }
        waitFor("the channel to stop", LONG) { playing() == null }
    }
}
