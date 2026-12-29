package app.suprnova

import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.playback.PlayerState
import java.util.Locale
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The choice of a country and a topic by touch, sideways and upright. The fake provider has 38 channels, 35 of them in Germany.
 * Each topic has the channels of one station.
 */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletTopicsTest : TabletAppTest() {
    private val germany = Locale("", "DE").displayCountry
    private val everything get() = text(R.string.common_everything)

    @Test
    fun aCountryAndEachTopicAreChosenByTouch() {
        start()
        setUp()
        turn(upright = false)
        // The device's country has no channels, so everything shows.
        chooseEachTopicIn(from = everything)

        turn(upright = true)
        // The country and the topic are still chosen.
        waitFor("the country on the button") { button(germany)() != null }
        waitForOnly(LAST_TOPIC)
        choose(region = everything, on = germany)
        chooseEachTopicIn(from = everything)
    }

    /** Chooses Germany, then each topic, and watches a channel of the last one. */
    private fun chooseEachTopicIn(from: String) {
        choose(region = germany, on = from)
        for (topic in STATIONS.keys) {
            tap(topicRow(topic))
            waitForOnly(topic)
        }
        tap(channel())
        val playing = waitForPicture()
        var name = ""
        instrumentation.runOnMainSync { name = (graph.tuner.state.value as? PlayerState.Playing)?.channel?.card?.name.orEmpty() }
        assertTrue("$playing is $name", STATIONS.getValue(LAST_TOPIC) in name)
        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { channel()() != null }
        waitFor("the channel to stop", LONG) { playing() == null }
        waitForOnly(LAST_TOPIC)
    }

    /**
     * The row of a topic, looked for only in the list of the topics: the rail has an entry "Movies" too. The list is what
     * holds the row "All topics", whose name nothing else on this screen has.
     */
    private fun topicRow(topic: Int): () -> AccessibilityNodeInfo? = {
        val list = button(R.string.common_all_topics)()?.parent
        list?.let { (0 until it.childCount).mapNotNull(it::getChild) }?.firstOrNull { it.isClickable && text(topic) in it.texts() }
    }

    /** Taps the button of the region, which reads [on], and then [region] in its menu. */
    private fun choose(region: String, on: String) {
        tap(button(on))
        waitFor("the menu of the regions") { sees(R.string.common_everything) && button(germany)() != null }
        tap(button(region))
        waitFor("$region on the button, without the menu") { button(region)() != null && !sees(R.string.live_region) }
    }

    /** Waits until the list has only channels of this topic. "All topics" has those of more than one. */
    private fun waitForOnly(topic: Int) {
        val station = STATIONS.getValue(topic)
        waitFor("only the channels of ${text(topic)}") {
            val names = nodes().filter { it.isClickable }.flatMap { it.texts() }.filter { "Sample" in it }
            if (topic == R.string.common_all_topics) names.map { it.substringAfter("Sample ").substringBefore(' ') }.distinct().size > 1
            else names.isNotEmpty() && names.all { station in it }
        }
    }

    private companion object {
        /**
         * The topics and the station of the fake provider that each one has. The names differ, as in "Sports" and
         * "Sample Sport". News last, because its channels have a picture to wait for.
         */
        val STATIONS = linkedMapOf(
            R.string.common_all_topics to "Sample",
            R.string.common_topic_movies to "Sample Movies",
            R.string.common_topic_sports to "Sample Sport",
            R.string.common_topic_kids to "Sample Kids",
            R.string.common_topic_documentary to "Sample Nature",
            R.string.common_topic_music to "Sample Music",
            R.string.common_topic_radio to "Sample Radio",
            R.string.common_topic_news to "Sample News",
        )
        val LAST_TOPIC = STATIONS.keys.last()
    }
}
