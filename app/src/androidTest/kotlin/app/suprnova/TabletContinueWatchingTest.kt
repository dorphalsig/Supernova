package app.suprnova

import android.os.Build
import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import org.junit.Test
import org.junit.runner.RunWith

/** A movie that was left goes on where it stopped, on a tablet with the fake provider and worked by touch. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletContinueWatchingTest : TabletAppTest() {
    @Test
    fun aMovieThatWasLeftGoesOnAfterANewStartAndAfterADrop() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        tap(button(R.string.common_movies))
        val title = graph.englishTitles().first()
        waitFor("the card of $title", LONG) { card(title)() != null }
        tap(card(title))
        tap(button(R.string.common_play))

        val movie = playedMovie()
        movie.waitForPicture()
        // The middle of the movie, far past the place from which a movie is kept.
        dragToTheMiddle()
        waitFor("a place in the middle") { movie.place >= movie.length / 2 - 3_000 }
        movie.movesOn()
        val id = movie.id
        val last = movie.place

        closeApp()
        movie.waitForTheEnd()
        // The app writes the place without the screen. The process must not end before.
        waitFor("the saved place") { (graph.savedPlace(id)?.positionMs ?: 0) >= last }
        val saved = checkNotNull(graph.savedPlace(id)).positionMs
        startAgain()

        waitFor("the row Continue watching", LONG) { sees(R.string.common_continue_watching) }
        tap(cardToGoOnWith(title))
        waitFor("Resume", LONG) { resume()() != null }
        val again = playedMovie()
        again.holdTheStream()
        tap(resume())
        again.waitForResumeAt(saved)
        again.breakOffAndGoOn(graph.scope)

        // Without a new start of the app, the page and Home know the new place.
        press(KeyEvent.KEYCODE_BACK)
        waitFor("Resume and both system bars", LONG) { resume()() != null && visibleBars() == 2 }
        press(KeyEvent.KEYCODE_BACK)
        waitFor("$title under Continue watching", LONG) { cardToGoOnWith(title)() != null }
    }

    private fun playedMovie() =
        PlayedMovie(graph.titlePlayer, provider, { what, isThere -> waitFor(what, LONG, isThere) }, ::showsPicture)

    /** The card of "Continue watching": the only card of Home that says how much is left. */
    private fun cardToGoOnWith(title: String): () -> AccessibilityNodeInfo? = {
        val left = texts.getString(R.string.common_time_left, "")
        nodes().firstOrNull { node ->
            node.isClickable && node.texts().let { shown -> title in shown && shown.any { it.endsWith(left) } }
        }
    }

    private fun resume(): () -> AccessibilityNodeInfo? = {
        val resume = text(R.string.movie_page_resume_alone)
        nodes().lastOrNull { node -> node.isClickable && node.texts().any { it.startsWith(resume) } }
    }
}
