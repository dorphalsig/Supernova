package app.suprnova

import android.os.SystemClock
import android.util.Log
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.playback.TitleState
import app.suprnova.fakeprovider.FakeProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** The place after a jump can lie this far off, because the player begins at a whole picture and the emulator is slow. */
private const val NEAR = 3_000L

/** What the device tests of both devices check of a movie that plays. [waitFor] and [showsPicture] are those of the test. */
internal class PlayedMovie(
    private val player: TitlePlayer, private val provider: FakeProvider,
    private val waitFor: (what: String, isThere: () -> Boolean) -> Unit, private val showsPicture: () -> Boolean,
) {
    val place get() = player.progress.value.positionMs
    val length get() = player.progress.value.durationMs
    val requests get() = provider.requests.count { it.startsWith("movie/") }

    private fun plays() = (player.state.value as? TitleState.Playing)?.waiting == false

    fun waitForPicture() {
        waitFor("the movie to play") { plays() }
        waitFor("the picture of the movie") { showsPicture() }
        movesOn()
        assertTrue(provider.state(), "streaming: 1," in provider.state())
        Log.i("TestResult", "The movie plays at $place of $length")
    }

    /** The movie plays, and its place grows by itself. */
    fun movesOn() {
        waitFor("the movie to play") { plays() }
        val before = place
        waitFor("the movie to go on from $before") { plays() && place > before + 1_000 }
    }

    /** [pause] stops the movie at its place, and [goOn] goes on from there. */
    fun pauseAndGoOn(pause: () -> Unit, goOn: () -> Unit) {
        pause()
        waitFor("the pause") { player.state.value is TitleState.Paused }
        SystemClock.sleep(1_000)
        val stopped = place
        SystemClock.sleep(3_000)
        assertEquals("The movie goes on during the pause", stopped, place)
        val start = SystemClock.uptimeMillis()
        goOn()
        movesOn()
        assertIsAt(stopped, start)
    }

    /** [act] moves the movie by [way], with one request at most, and it goes on from there. */
    fun jump(way: Long, act: () -> Unit) {
        val asked = requests
        val start = SystemClock.uptimeMillis()
        val target = place + way
        act()
        waitFor("the jump by $way") { if (way > 0) place >= target else place < target - way / 2 }
        movesOn()
        assertIsAt(target, start)
        assertTrue("${provider.requests}", requests <= asked + 1)
    }

    /** The place is [target] and what has played since [start]. */
    fun assertIsAt(target: Long, start: Long) {
        val now = place
        val latest = target + SystemClock.uptimeMillis() - start
        assertTrue("$now is not between $target and $latest", now in target - NEAR..latest + NEAR)
        Log.i("TestResult", "The movie goes on at $now, expected from $target")
    }

    /** The movie has stopped and holds no connection. */
    fun waitForTheEnd() {
        waitFor("the movie to stop") { player.state.value == TitleState.Idle }
        waitFor("the closed connection") { "streaming: 0," in provider.state() }
    }
}
