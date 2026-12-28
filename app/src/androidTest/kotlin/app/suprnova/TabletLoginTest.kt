package app.suprnova

import android.app.UiAutomation
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.WindowInsets
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.fakeprovider.FakeProvider
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The login on a tablet with the real app, the real CoreGraph and a fake provider, by touch, with the on-screen keyboard
 * of the device, held sideways and upright.
 */
@RunWith(AndroidJUnit4::class)
// The height of the keyboard is read with calls of Android 11. The tablet check runs on a newer one.
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletLoginTest : TabletAppTest() {
    @Test
    fun theKeyboardNeverCoversTheFieldAndTheLoginLeadsToThePin() {
        start()

        // A second address makes the form as long as it gets without a message.
        tap(button(R.string.common_add_address))
        val second = texts.getString(R.string.common_server_address_number, "2")
        val labels = listOf(
            text(R.string.common_server_address), second, text(R.string.common_username),
            text(R.string.common_password), text(R.string.setup_account_name),
        )
        val typed = "sample"
        for (upright in listOf(false, true)) {
            hideKeyboard()
            hold(upright)
            // A tap into each field while the keyboard is closed.
            for (label in labels) {
                hideKeyboard()
                tap(field(label))
                assertAboveKeyboard(label, upright)
            }
            // From field to field while the keyboard stays open.
            hideKeyboard()
            tap(field(labels.first()))
            for (label in labels.drop(1)) {
                press(KeyEvent.KEYCODE_ENTER)
                assertAboveKeyboard(label, upright)
            }
        }

        // What is typed stays when the tablet is turned, here with the open keyboard.
        type(text(R.string.common_username), typed)
        hold(upright = false)
        waitFor("the typed name after turning") { typed in field(text(R.string.common_username))()?.texts().orEmpty() }

        hideKeyboard()
        tap(button(texts.getString(R.string.common_remove_address, "2")))
        type(text(R.string.common_server_address), provider.address)
        type(text(R.string.common_username), FakeProvider.USER, replacing = typed.length)
        val wrong = "wrong"
        type(text(R.string.common_password), wrong)
        hideKeyboard()
        tap(button(R.string.common_continue))
        waitFor("the message of a wrong login") { sees(R.string.common_login_wrong) }

        type(text(R.string.common_password), FakeProvider.PASSWORD, replacing = wrong.length)
        hideKeyboard()
        tap(button(R.string.common_continue))
        waitFor("the step of the PIN") { sees(R.string.setup_choose_pin_title) }
    }

    /** Turns the tablet and waits for the window to follow. */
    private fun hold(upright: Boolean) {
        if (isUpright() != upright) {
            automation.setRotation(UiAutomation.ROTATION_FREEZE_0)
            SystemClock.sleep(2_000)
            if (isUpright() != upright) automation.setRotation(UiAutomation.ROTATION_FREEZE_90)
        }
        waitFor(if (upright) "the upright screen" else "the sideways screen") { isUpright() == upright }
        steady { nodes().map { it.bounds() } }
    }

    private fun isUpright(): Boolean = window { view -> view.height > view.width }

    /** The field with the focus is the one with [label], and all of it is above the keyboard. */
    private fun assertAboveKeyboard(label: String, upright: Boolean) {
        waitFor("the keyboard and the focus on $label") { keyboardTop() != null && focusedField()?.texts()?.contains(label) == true }
        // The keyboard slides in, and then the form scrolls.
        val (top, bounds) = steady { keyboardTop() to focusedField()?.bounds() }
        if (top == null || bounds == null) throw AssertionError("The keyboard or the focus on \"$label\" went away")
        val whole = 55 * texts.displayMetrics.density
        Log.i("TestResult", "${if (upright) "upright" else "sideways"}, $label: field $bounds, keyboard from $top")
        // Android hears only the visible part of a field. If that is lower than a touch target, Compose reports 48 dp
        // from the upper edge instead, which can reach below the keyboard. So a whole field also has its full height.
        if (bounds.bottom > top || bounds.height() < whole) {
            throw AssertionError("The keyboard covers \"$label\": field $bounds, keyboard from $top")
        }
    }
}
