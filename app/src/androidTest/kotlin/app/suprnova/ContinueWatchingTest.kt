package app.suprnova

import android.view.KeyEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import org.junit.Test
import org.junit.runner.RunWith

/** A movie that was left goes on where it stopped, on a TV with the fake provider and the keys of a remote. */
@RunWith(AndroidJUnit4::class)
class ContinueWatchingTest : TvAppTest() {
    @Test
    fun aMovieThatWasLeftGoesOnAfterANewStartAndAfterADrop() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { parts.hasReadTheMovies() }
        openMovies()
        val title = parts.englishTitles().first()
        waitForCard(title)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForFocus("Play", LONG) { text(R.string.common_play) in it.texts() }
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        val movie = playedMovie()
        movie.waitForPicture()
        // Two minutes in steps of 10 seconds, past the place from which a movie is kept.
        repeat(12) { press(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) }
        waitFor("a place past two minutes", LONG) { movie.place >= 120_000 }
        movie.movesOn()
        val id = movie.id
        val last = movie.place

        closeApp()
        movie.waitForTheEnd()
        // The app writes the place without the screen. The process must not end before.
        waitFor("the saved place") { (parts.savedPlace(id)?.positionMs ?: 0) >= last }
        val saved = checkNotNull(parts.savedPlace(id)).positionMs
        end()
        useNewGraph()
        start()

        waitForText(R.string.common_continue_watching)
        waitForMovieToGoOnWith(title)
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForResume()
        val again = playedMovie()
        again.holdTheStream()
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        again.waitForResumeAt(saved)
        again.breakOffAndGoOn(parts.scope)

        // Without a new start of the app, the page and Home know the new place.
        press(KeyEvent.KEYCODE_BACK)
        waitForResume()
        press(KeyEvent.KEYCODE_BACK)
        waitForMovieToGoOnWith(title)
    }

    private fun playedMovie() =
        PlayedMovie(parts.titlePlayer, provider, { what, isThere -> waitFor(what, LONG, isThere) }, ::showsPicture)

    /** The card of "Continue watching" has the focus: the only card of Home that says how much is left. */
    private fun waitForMovieToGoOnWith(title: String) = waitForFocus("$title under Continue watching", LONG) { node ->
        val shown = node.texts()
        title in shown && shown.any { it.endsWith(texts.getString(R.string.common_time_left, "")) }
    }

    private fun waitForResume() = waitForFocus("Resume", LONG) { node: AccessibilityNodeInfo ->
        node.texts().any { it.startsWith(text(R.string.movie_page_resume_alone)) }
    }
}
