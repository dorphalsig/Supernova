package app.suprnova

import android.os.Build
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.fakeprovider.FakeProvider
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** From the first start on a tablet to Live TV: the login, the PIN entered twice and the first load. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletFirstStartTest : TabletAppTest() {
    @Test
    fun fromTheFirstStartToLiveTv() {
        start()
        type(text(R.string.common_server_address), provider.address)
        type(text(R.string.common_username), FakeProvider.USER)
        type(text(R.string.common_password), FakeProvider.PASSWORD)
        hideKeyboard()
        tap(button(R.string.common_continue))

        // Back from the second entry leads to the first one, and Back from the first one stays.
        waitForText(R.string.setup_choose_pin_title)
        enter("1234")
        waitForText(R.string.setup_repeat_pin_title)
        press(KeyEvent.KEYCODE_BACK)
        waitForText(R.string.setup_choose_pin_title)
        press(KeyEvent.KEYCODE_BACK)
        waitForText(R.string.setup_choose_pin_title)

        enter("1234")
        waitForText(R.string.setup_repeat_pin_title)
        enter("4321")
        waitForText(R.string.setup_pins_differ)
        enter("1")
        waitFor("the message to go") { !sees(R.string.setup_pins_differ) }
        tap(button(R.string.common_delete_digit))

        enter("1234")
        waitForText(R.string.setup_repeat_pin_title)
        enter("1234")

        // Home opens at once, without the loading screen, and fills by itself.
        waitForHome()
        assertFalse(sees(R.string.loading_title))
        waitFor("the topics and the new movies on Home", LONG) { sees(R.string.home_topics) && sees(R.string.home_movies) }
        openLiveTv()
    }

    private fun enter(digits: String) = digits.forEach { tap(button(it.toString())) }

    private fun waitForText(id: Int) = waitFor("\"${text(id)}\"") { sees(id) }
}
