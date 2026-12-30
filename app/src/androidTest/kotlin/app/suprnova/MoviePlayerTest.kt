package app.suprnova

import android.content.Context
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.R
import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A movie on a TV, from Play to a channel after it, with the fake provider and the keys of a remote. */
@RunWith(AndroidJUnit4::class)
class MoviePlayerTest : TvAppTest() {
    @Test
    fun aMoviePlaysPausesJumpsAndLeavesTheConnectionToAChannel() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { parts.hasReadTheMovies() }
        openMovies()
        waitForCard(parts.englishTitles().first())
        press(KeyEvent.KEYCODE_DPAD_CENTER)
        waitForPlay()
        press(KeyEvent.KEYCODE_DPAD_CENTER)

        val movie = PlayedMovie(parts.titlePlayer, provider, { what, isThere -> waitFor(what, LONG, isThere) }, ::showsPicture)
        movie.waitForPicture()
        // With hidden controls and with the focus on Pause, OK does the same.
        movie.pauseAndGoOn({ press(KeyEvent.KEYCODE_DPAD_CENTER) }, { press(KeyEvent.KEYCODE_DPAD_CENTER) })
        movie.jump(30_000) { repeat(3) { press(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD) } }
        movie.jump(-10_000) { press(KeyEvent.KEYCODE_MEDIA_REWIND) }
        movie.waitForPicture()
        // Long enough for a line about the dropped pictures, which needs 10 s of playing.
        SystemClock.sleep(15 * SECOND)

        press(KeyEvent.KEYCODE_BACK)
        waitForFirstButton()
        movie.waitForTheEnd()
        printSmoothness()
        press(KeyEvent.KEYCODE_BACK)
        waitForCard(parts.englishTitles().first())
        leaveTheWall()
        openLiveTv()
        val asked = movie.requests
        playFocusedChannel()
        assertTrue(provider.state(), "streaming: 1," in provider.state())
        assertTrue("The movie asked again", movie.requests == asked)
    }

    /**
     * Back to Home. On a slow emulator the movie has played long enough for a saved place. Then "Continue watching" has the
     * first card of the page, and the first Back only leads there.
     */
    private fun leaveTheWall() {
        val left = texts.getString(R.string.common_time_left, "")
        press(KeyEvent.KEYCODE_BACK)
        waitFor("Home or Continue watching", LONG) { onHome() || focused()?.texts().orEmpty().any { it.endsWith(left) } }
        if (!onHome()) press(KeyEvent.KEYCODE_BACK)
        waitForHome()
    }

    /** Puts the lines about dropped pictures into the run, where scripts/device-test.sh prints this tag. */
    private fun printSmoothness() {
        val log = File(ApplicationProvider.getApplicationContext<Context>().filesDir, "log/log.txt")
        val lines = log.readLines().filter { " smooth: " in it }
        lines.forEach { Log.i("TestResult", it) }
        assertTrue("no line about dropped pictures", lines.isNotEmpty())
    }

    private fun waitForPlay() = waitForFocus("Play", LONG) { text(R.string.common_play) in it.texts() }

    /** "Play", or "Resume" if the movie played long enough for its place to be saved. */
    private fun waitForFirstButton() = waitForFocus("Play or Resume", LONG) { node ->
        node.texts().any { it == text(R.string.common_play) || it.startsWith(text(R.string.movie_page_resume_alone)) }
    }
}
