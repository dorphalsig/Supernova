package app.suprnova

import android.os.Build
import android.view.KeyEvent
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
 * A channel is named after its topic.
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
        for (topic in TOPICS) {
            tap(button(topic))
            waitForOnly(topic)
        }
        tap(channel())
        val playing = waitForPicture()
        var name = ""
        instrumentation.runOnMainSync { name = (graph.tuner.state.value as? PlayerState.Playing)?.channel?.card?.name.orEmpty() }
        assertTrue("$playing is $name", "Sample ${text(LAST_TOPIC)}" in name)
        press(KeyEvent.KEYCODE_BACK)
        waitFor("the list of the channels", LONG) { channel()() != null }
        waitFor("the channel to stop", LONG) { playing() == null }
        waitForOnly(LAST_TOPIC)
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
        val wanted = "Sample ${text(topic)}"
        waitFor("only the channels of ${text(topic)}") {
            val names = nodes().filter { it.isClickable }.flatMap { it.texts() }.filter { "Sample" in it }
            if (topic == R.string.common_all_topics) names.map { it.substringAfter("Sample ").substringBefore(' ') }.distinct().size > 1
            else names.isNotEmpty() && names.all { wanted in it }
        }
    }

    private companion object {
        /** News last, because its channels have a picture to wait for. */
        val TOPICS = listOf(
            R.string.common_all_topics, R.string.common_topic_movies, R.string.common_topic_sports, R.string.common_topic_kids,
            R.string.common_topic_documentary, R.string.common_topic_music, R.string.common_topic_radio, R.string.common_topic_news,
        )
        val LAST_TOPIC = TOPICS.last()
    }
}
