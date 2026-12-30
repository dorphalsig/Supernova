package app.suprnova

import android.app.UiAutomation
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
import org.junit.Ignore
import org.junit.Test
import org.junit.runner.RunWith

/** Does a movie show its picture on every way to the player, with the tablet held upright and sideways? */
@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = Build.VERSION_CODES.R)
class TabletMoviePictureTest : TabletAppTest() {
    private val black = mutableListOf<String>()

    @Ignore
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
    @Ignore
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
    @Ignore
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

    private var up = 0
    private var side = 0

    /** Finds out which rotation is upright and which is sideways, so that a turn needs no trying later. */
    private fun findRotations() {
        for (rotation in listOf(UiAutomation.ROTATION_FREEZE_0, UiAutomation.ROTATION_FREEZE_90)) {
            automation.setRotation(rotation)
            SystemClock.sleep(3_000)
            if (standsUpright()) up = rotation else side = rotation
        }
        automation.setRotation(up)
        SystemClock.sleep(3_000)
    }

    private fun stateOf() = graph.titlePlayer.state.value::class.simpleName + "/" + graph.tuner.state.value::class.simpleName

    private fun ready(name: String) {
        start()
        findRotations()
        logIn()
        waitFor("the movies of the provider", LONG) { graph.hasReadTheMovies() }
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }
        Log.i("TestResult", "BEGIN $name on Android ${Build.VERSION.SDK_INT}")
    }

    /** Looks at the picture of a movie, also if the player says that it failed. */
    private fun look(way: String) {
        val end = SystemClock.uptimeMillis() + 40_000
        fun plays() = (graph.titlePlayer.state.value as? TitleState.Playing)?.waiting == false || playing() != null
        while (!plays() && SystemClock.uptimeMillis() < end) SystemClock.sleep(200)
        SystemClock.sleep(1_500)
        report("$way (${stateOf()})")
    }

    private fun leaveTheMovie() {
        back()
        waitFor("the page of the movie", LONG) { graph.titlePlayer.state.value == TitleState.Idle && button(R.string.common_play)() != null }
    }

    private fun liveChannel(way: String) {
        tap(button(R.string.common_live_tv))
        waitFor("the channels", LONG) { channel()() != null }
        tap(channel())
        look(way)
    }

    /** Movie upright, Back, a channel sideways, a movie sideways. Between them the activity may be made anew. */
    private fun ownerOrder(name: String, recreated: Boolean) {
        ready(name)
        tap(movieOnHome())
        tap(button(R.string.common_play))
        look("$name: 1 movie upright")
        leaveTheMovie()
        back()
        waitForHome()
        if (recreated) recreate()
        automation.setRotation(side)
        SystemClock.sleep(3_000)
        liveChannel("$name: 2 channel sideways")
        back()
        waitFor("the channel to stop") { playing() == null }
        tap(button(R.string.common_movies))
        openFromTheWall()
        tap(button(R.string.common_play))
        look("$name: 3 movie sideways")
        leaveTheMovie()
        automation.setRotation(up)
        SystemClock.sleep(3_000)
        back()
        liveChannel("$name: 4 channel upright")
        assertEquals("Without a picture", emptyList<String>(), black)
    }

    private fun recreate() {
        window { view ->
            generateSequence(view.findViewById<ViewGroup>(android.R.id.content).getChildAt(0).context) { (it as? android.content.ContextWrapper)?.baseContext }
                .filterIsInstance<android.app.Activity>().first().recreate()
        }
        SystemClock.sleep(3_000)
        waitForHome()
        waitFor("a movie on Home", LONG) { movieOnHome()() != null }
    }

    @Test fun ownerOrderAsIs() = ownerOrder("as is", recreated = false)

    @Test fun ownerOrderRecreated() = ownerOrder("recreated", recreated = true)

    @Test
    fun ownerOrderOnTheOwnersSize() {
        automation.executeShellCommand("wm size 1512x2419").close()
        automation.executeShellCommand("wm density 320").close()
        SystemClock.sleep(5_000)
        try {
            ownerOrder("owner size", recreated = false)
        } finally {
            automation.executeShellCommand("wm size reset").close()
            automation.executeShellCommand("wm density reset").close()
            SystemClock.sleep(5_000)
        }
    }

    /** The tablet turns at different points of the start, in both directions, and twice. */
    @Test
    fun turningDuringTheStart() {
        ready("turning")
        tap(button(R.string.common_movies))
        openFromTheWall()
        for ((from, to) in listOf(up to side, side to up)) for (after in listOf(0L, 150L, 400L, 800L, 1_500L, 3_000L)) {
            automation.setRotation(from)
            SystemClock.sleep(2_500)
            tap(button(R.string.common_play))
            SystemClock.sleep(after)
            automation.setRotation(to)
            look("turning ${if (from == up) "upright to side" else "side to upright"} after $after")
            leaveTheMovie()
        }
        for (after in listOf(0L, 100L, 300L)) {
            automation.setRotation(up)
            SystemClock.sleep(2_500)
            tap(button(R.string.common_play))
            SystemClock.sleep(300)
            automation.setRotation(side)
            SystemClock.sleep(after)
            automation.setRotation(up)
            look("turning there and back within $after")
            leaveTheMovie()
        }
        // Leaves at once and plays again.
        repeat(5) { round ->
            tap(button(R.string.common_play))
            SystemClock.sleep(round * 250L)
            back()
            waitFor("the page", LONG) { button(R.string.common_play)() != null }
            tap(button(R.string.common_play))
            look("left after ${round * 250} and played again")
            leaveTheMovie()
        }
        assertEquals("Without a picture", emptyList<String>(), black)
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
