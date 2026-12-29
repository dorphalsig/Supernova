package app.suprnova

import android.graphics.Rect
import android.view.KeyEvent
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import org.junit.Test
import org.junit.runner.RunWith

/** As many posters as one row of the wall of a TV has. */
private const val COLUMNS = 6

/** The page of a movie on a TV, with the fake provider and the keys of a remote. */
@RunWith(AndroidJUnit4::class)
class MoviePageTest : TvAppTest() {
    @Test
    fun threeMoviesShowTheirTextsAndBackLeadsToTheSameCard() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { parts.hasReadTheMovies() }
        openMovies()
        val wall = parts.englishTitles()
        waitForCard(wall.first())

        var place = 0
        for ((index, movie) in moviePages(texts).withIndex()) {
            val wanted = wall.indexOf(movie.title)
            move(place, wanted)
            place = wanted
            waitForCard(movie.title)
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            // Each of them is asked for once, also the one that shows nothing new with the answer.
            waitFor("the details of ${movie.title}", LONG) { provider.requests.count { "get_vod_info" in it } == index + 1 }
            waitFor("the page of ${movie.title}", LONG) { movie.areShownBy(shown(), texts) }
            if (movie.plot == LONG_PLOT_START) showAllOfThePlot()
            press(KeyEvent.KEYCODE_BACK)
            waitForCard(movie.title)
        }
    }

    private fun shown(): List<String> = nodes().mapNotNull { (it.text ?: it.contentDescription)?.toString() }

    private fun openMovies() {
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the topics") { node -> node.texts().none { "Sample" in it } }
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        waitForFocus("the menu") { text(R.string.common_live_tv) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        waitForFocus("the movies of the menu") { text(R.string.common_movies) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)
    }

    private fun waitForCard(title: String) = waitForFocus("the card of $title") { title in it.texts() }

    /** From the card at [from] of the wall to the one at [to]: to the start of the row, then down or up, then right. */
    private fun move(from: Int, to: Int) {
        repeat(from % COLUMNS) { press(KeyEvent.KEYCODE_DPAD_LEFT) }
        val rows = to / COLUMNS - from / COLUMNS
        repeat(rows) { press(KeyEvent.KEYCODE_DPAD_DOWN) }
        repeat(-rows) { press(KeyEvent.KEYCODE_DPAD_UP) }
        repeat(to % COLUMNS) { press(KeyEvent.KEYCODE_DPAD_RIGHT) }
    }

    /** Up from Play leads to the long plot. It shows three lines and all of it after OK. */
    private fun showAllOfThePlot() {
        fun height() = focused()?.let { node -> Rect().also(node::getBoundsInScreen).height() } ?: 0
        waitForFocus("Play") { text(R.string.common_play) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_UP)
        waitForFocus("the plot") { node -> node.texts().any { it.startsWith(LONG_PLOT_START) && it.endsWith(LONG_PLOT_END) } }
        val short = height()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitFor("all of the plot") { height() > short }
    }
}
