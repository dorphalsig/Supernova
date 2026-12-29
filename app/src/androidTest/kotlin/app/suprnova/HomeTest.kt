package app.suprnova

import android.graphics.Rect
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.playback.PlayerState
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A channel that was played: what the player needs to know it again, and what Home writes on its card. */
private data class Watched(val title: TitleId, val name: String)

/**
 * Home on the TV, from the first start: to a topic, a channel, a movie and every entry of the side menu, each with the way back.
 * On the device it also shows that the focus stays on its card when the card moves, and where it goes when the card goes.
 */
@RunWith(AndroidJUnit4::class)
class HomeTest : TvAppTest() {
    @Test
    fun fromHomeToEverythingAndBack() {
        start()
        logIn()
        assertFalse("The loading screen opened by itself", sees(R.string.loading_title))
        waitFor("the whole first load", LONG) { parts.hasReadTheLists() }

        // A topic. Without a history it is the first row, and Live TV opens with it. The movies are often there before the
        // channels are sorted. The focus then stays on the first movie when the topics come above it, and Up leads to them.
        // From a topic Up leads nowhere.
        waitFor("the topics and the new movies on Home", LONG) { sees(R.string.home_topics) && sees(R.string.home_movies) }
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("a topic") { node -> node.texts().let { texts -> texts.any { it.endsWith(" channels") } && texts.none { "·" in it } } }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForChannelList()
        val first = watch()
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        val second = watch()
        backFromTheListToHome()

        // A channel. The topics are gone, so the focus is on the first card of the row that came.
        waitForCard(second.name)
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForCard(first.name)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(first.title, waitForPicture())
        press(KeyEvent.KEYCODE_BACK)
        waitForHome()
        waitFor("the channel to stop") { parts.tuner.state.value == PlayerState.Idle }
        // The card has moved to the first place, and the focus with it.
        waitFor("${first.name} first in its row") { cards(R.string.home_recent).map(::nameOf) == listOf(first.name, second.name) }
        waitForCard(first.name)

        val movie = openTheFirstMovie()
        theFocusFollowsItsCard(movie, first, second)
        everyEntryOfTheMenu()
    }

    /** Down from the last watched channels to the newest movies, to the page of one and back. Returns its title. */
    private fun openTheFirstMovie(): String {
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("a movie") { node -> node.texts().any { it.startsWith("The ") } }
        val title = checkNotNull(focused()).texts().first { it.startsWith("The ") }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("the page of the movie") { !onHome() && focused() != null }
        press(KeyEvent.KEYCODE_BACK)
        waitForHome()
        waitForCard(title)
        return title
    }

    /**
     * Favorites are stored while Home shows, with the focus on [movie]: a row comes in above it, its card moves, and then it goes.
     * [first] and [second] are the two channels of the last watched ones.
     */
    private fun theFocusFollowsItsCard(movie: String, first: Watched, second: Watched) {
        favorite(first, true)
        favorite(second, true)
        waitFor("the favorites") { cards(R.string.home_favorites).size == 2 }
        waitForCard(movie)

        press(KeyEvent.KEYCODE_DPAD_UP)
        waitFor("the focus on a favorite") { focusedFavorite() != null }
        if (focusedFavorite() != second.name) press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitFor("the focus on the second favorite") { focusedFavorite() == second.name }

        // The card before it goes, so it moves to the left.
        favorite(first, false)
        waitFor("one favorite") { cards(R.string.home_favorites).size == 1 }
        waitFor("the focus on the same card after it moved") { focusedFavorite() == second.name }

        // Stored again, the first one stands behind it. Then the card with the focus goes.
        favorite(first, true)
        waitFor("two favorites") { cards(R.string.home_favorites).size == 2 }
        waitFor("the focus still on the same card") { focusedFavorite() == second.name }
        favorite(second, false)
        waitFor("the focus on the first card of the row") { focusedFavorite() == first.name }
    }

    /** Each entry of the side menu from Home with Back to Home, and the entry Home on another page. */
    private fun everyEntryOfTheMenu() {
        openLiveTv()
        backFromTheListToHome()

        openFromHome(R.string.common_movies)
        waitForFocus("a movie of the wall") { node -> !onHome() && node.texts().any { it.startsWith("The ") } }
        press(KeyEvent.KEYCODE_BACK)
        waitForHome()

        openFromHome(R.string.common_settings)
        waitForText(R.string.pin_enter_for_settings)
        enterPin()
        waitFor("Settings", LONG) { sees(R.string.settings_account) && !sees(R.string.pin_enter_for_settings) && focused() != null }
        press(KeyEvent.KEYCODE_BACK)
        waitForHome()

        openLiveTv()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the topics") { node -> node.texts().none { "Sample" in it } }
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the menu") { text(R.string.common_live_tv) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("Home in the menu") { text(R.string.common_home) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForHome()
    }

    /** Back in the list of the channels leads to the topics, and only the next one to Home. */
    private fun backFromTheListToHome() {
        press(KeyEvent.KEYCODE_BACK)
        waitForFocus("the topics") { node -> node.texts().none { "Sample" in it } }
        press(KeyEvent.KEYCODE_BACK)
        waitForHome()
    }

    /** Plays the channel with the focus and goes back to the list. */
    private fun watch(): Watched {
        val title = playFocusedChannel()
        val name = checkNotNull(parts.tuner.state.value as? PlayerState.Playing).channel.card.name
        press(KeyEvent.KEYCODE_BACK)
        waitForChannelList()
        return Watched(title, name)
    }

    private fun favorite(channel: Watched, isOne: Boolean) {
        val written = runBlocking {
            if (isOne) parts.userStore.addFavorite(ProfileId(1), channel.title) else parts.userStore.removeFavorite(ProfileId(1), channel.title)
        }
        assertTrue("$written", written is Written.Ok)
        // The row follows the database a moment later.
        SystemClock.sleep(SECOND)
    }

    /** The channel cards of the row under the heading [row], from left to right. None if the row is not there. */
    private fun cards(row: Int): List<AccessibilityNodeInfo> {
        val all = nodes()
        val heading = all.firstOrNull { it.text?.toString() == text(row) }?.top() ?: return emptyList()
        val next = HEADINGS.mapNotNull { id -> all.firstOrNull { it.text?.toString() == text(id) }?.top() }.filter { it > heading }.minOrNull()
        return all.filter { node ->
            node.isFocusable && node.top() > heading && (next == null || node.top() < next) && node.texts().any { "Sample" in it }
        }.sortedBy { it.bounds().left }
    }

    private fun AccessibilityNodeInfo.bounds(): Rect = Rect().also(::getBoundsInScreen)

    private fun AccessibilityNodeInfo.top(): Int = bounds().top

    private fun nameOf(card: AccessibilityNodeInfo): String = card.texts().first { "Sample" in it }

    /** The name on the favorite card with the focus, or null if the focus is elsewhere. */
    private fun focusedFavorite(): String? = cards(R.string.home_favorites).firstOrNull { it.isFocused }?.let(::nameOf)

    private companion object {
        val HEADINGS = listOf(R.string.home_recent, R.string.home_favorites, R.string.home_topics, R.string.home_movies)
    }
}
