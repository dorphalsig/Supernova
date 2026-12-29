package app.suprnova

import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.TitleState
import java.text.NumberFormat
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** A movie on a tablet, from Play to a channel after it, with the fake provider and worked by touch. */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletMoviePlayerTest : TabletAppTest() {
    @Test
    fun aMoviePlaysPausesJumpsTurnsAndLeavesTheConnectionToAChannel() {
        start()
        setUp()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        tap(button(R.string.common_movies))
        val title = graph.englishTitles().first()
        waitFor("the card of $title", LONG) { card(title)() != null }
        tap(card(title))
        tap(button(R.string.common_play))

        val movie = PlayedMovie(graph.titlePlayer, provider, { what, isThere -> waitFor(what, LONG, isThere) }, ::showsPicture)
        movie.waitForPicture()
        movie.pauseAndGoOn({ tapControl(R.string.common_pause) }, { tapAtOnce(button(R.string.common_play)) })
        showControls()
        movie.jump(20_000) { repeat(2) { tapAtOnce(button(jumpText(R.plurals.movie_player_jump_forward_seconds))) } }
        showControls()
        movie.jump(-10_000) { tapAtOnce(button(jumpText(R.plurals.movie_player_jump_back_seconds))) }
        drag(movie)
        turn(movie)

        tapControl(R.string.common_back)
        waitFor("the page of the movie") { button(R.string.common_play)() != null && visibleBars() == 2 }
        movie.waitForTheEnd()
        tap(button(R.string.common_back))
        waitFor("the card of $title", LONG) { card(title)() != null }
        tap(button(R.string.common_live_tv))
        val asked = movie.requests
        tap(channel())
        waitForPicture()
        assertTrue(provider.state(), "streaming: 1," in provider.state())
        assertEquals("The movie asked again", asked, movie.requests)
    }

    /** The finger takes the bar and leaves it in the middle of the movie. */
    private fun drag(movie: PlayedMovie) {
        showControls()
        var bar: AccessibilityNodeInfo? = null
        waitFor("the bar") { nodes().firstOrNull { text(R.string.movie_player_time_bar) in it.ownTexts() }.also { bar = it } != null }
        val bounds = checkNotNull(bar).bounds()
        val asked = movie.requests
        val start = SystemClock.uptimeMillis()
        move(bounds.left + bounds.width() * 0.2f, bounds.exactCenterY(), bounds.exactCenterX(), bounds.exactCenterY())
        val middle = movie.length / 2
        waitFor("the jump to $middle") { movie.place >= middle - 3_000 }
        movie.movesOn()
        movie.assertIsAt(middle, start)
        assertTrue("${provider.requests}", movie.requests <= asked + 1)
    }

    /** Turning the tablet and back neither stops the movie nor asks for it again. */
    private fun turn(movie: PlayedMovie) {
        val states = CopyOnWriteArrayList<TitleState>()
        val following = graph.scope.launch(Dispatchers.Main) { graph.titlePlayer.state.collect { states += it } }
        val asked = movie.requests
        val upright = standsUpright()
        for (way in listOf(!upright, upright)) {
            turn(way)
            movie.waitForPicture()
        }
        following.cancel()
        assertEquals(emptyList<TitleState>(), states.filterNot { it is TitleState.Playing })
        assertEquals(asked, movie.requests)
    }

    /** Shows the controls anew, so that there is time to use them. The tap keeps clear of the button in the middle. */
    private fun showControls() {
        waitForNoControls()
        tapThePicture(down = 0.25f)
        waitFor("the controls and the system bars") { button(R.string.common_back)() != null && visibleBars() == 2 }
    }

    private fun tapControl(id: Int) {
        showControls()
        tapAtOnce(button(id))
    }

    /** What a jump button says, with the length of a jump. */
    private fun jumpText(plural: Int): String {
        val seconds = Tunables.SEEK_STEP.inWholeSeconds.toInt()
        return texts.getQuantityString(plural, seconds, NumberFormat.getInstance().format(seconds))
    }
}
