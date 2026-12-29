package app.suprnova

import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test
import org.junit.runner.RunWith

/** Home on the tablet, from the first start: to a topic, a channel, a movie and every entry of the menu, each with the way back. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletHomeTest : TabletAppTest() {
    @Test
    fun fromHomeToEverythingAndBack() {
        start()
        logIn()
        assertFalse("The loading screen opened by itself", sees(R.string.loading_title))
        waitFor("the whole first load", LONG) { graph.hasReadTheLists() }
        waitFor("the topics and the new movies on Home", LONG) { sees(R.string.home_topics) && sees(R.string.home_movies) }

        // A topic. Live TV opens with it.
        tap { nodes().firstOrNull { card -> card.isClickable && card.texts().any { it.matches(Regex("\\d+ channels")) } } }
        waitFor("the channels of the topic", LONG) { channel()() != null }
        val (first, firstName) = watch(channel())
        val (_, secondName) = watch { nodes().firstOrNull { it.isClickable && isChannel(it) && firstName !in it.texts() } }
        back()

        // A channel. The one watched last stands first.
        waitFor("$secondName first on Home", LONG) { recent() == listOf(secondName, firstName) }
        tap { nodes().firstOrNull { it.isClickable && firstName in it.texts() } }
        assertEquals(first, waitForPicture())
        back()
        waitFor("$firstName first on Home", LONG) { onHome() && recent() == listOf(firstName, secondName) }
        waitFor("the channel to stop") { playing() == null }

        // A movie.
        tap { nodes().firstOrNull { card -> card.isClickable && card.texts().any { it.startsWith("The ") } } }
        waitFor("the page of the movie") { !onHome() && button(R.string.common_back)() != null }
        back()
        waitForHome()

        everyEntryOfTheMenu()
    }

    /** Each entry of the rail from Home with Back to Home, and the entry Home on another page. */
    private fun everyEntryOfTheMenu() {
        openLiveTv()
        back()

        waitForHome()
        tap(button(R.string.common_movies))
        waitFor("the wall of the movies", LONG) { !onHome() && sees(R.string.movies_recently_added) }
        back()

        waitForHome()
        tap(button(R.string.common_settings))
        waitFor("the PIN prompt") { sees(R.string.pin_enter_for_settings) }
        enterPin()
        waitFor("Settings", LONG) { sees(R.string.settings_account) && !sees(R.string.pin_enter_for_settings) }
        back()

        waitForHome()
        openLiveTv()
        tap(button(R.string.common_home))
        waitForHome()
    }

    private fun back() = press(KeyEvent.KEYCODE_BACK)

    /** Taps the channel [row] of Live TV, waits for its picture and goes back to the list. */
    private fun watch(row: () -> AccessibilityNodeInfo?): Pair<TitleId, String> {
        tap(row)
        val title = waitForPicture()
        var name = ""
        instrumentation.runOnMainSync { name = (graph.tuner.state.value as PlayerState.Playing).channel.card.name }
        back()
        waitFor("the list of the channels", LONG) { channel()() != null }
        waitFor("the channel to stop") { playing() == null }
        return title to name
    }

    private fun isChannel(node: AccessibilityNodeInfo) = node.texts().any { "Sample" in it }

    /** The names on the channel cards of Home, from left to right. With no favorite there is only the row of the last watched. */
    private fun recent(): List<String> = if (!onHome()) emptyList() else
        nodes().filter { it.isClickable && isChannel(it) }.sortedBy { it.bounds().left }
            .map { card -> card.texts().first { "Sample" in it } }
}
