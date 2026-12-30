package app.suprnova

import android.os.SystemClock
import android.util.Log
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.playback.TitleState
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.FakeProvider
import app.suprnova.fakeprovider.Fault
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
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

    /** The movie that plays. */
    val id get() = checkNotNull(player.state.value as? TitleState.Playing).movie.card.movie

    private fun plays() = (player.state.value as? TitleState.Playing)?.waiting == false

    /** The movie has just been resumed. It starts at most `SAVE_PLACE_EVERY` before [last], the place that was saved
     * when it was left. */
    fun waitForResumeAt(last: Long) {
        waitFor("the movie to play") { plays() }
        val now = place
        val earliest = last - Tunables.SAVE_PLACE_EVERY.inWholeMilliseconds
        assertTrue("$now is not between $earliest and $last", now in earliest..last + NEAR)
        Log.i("TestResult", "The movie was left at $last and goes on at $now")
        waitFor("the picture of the movie") { showsPicture() }
    }

    /**
     * From now on the provider sends 20 seconds of the movie from the asked place and then holds the connection. So the
     * movie starts, and [breakOffAndGoOn] can break the stream off while it plays. Call this before the movie starts.
     */
    fun holdTheStream() = provider.fail(Fault.Stall, Endpoint.STREAM)

    /**
     * After [holdTheStream] and the first picture: the provider breaks the stream off. The movie plays what it has, and
     * then it goes on at the same place with a new stream.
     */
    fun breakOffAndGoOn(scope: CoroutineScope) {
        val drop = AtomicReference<Pair<Long, Long>>()
        // On the main thread, so that the place is read before the movie goes on.
        val following = scope.launch(Dispatchers.Main) {
            player.state.first { it is TitleState.Reconnecting }
            drop.set(place to SystemClock.uptimeMillis())
        }
        // The next stream is whole again.
        provider.reset()
        val before = place
        provider.breakOffStalled()
        waitFor("the movie to reconnect") { drop.get() != null }
        following.cancel()
        val (dropped, at) = drop.get()
        assertTrue("The movie went back from $before to $dropped", dropped >= before)
        movesOn()
        assertIsAt(dropped, at)
    }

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
