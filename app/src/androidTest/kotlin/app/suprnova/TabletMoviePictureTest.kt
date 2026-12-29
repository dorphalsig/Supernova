package app.suprnova

import android.content.Intent
import android.graphics.Color
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import app.suprnova.core.R
import app.suprnova.core.playback.TitleState
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does a movie show its picture on every way to the player, with the tablet held upright and sideways? */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletMoviePictureTest : TabletAppTest() {
    private val black = mutableListOf<String>()

    @Test
    fun aMovieShowsItsPictureOnEveryWayToThePlayer() {
        start()
        turn(upright = true)
        logIn()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }

        // The first picture of the app at all: the movie creates the player.
        tap(movieOnHome())
        play("upright, from Home")
        back()
        waitForHome()

        tap(button(R.string.common_movies))
        openFromTheWall()
        play("upright, from Movies")
        back()
        waitFor("the wall", LONG) { card(graph.englishTitles().first())() != null }

        tap(button(R.string.common_live_tv))
        tap(channel())
        waitForPicture()
        report("a channel, upright")
        back()
        waitFor("the channel to stop") { playing() == null }
        tap(button(R.string.common_movies))
        openFromTheWall()
        play("upright, after a channel")

        tap(button(R.string.common_play))
        awaitPlaying()
        automation.executeShellCommand("input keyevent KEYCODE_HOME").close()
        waitFor("the movie to stop") { graph.titlePlayer.state.value == TitleState.Idle }
        SystemClock.sleep(2_000)
        automation.executeShellCommand("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n ${instrumentation.targetContext.packageName}/app.suprnova.TabletActivity").close()
        waitFor("the page of the movie", LONG) { button(R.string.common_play)() != null }
        play("upright, after leaving the app")

        turn(upright = false)
        play("sideways")
        assertEquals("Movies without a picture", emptyList<String>(), black)
    }

    /**
     * The app was opened by another app than the launcher, such as the installer, and then by its icon. Android then puts a
     * second activity over the first. Back on Home closes it, and the first one shows again.
     */
    @Test
    fun aMovieShowsItsPictureAfterASecondActivityWasClosed() {
        start()
        turn(upright = true)
        logIn()
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }
        tap(movieOnHome())
        play("first activity")
        back()
        waitForHome()
        window { view ->
            val first = view.findViewById<ViewGroup>(android.R.id.content).getChildAt(0).context
            first.startActivity(Intent(first, TabletActivity::class.java))
        }
        SystemClock.sleep(5_000)
        waitForHome()
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }
        tap(movieOnHome())
        play("second activity")
        back()
        waitForHome()
        back()
        SystemClock.sleep(5_000)
        waitForHome()
        tap(movieOnHome())
        tap(button(R.string.common_play))
        waitFor("the end of loading", LONG) { graph.titlePlayer.state.value.let { it is TitleState.Playing || it is TitleState.Stopped } }
        report("first activity again, ${graph.titlePlayer.state.value::class.simpleName}")
        back()
        waitFor("the page of the movie", LONG) { button(R.string.common_play)() != null }
        back()
        waitForHome()
        tap(button(R.string.common_live_tv))
        tap(channel())
        SystemClock.sleep(15_000)
        Log.i("TestResult", "The channel plays: ${playing()}")
        report("a channel in the first activity again")
        assertEquals("Without a picture", emptyList<String>(), black)
    }

    /** A movie whose picture the device has no decoder for. What does the user see? */
    @Test
    fun aMovieWithoutADecoderForItsPicture() {
        val media = Class.forName("app.suprnova.fakeprovider.Media")
        @Suppress("UNCHECKED_CAST")
        val cache = media.getDeclaredField("cache").apply { isAccessible = true }.get(null) as HashMap<String, ByteArray>
        val before = cache["movie.mp4"]
        cache["movie.mp4"] = checkNotNull(media.getResourceAsStream("/fakeprovider/movie-mpeg2.mp4")).use { it.readBytes() }
        try {
            start()
            turn(upright = true)
            logIn()
            waitFor("a movie on Home", LONG) { movieOnHome()() != null }
            tap(movieOnHome())
            tap(button(R.string.common_play))
            waitFor("the end of loading", LONG) { graph.titlePlayer.state.value.let { it is TitleState.Playing || it is TitleState.Stopped } }
            report("no decoder")
            val buttons = button(R.string.movie_player_jump_forward)() != null
            Log.i("TestResult", "NODECODER state ${graph.titlePlayer.state.value::class.simpleName}, place ${graph.titlePlayer.progress.value.positionMs}, " +
                "jump buttons $buttons, texts ${nodes().flatMap { it.ownTexts() }}")
        } finally {
            if (before == null) cache.remove("movie.mp4") else cache["movie.mp4"] = before
        }
    }

    private fun movieOnHome(): () -> AccessibilityNodeInfo? =
        { nodes().firstOrNull { card -> card.isClickable && card.isVisibleToUser && card.texts().any { it.startsWith("The ") } } }

    private fun openFromTheWall() {
        val title = graph.englishTitles().first()
        waitFor("the card of $title", LONG) { card(title)() != null }
        tap(card(title))
    }

    /** Plays the movie of the page that stands, looks at its picture before and after a jump and a pause, and goes back. */
    private fun play(way: String) {
        tap(button(R.string.common_play))
        awaitPlaying()
        // The controls show now, as on the owner's screenshot.
        report("$way, start")
        instrumentation.runOnMainSync { graph.titlePlayer.seekTo(120_000) }
        SystemClock.sleep(4_000)
        awaitPlaying()
        report("$way, after a jump")
        instrumentation.runOnMainSync { graph.titlePlayer.pause() }
        SystemClock.sleep(1_500)
        instrumentation.runOnMainSync { graph.titlePlayer.goOn() }
        awaitPlaying()
        report("$way, after a pause")
        back()
        waitFor("the page of the movie", LONG) { graph.titlePlayer.state.value == TitleState.Idle && button(R.string.common_play)() != null }
    }

    private fun awaitPlaying() = waitFor("the movie to play", LONG) { (graph.titlePlayer.state.value as? TitleState.Playing)?.waiting == false }

    /** Writes which part of the screen is lit, and the size of the video surface. */
    private fun report(way: String) {
        SystemClock.sleep(1_000)
        val shot = checkNotNull(automation.takeScreenshot())
        val lit = Rect(shot.width, shot.height, 0, 0)
        var count = 0
        // Only the height of the picture, so that the texts and the bar do not count.
        for (y in shot.height * 40 / 100 until shot.height * 60 / 100 step 8) for (x in 0 until shot.width step 8) {
            val color = shot.getPixel(x, y)
            if (maxOf(Color.red(color), Color.green(color), Color.blue(color)) > 60) {
                count++
                lit.union(x, y)
            }
        }
        val share = count * 100 / ((shot.height * 20 / 100 / 8) * (shot.width / 8))
        val surfaces = window { surfaces(it).joinToString { view -> "${view.width}x${view.height} at ${IntArray(2).also(view::getLocationInWindow).toList()}" } }
        Log.i("TestResult", "PICTURE $way: $share% lit in $lit, screen ${shot.width}x${shot.height}, surface $surfaces")
        if (share < 40) black += way
    }

    private fun surfaces(view: View): List<SurfaceView> = listOfNotNull(view as? SurfaceView) +
        if (view is ViewGroup) (0 until view.childCount).flatMap { surfaces(view.getChildAt(it)) } else emptyList()

    private fun back() = press(KeyEvent.KEYCODE_BACK)
}
