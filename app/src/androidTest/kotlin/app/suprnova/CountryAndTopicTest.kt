package app.suprnova

import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The choice of a country and a topic with the remote. The fake provider has 38 channels, 35 of them in Germany. Its topics without
 * favorites and history are those of [TOPICS].
 */
@RunWith(AndroidJUnit4::class)
class CountryAndTopicTest : TvAppTest() {
    private val germany = Locale("", "DE").displayCountry

    @Test
    fun theRemoteReachesEveryTopicAndTheListShowsOnlyTheChosenChannels() {
        start()
        setUp()

        // The device's country has no channels, so everything shows, and the first topic is open.
        assertEquals("the topic of the first list", 6, channelsOf("Movies").size)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocusOn(text(R.string.common_topic_movies))
        walk(KeyEvent.KEYCODE_DPAD_UP, listOf(text(R.string.common_all_topics), text(R.string.common_everything)))
        walk(KeyEvent.KEYCODE_DPAD_DOWN, TOPICS.map(::text))

        // To the side menu and back to the topic that was left.
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocusOn(text(R.string.common_live_tv))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForFocusOn(text(TOPICS.last()))

        // Another country.
        walk(KeyEvent.KEYCODE_DPAD_UP, TOPICS.map(::text).reversed().drop(1) + text(R.string.common_everything))
        chooseGermanyAndOpenMovies()

        // Another topic, opened with Right.
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocusOn(text(R.string.common_topic_movies))
        walk(KeyEvent.KEYCODE_DPAD_DOWN, listOf(R.string.common_topic_sports, R.string.common_topic_news).map(::text))
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        waitForFocus("the first channel of News") { node -> node.texts().any { "Sample News" in it } }
        channelsOf("News")
    }

    @Test
    fun afterARestartTheCountryIsStillChosen() {
        start()
        setUp()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocusOn(text(R.string.common_topic_movies))
        walk(KeyEvent.KEYCODE_DPAD_UP, listOf(text(R.string.common_all_topics), text(R.string.common_everything)))
        chooseGermanyAndOpenMovies()
        end()
        useNewGraph()

        start()
        waitForChannelList()
        assertEquals("the German channels of the first topic", 3, channelsOf("Movies").size)
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocusOn(text(R.string.common_topic_movies))
        walk(KeyEvent.KEYCODE_DPAD_UP, listOf(text(R.string.common_all_topics), germany))
    }

    /** From the button of the region to the list. Movies has 6 channels, 3 of them in Germany. */
    private fun chooseGermanyAndOpenMovies() {
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForFocus("the region in use, in the panel") { sees(R.string.live_show_channels_from) && text(R.string.common_everything) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocusOn(germany)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("the country on the button") { !sees(R.string.live_show_channels_from) && focused()?.texts() == listOf(germany) }
        walk(KeyEvent.KEYCODE_DPAD_DOWN, listOf(R.string.common_all_topics, R.string.common_topic_movies).map(::text))
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForChannelList()
        waitFor("the three German channels of Movies") { channelsOf("Movies").size == 3 }
    }

    /** Presses [key] once for each of [names], which get the focus in this order. */
    private fun walk(key: Int, names: List<String>) = names.forEach {
        press(key)
        waitForFocusOn(it)
    }

    private fun waitForFocusOn(name: String) = waitForFocus("\"$name\"") { name in it.texts() }

    /** The names of the channels on the screen. All of them must be of the topic, which their name says. */
    private fun channelsOf(topic: String): List<String> {
        // The channel with the focus also stands above the list.
        val names = nodes().filter { it.isFocusable }.flatMap { it.texts() }.filter { "Sample" in it }.distinct()
        assertEquals("channels of other topics than $topic", emptyList<String>(), names.filter { "Sample $topic" !in it })
        return names
    }

    private companion object {
        /** In the order of the menu. */
        val TOPICS = listOf(
            R.string.common_all_topics, R.string.common_topic_movies, R.string.common_topic_sports, R.string.common_topic_news,
            R.string.common_topic_kids, R.string.common_topic_documentary, R.string.common_topic_music, R.string.common_topic_radio,
        )
    }
}
