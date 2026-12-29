package app.suprnova

import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.catalog.RealMovieLanguages
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The language of the movies on a TV. The fake provider has 8 German movies, each of an even year, and 8 English ones of odd
 * years. The device of the check is English.
 */
@RunWith(AndroidJUnit4::class)
class MovieLanguageTest : TvAppTest() {
    @Test
    fun anotherLanguageIsChosenWithTheRemoteAndStaysAfterARestart() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { parts.hasReadTheMovies() }
        openMovies()
        waitForOnly(odd = true)

        press(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("the button of the language") { nameOf(Locale.ENGLISH) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForFocus("the own language in the list") { text(R.string.movies_language_yours) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("all languages") { text(R.string.movies_all_languages) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("German") { nameOf(Locale.GERMAN) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForOnly(odd = false)
        waitForFocus("the first German movie") { node -> node.texts().any { it.startsWith("The ") } }

        end()
        useNewGraph()
        start()
        waitForChannelList()
        openMovies()
        waitForOnly(odd = false)
    }

    /** Java on a computer treats regular expressions differently from Android, so the examples run here too. */
    @Test
    fun everyExampleOfTheBuildSpecGetsItsLanguage() {
        val lines = javaClass.getResource("/movie-languages.csv")!!.readText().lines().drop(1).filter { it.isNotEmpty() }
        assertEquals(46, lines.size)
        val languages = RealMovieLanguages()
        val wrong = lines.filter { line ->
            val (mark, category, language) = line.split(',')
            languages.of(mark.ifEmpty { null }, category) != language
        }
        assertEquals(emptyList<String>(), wrong)
    }

    private fun openMovies() {
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the topics") { node -> node.texts().none { "Sample" in it } }
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the menu") { text(R.string.common_live_tv) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("the movies of the menu") { text(R.string.common_movies) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun nameOf(language: Locale): String = language.getDisplayLanguage(Locale.ENGLISH)

    /** Waits until there are movies on the screen, and all are of odd years, or all of even ones. */
    private fun waitForOnly(odd: Boolean) = waitFor("only movies of ${if (odd) "odd" else "even"} years", LONG) {
        val years = movies().mapNotNull { card -> card.texts().firstNotNullOfOrNull { it.toIntOrNull() } }
        years.isNotEmpty() && years.all { (it % 2 == 1) == odd }
    }

    private fun movies(): List<AccessibilityNodeInfo> = nodes().filter { node -> node.isClickable && node.texts().any { it.startsWith("The ") } }
}
