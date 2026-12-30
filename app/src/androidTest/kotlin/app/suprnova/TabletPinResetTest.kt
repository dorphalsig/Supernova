package app.suprnova

import android.os.Build
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.fakeprovider.FakeProvider
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The owner forgot the PIN on a tablet: with the login of the provider, and without the provider answering, a new one is
 * chosen. Settings opens at once, and the next time only the new PIN works. By touch.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletPinResetTest : TabletAppTest() {
    @Test
    fun theLoginOfTheProviderReplacesTheForgottenPin() {
        start()
        logIn()
        waitFor("the first load", LONG) { graph.hasLoaded() }
        // The stored login is only compared, so no network is needed.
        provider.close()

        tap(button(R.string.common_settings))
        waitFor("the PIN prompt") { sees(R.string.pin_enter_for_settings) }
        tap(button(R.string.pin_forgot))

        val username = text(R.string.common_username)
        waitFor("the login form") { field(username)() != null }
        type(username, FakeProvider.USER)
        type(text(R.string.common_password), FakeProvider.PASSWORD)
        hideKeyboard()
        tap(button(R.string.common_continue))

        waitFor("the choice of the new PIN") { sees(R.string.pin_new_title) }
        enterPin(RESET_PIN)
        waitFor("the second entry") { sees(R.string.pin_new_repeat_title) }
        enterPin(RESET_PIN)
        waitForSettings()

        press(KeyEvent.KEYCODE_BACK)
        waitForHome()
        tap(button(R.string.common_settings))
        waitFor("the PIN prompt") { sees(R.string.pin_enter_for_settings) }
        enterPin()
        waitFor("the old PIN to be refused") { sees(R.string.pin_wrong) }
        enterPin(RESET_PIN)
        waitForSettings()
    }

    private fun waitForSettings() = waitFor("Settings", LONG) {
        // An upright tablet opens at the list of the sections, one held sideways has Account beside it.
        sees(R.string.settings_account) && sees(R.string.settings_about)
    }
}
