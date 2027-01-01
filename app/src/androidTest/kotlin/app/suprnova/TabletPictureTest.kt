package app.suprnova

import android.R as AndroidR
import android.content.Intent
import android.os.Build
import android.util.Log
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.playback.TitleState
import org.junit.Test
import org.junit.runner.RunWith

/** Do movies and channels show their picture, however the tablet is held and in whatever order they are watched? */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletPictureTest : TabletAppTest() {
    /** The order in which the owner saw a black picture (#331). Both turn while they play, too. */
    @Test
    fun aMovieUprightLeavesThePictureToWhatFollows() {
        openHome()
        watchTheMovie("upright")
        back()

        turn(upright = false)
        watchAChannel("sideways")
        turn(upright = true)
        waitFor("the picture of the channel after turning upright", LONG) { playing() != null && showsPicture() }
        leaveTheChannel()
        back()

        turn(upright = false)
        watchTheMovie("sideways") {
            turn(upright = true)
            waitFor("the picture of the movie after turning upright", LONG) { moviePlays() && showsPicture() }
        }
        back()

        watchAChannel("upright")
    }

    /**
     * Android puts a second activity over the first if another app opened the first one, such as the installer, and then the
     * icon is tapped. Back on Home closes the second one, and the first shows again.
     */
    @Test
    fun theFirstActivityShowsThePictureAfterASecondOne() {
        openHome()
        watchTheMovie("in the first activity")
        back()
        waitForHome()

        window { view ->
            val first = view.findViewById<ViewGroup>(AndroidR.id.content).getChildAt(0).context
            first.startActivity(Intent(first, TabletActivity::class.java))
        }
        waitFor("the first activity to be covered", LONG) { window { !it.hasWindowFocus() } }
        watchTheMovie("in the second activity")
        back()
        waitForHome()
        back()
        waitFor("the first activity", LONG) { window { it.hasWindowFocus() } }

        watchTheMovie("in the first activity again")
        back()
        watchAChannel("in the first activity again")
    }

    private fun openHome() {
        start()
        turn(upright = true)
        logIn()
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }
    }

    /** From a movie on Home to its picture and back to its page. [meanwhile] happens while it plays. */
    private fun watchTheMovie(where: String, meanwhile: () -> Unit = {}) {
        waitForHome()
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }
        tap(movieOnHome())
        tap(button(R.string.common_play))
        waitFor("the movie to play $where", LONG) { moviePlays() }
        waitFor("the picture of the movie $where") { showsPicture() }
        Log.i("TestResult", "The movie shows its picture $where")
        meanwhile()
        back()
        waitFor("the page of the movie", LONG) { graph.titlePlayer.state.value == TitleState.Idle && button(R.string.common_play)() != null }
    }

    /** From Home to a channel and its picture. The channel goes on. */
    private fun watchAChannel(where: String) {
        waitForHome()
        openLiveTv()
        tap(channel())
        waitForPicture()
        Log.i("TestResult", "The channel shows its picture $where")
    }

    private fun leaveTheChannel() {
        back()
        waitFor("the list of the channels", LONG) { playing() == null && channel()() != null }
    }

    private fun moviePlays() = (graph.titlePlayer.state.value as? TitleState.Playing)?.waiting == false

    private fun movieOnHome(): () -> AccessibilityNodeInfo? =
        { nodes().firstOrNull { card -> card.isClickable && card.isVisibleToUser && card.texts().any { it.startsWith("The ") } } }

    private fun back() = press(KeyEvent.KEYCODE_BACK)
}
