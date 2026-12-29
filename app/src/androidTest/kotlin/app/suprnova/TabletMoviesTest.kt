package app.suprnova

import android.os.Build
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** More movies than the screen of a tablet holds, so that the wall can be scrolled. */
private const val COUNT = 500

/**
 * Movies on a tablet: from the rail to the wall, scrolled, to the page of a movie and back, to the movies of another language,
 * and on to a channel of Live TV.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletMoviesTest : TabletAppTest() {
    @Test
    fun theWallScrollsKeepsItsPlaceAndLiveTvPlaysAfterwards() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        graph.addMovies(COUNT)

        tap(button(R.string.common_movies))
        waitFor("the movies", LONG) { cards().isNotEmpty() }
        val atTheTop = steady { titles() }
        repeat(2) { swipeUp() }
        val scrolled = steady { titles() }
        waitFor("other movies than at the top") { scrolled.none { it in atTheTop.take(1) } }

        // A card in the middle of the screen, which is there as a whole.
        val title = scrolled[scrolled.size / 2]
        val place = checkNotNull(card(title)()).bounds()
        tap(card(title))
        waitFor("the page of the movie") { button(R.string.common_back)() != null }
        press(KeyEvent.KEYCODE_BACK)
        waitFor("the same card at the same place") { card(title)()?.bounds() == place }
        assertEquals(scrolled, steady { titles() })

        chooseGerman()

        tap(button(R.string.common_live_tv))
        waitFor("the channels of Live TV", LONG) { channel()() != null }
        tap(channel())
        waitForPicture()
    }

    /** The added movies are English. The fake provider has 8 German ones, each of an even year and with a title in "The". */
    private fun chooseGerman() {
        tap(button(Locale.ENGLISH.getDisplayLanguage(texts.configuration.locales[0])))
        waitFor("the menu of the languages") { sees(R.string.movies_all_languages) }
        tap(button(Locale.GERMAN.getDisplayLanguage(texts.configuration.locales[0])))
        waitFor("the German movies only") {
            val shown = nodes().filter { it.isClickable }.map { it.texts() }
            val german = shown.filter { card -> card.any { it.startsWith("The ") } }
            german.isNotEmpty() && shown.none { card -> card.any { it.startsWith("Movie ") } } &&
                german.all { card -> card.any { it.toIntOrNull()?.rem(2) == 0 } }
        }
    }

    private fun cards(): List<AccessibilityNodeInfo> = nodes().filter { node -> node.isClickable && node.texts().any { it.startsWith("Movie ") } }

    private fun titles(): List<String> = cards().map { card -> card.texts().first { it.startsWith("Movie ") } }

    private fun card(title: String): () -> AccessibilityNodeInfo? = { cards().firstOrNull { title in it.texts() } }

    /** A finger that moves from the lower part of the screen upwards, slowly enough that the list does not fly on. */
    private fun swipeUp() {
        val (width, height) = window { it.width to it.height }
        val start = SystemClock.uptimeMillis()
        fun send(action: Int, y: Float) {
            val event = MotionEvent.obtain(start, SystemClock.uptimeMillis(), action, width / 2f, y, 0)
            event.source = InputDevice.SOURCE_TOUCHSCREEN
            automation.injectInputEvent(event, true)
            event.recycle()
        }
        send(MotionEvent.ACTION_DOWN, height * 0.8f)
        for (step in 1..20) {
            SystemClock.sleep(20)
            send(MotionEvent.ACTION_MOVE, height * (0.8f - 0.03f * step))
        }
        send(MotionEvent.ACTION_UP, height * 0.2f)
        instrumentation.waitForIdleSync()
    }
}
