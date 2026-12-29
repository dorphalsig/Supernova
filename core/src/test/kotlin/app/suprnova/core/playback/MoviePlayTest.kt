package app.suprnova.core.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.TunerRig.Companion.FILTER
import app.suprnova.core.playback.TunerRig.Companion.MOVIE
import app.suprnova.core.storage.StoredDetails
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlin.time.Duration.Companion.minutes
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does a movie start, pause, jump and end as it should, always with one connection? With the real player and the fake provider. */
@RunWith(AndroidJUnit4::class)
class MoviePlayTest {
    private val rig = TunerRig()
    private val movies = rig.movies
    private val state get() = movies.state.value
    private val place get() = movies.progress.value.positionMs

    @After fun close() {
        rig.close()
        assertTrue("never two connections", rig.connections.mostOpenSockets <= 1)
        assertEquals("all are given back", 0, rig.connections.openSockets)
    }

    private fun play(fromMs: Long = 0) {
        movies.play(FILTER, MovieId(MOVIE), fromMs)
        untilPlaying()
    }

    private fun isPlaying() = (state as? TitleState.Playing)?.waiting == false
    private fun untilPlaying() = rig.until("the movie plays", ::isPlaying)

    /** The first bytes that the player asked for, one for each request. */
    private fun requests() = rig.provider.requests.filter { it.startsWith("movie/") }
        .map { it.substringAfter("bytes=", "0").removeSuffix("-").toLong() }

    private fun assertPlace(expected: Long, playedAtMost: Long = 3_000) =
        assertTrue("place $place, expected $expected", place in expected..expected + playedAtMost)

    private fun assertMovesOn() {
        val before = place
        rig.until("the movie moves on") { place > before + 1_000 }
    }

    /** Pauses, and lets the thread of the player stop its clock before the test moves time in large steps. */
    private fun pause() {
        movies.pause()
        rig.letRun(500)
    }

    // Start

    @Test fun startsAtTheGivenPlace() {
        val seen = mutableListOf<TitleState>()
        movies.play(FILTER, MovieId(MOVIE), 300_000)
        rig.until("the movie plays") {
            if (seen.lastOrNull() != state) seen += state
            isPlaying()
        }
        assertEquals(TitleState.Loading(TunerRig.movie(MOVIE)), seen.first())
        assertPlace(300_000)
        // The index of the file is at its front. After it, the player asks for the place at once.
        val (index, start) = requests()
        assertEquals(0L, index)
        assertTrue("asked for byte $start", start > 1_000_000)
        assertMovesOn()
        assertEquals(2, requests().size)
        val progress = movies.progress.value
        assertEquals(600_000.0, progress.durationMs.toDouble(), 100.0)
        assertTrue(progress.canSeek)
        assertTrue(rig.holder.keepScreenOn)
    }

    @Test fun theDetailsNameExtensionAndLengthUntilThePlayerKnowsThem() {
        rig.details.set("details", StoredDetails(MovieDetails(null, null, null, null, null, 5_400, null, null, "avi"), 0))
        movies.play(FILTER, MovieId(MOVIE), 0)
        assertEquals(5_400_000L, movies.progress.value.durationMs)
        assertFalse(movies.progress.value.canSeek)
        untilPlaying()
        assertEquals(listOf("movie/$MOVIE.avi"), rig.provider.requests)
        assertEquals(600_000.0, movies.progress.value.durationMs.toDouble(), 100.0)
    }

    @Test fun aMovieThatIsGoneOpensNoConnection() {
        rig.movieStore.set("movieToPlay", null)
        movies.play(FILTER, MovieId(MOVIE), 0)
        assertEquals(TitleState.Stopped(null, StopCause.ChannelGone), state)
        assertEquals(emptyList<String>(), rig.connections.calls.names())
    }

    @Test fun aRefusedMovieStopsAndCanBeTriedAgainAtItsPlace() {
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM, times = 1)
        movies.play(FILTER, MovieId(MOVIE), 300_000)
        rig.until("the movie stops") { state is TitleState.Stopped }
        assertFalse(rig.connections.permit!!.isOpen)
        assertFalse(rig.holder.keepScreenOn)
        movies.retry()
        untilPlaying()
        assertPlace(300_000)
    }

    @Test fun theUserGivesUpWhileItLoads() {
        rig.provider.fail(Fault.Silence, Endpoint.STREAM)
        movies.play(FILTER, MovieId(MOVIE), 0)
        rig.until("the request is sent") { requests().isNotEmpty() }
        movies.stopTrying()
        assertEquals(StopCause.UserStopped, (state as TitleState.Stopped).cause)
        assertFalse(rig.connections.permit!!.isOpen)
    }

    // Jumps

    @Test fun tenQuickJumpsAreOneRequest() {
        play()
        val before = requests().size
        repeat(10) { i ->
            movies.seekTo(60_000L * (i + 1) - 30_000)
            assertEquals("the place changes at once", 60_000L * (i + 1) - 30_000, place)
            rig.letRun(100)
        }
        rig.until("the player waits for the new picture") { (state as TitleState.Playing).waiting }
        untilPlaying()
        assertPlace(570_000)
        assertMovesOn()
        assertEquals(before + 1, requests().size)
        assertEquals("the same permit", 1, rig.connections.calls.names().count { it == "openForPlayback" })
    }

    @Test fun jumpsOneAfterTheOtherNeverMeet() {
        play()
        for (target in listOf(400_000L, 100_000L, 500_000L, 200_000L)) {
            movies.seekTo(target)
            rig.letRun(Tunables.SEEK_WAIT.inWholeMilliseconds + 50)
        }
        rig.until("the movie plays at the last place") { isPlaying() && place >= 200_000 }
        assertPlace(200_000)
        assertMovesOn()
    }

    @Test fun aJumpStaysInsideTheMovie() {
        play()
        movies.seekTo(-10_000)
        assertEquals(0L, place)
        val length = movies.progress.value.durationMs
        movies.seekTo(length + 10_000)
        assertEquals(length - 5_000, place)
    }

    // Pause

    @Test fun aShortPauseKeepsTheStream() {
        play()
        movies.pause()
        assertEquals("at once", TitleState.Paused(TunerRig.movie(MOVIE)), state)
        rig.letRun(500)
        assertFalse("the screen saver protects the TV", rig.holder.keepScreenOn)
        val paused = place
        rig.letRest(Tunables.PAUSE_KEEPS_STREAM - 1.minutes)
        assertTrue(rig.connections.permit!!.isOpen)
        assertEquals(paused, place)
        movies.goOn()
        assertTrue("goes on at once", isPlaying())
        assertMovesOn()
        assertEquals(1, requests().size)
        // The limit counts for one pause, not for all together.
        rig.letRest(2.minutes)
        assertTrue(rig.connections.permit!!.isOpen)
    }

    @Test fun aLongPauseGivesTheConnectionBack() {
        play(300_000)
        pause()
        val paused = place
        rig.letRest(Tunables.PAUSE_KEEPS_STREAM + 1.minutes)
        assertTrue(state is TitleState.Paused)
        assertFalse(rig.connections.permit!!.isOpen)
        assertEquals(0, rig.connections.openSockets)
        assertEquals(paused, place)
        movies.goOn()
        assertTrue(state is TitleState.Loading)
        untilPlaying()
        assertPlace(paused)
        assertTrue("not from the beginning", requests().last() > 1_000_000)
        assertMovesOn()
    }

    @Test fun aJumpDuringALongPauseCounts() {
        play()
        pause()
        rig.letRest(Tunables.PAUSE_KEEPS_STREAM + 1.minutes)
        val before = requests().size
        movies.seekTo(400_000)
        rig.letRun(1_000)
        assertEquals("no request during the pause", before, requests().size)
        assertEquals(400_000L, place)
        movies.goOn()
        untilPlaying()
        assertPlace(400_000)
    }

    @Test fun aJumpDuringAShortPauseShowsThePlaceAndStaysPaused() {
        play()
        pause()
        movies.seekTo(400_000)
        rig.letRun(2_000)
        assertTrue(state is TitleState.Paused)
        assertEquals(400_000L, place)
        movies.goOn()
        untilPlaying()
        assertPlace(400_000)
    }

    @Test fun headphonesPauseAMovie() {
        play()
        // As the player itself does when they are unplugged or another app takes the sound.
        rig.holder.player!!.pause()
        assertTrue(state is TitleState.Paused)
        movies.goOn()
        assertTrue(isPlaying())
    }

    // End, and changing between channel and movie

    @Test fun aRealEnd() {
        play(595_000)
        rig.until("the movie ends") { state is TitleState.Ended }
        assertEquals(600_000.0, place.toDouble(), 500.0)
        assertFalse(rig.connections.permit!!.isOpen)
        assertFalse(rig.holder.keepScreenOn)
    }

    @Test fun aChannelStopsBeforeTheMovieAndCanStartAfterIt() {
        rig.tune(1)
        rig.untilPlaying(1)
        play()
        assertEquals(PlayerState.Idle, rig.tuner.state.value)
        assertMovesOn()
        movies.stop()
        assertEquals(TitleState.Idle, state)
        assertEquals(Progress(0, 0, canSeek = false, soundNotSupported = false), movies.progress.value)
        assertFalse(rig.connections.permit!!.isOpen)
        rig.tune(2)
        rig.untilPlaying(2)
        // Nothing is open, so this must not touch the channel.
        movies.stop()
        rig.letRun(1_000)
        assertTrue(rig.tuner.state.value is PlayerState.Playing)
        assertTrue(rig.holder.keepScreenOn)
    }

    @Test fun aChannelStartsAfterAPausedMovie() {
        play()
        pause()
        movies.stop()
        rig.tune(1)
        rig.untilPlaying(1)
        rig.letRest(1.minutes)
        assertTrue("the pause of the movie is forgotten", rig.connections.permit!!.isOpen)
    }

    @Test fun anotherMovieReplacesTheFirst() {
        play(300_000)
        rig.movieStore.set("movieToPlay", TunerRig.movie(MOVIE + 1))
        movies.play(FILTER, MovieId(MOVIE + 1), 0)
        rig.until("the second movie plays") { isPlaying() && (state as TitleState.Playing).movie.providerId == MOVIE + 1 }
        assertPlace(0)
    }

    @Test fun theLoginIsInNoState() {
        play()
        val said = "$state ${movies.progress.value}"
        assertFalse(said.contains("testuser") || said.contains("testpass"))
    }
}
