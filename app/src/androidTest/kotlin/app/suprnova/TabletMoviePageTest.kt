package app.suprnova

import android.os.Build
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** The page of a movie on a tablet, with the fake provider, worked by touch. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletMoviePageTest : TabletAppTest() {
    @Test
    fun threeMoviesShowTheirTextsAndBackLeadsToTheSameCard() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        tap(button(R.string.common_movies))

        for ((index, movie) in moviePages(texts).withIndex()) {
            waitFor("the card of ${movie.title}", LONG) { card(movie.title)() != null }
            val place = checkNotNull(steady { card(movie.title)()?.bounds() })
            tap(card(movie.title))
            // Each of them is asked for once, also the one that shows nothing new with the answer.
            waitFor("the details of ${movie.title}", LONG) { provider.requests.count { "get_vod_info" in it } == index + 1 }
            waitFor("the page of ${movie.title}", LONG) { movie.areShownBy(shown(), texts) }
            if (movie.plot == LONG_PLOT_START) {
                // All of it, without a tap.
                assertTrue("${shown()}", shown().any { it.startsWith(LONG_PLOT_START) && it.endsWith(LONG_PLOT_END) })
                turnAndBack(movie)
            }
            tap(button(R.string.common_back))
            waitFor("the same card at the same place") { card(movie.title)()?.bounds() == place }
        }
    }

    /** Turning the tablet keeps the movie. */
    private fun turnAndBack(movie: MovieTexts) {
        val upright = standsUpright()
        turn(!upright)
        waitFor("${movie.title} on the turned tablet") { movie.areShownBy(shown(), texts) }
        turn(upright)
        waitFor("${movie.title} on the tablet turned back") { movie.areShownBy(shown(), texts) }
    }

    private fun shown(): List<String> = nodes().flatMap { it.ownTexts() }

    private fun card(title: String): () -> AccessibilityNodeInfo? = { nodes().firstOrNull { it.isClickable && title in it.texts() } }
}
