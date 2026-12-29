package app.suprnova

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.fakeprovider.FakeProvider
import org.junit.Test
import org.junit.runner.RunWith

/** The PIN that replaces 1234 of the setup. It starts with 1 too, the key that has the focus on the number pad. */
internal const val RESET_PIN = "1928"

/**
 * The owner forgot the PIN on a TV: with the login of the provider, and without the provider answering, a new one is
 * chosen. Settings opens at once, and the next time only the new PIN works. With the keys of a remote only.
 */
@RunWith(AndroidJUnit4::class)
class PinResetTest : TvAppTest() {
    @Test
    fun theLoginOfTheProviderReplacesTheForgottenPin() {
        start()
        logIn()
        waitFor("the first load", LONG) { parts.hasLoaded() }
        // The stored login is only compared, so no network is needed.
        provider.close()

        openFromHome(R.string.common_settings)
        waitForText(R.string.pin_enter_for_settings)
        waitForFocus("the 1 of the number pad") { "1" in it.texts() }
        moveDownTo(R.string.pin_forgot)
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        waitForFocus("the username") { it.isEditable && text(R.string.common_username) in it.texts() }
        type(FakeProvider.USER)
        moveDownTo(R.string.common_password)
        type(FakeProvider.PASSWORD)
        moveDownTo(R.string.common_continue)
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        waitForText(R.string.pin_new_title)
        enterPin(RESET_PIN)
        waitForText(R.string.pin_new_repeat_title)
        enterPin(RESET_PIN)
        waitForSettings()

        press(KeyEvent.KEYCODE_BACK)
        waitForHome()
        openFromHome(R.string.common_settings)
        waitForText(R.string.pin_enter_for_settings)
        enterPin()
        waitForText(R.string.pin_wrong)
        enterPin(RESET_PIN)
        waitForSettings()
    }

    private fun waitForSettings() = waitForFocus("the section Account", LONG) { text(R.string.settings_account) in it.texts() }
}
