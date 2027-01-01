package app.suprnova.core.playback

import android.os.Handler
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.MovieName
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.playback.TunerRig.Companion.FILTER
import app.suprnova.core.playback.TunerRig.Companion.MOVIE
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.StoredDetails
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlin.time.Duration.Companion.minutes
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does a movie start, pause, jump and end as it should, always with one connection? With the real player and the fake provider. */
@RunWith(AndroidJUnit4::class)
class MoviePlayTest {
    private companion object {
        /** The distance between the pictures of the provider's movie at which a player can begin. */
        const val KEY_FRAMES_MS = 2_000L
    }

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
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        movies.play(FILTER, MovieId(MOVIE), 300_000)
        assertEquals(StopCause.ChannelNotResponding, untilStopped())
        assertEquals("the same retries as a channel", 4, requests().size)
        assertFalse(rig.connections.permit!!.isOpen)
        assertFalse(rig.holder.keepScreenOn)
        rig.provider.reset()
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

    // Drops

    private fun untilStopped(): StopCause {
        rig.until("the movie stops") { state is TitleState.Stopped }
        return (state as TitleState.Stopped).cause
    }

    private fun untilReconnecting() = rig.until("the movie reconnects") { state is TitleState.Reconnecting }

    private fun attempts() = rig.movieStates.filterIsInstance<TitleState.Reconnecting>().map { it.attempt }

    /** The drop has just begun: the movie has to go on from here, with the permit it has. */
    private fun assertGoesOnHere() {
        val dropped = place
        assertTrue(rig.holder.keepScreenOn)
        untilPlaying()
        assertPlace(dropped)
        assertMovesOn()
        // The requests can't show this. If the place is near the beginning, one request from byte 0 can be enough.
        val first = rig.renderers.firstPictureMs
        assertTrue("the first picture is from $first, not from $dropped", first in dropped - KEY_FRAMES_MS..dropped)
        assertEquals("the permit stays", 0, rig.connections.calls.names().count { it == "playbackEnded" })
    }

    @Test fun aMovieThatBreaksOffGoesOnAtItsPlace() {
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        play()
        untilReconnecting()
        assertTrue("the buffer was played first: $place", place > 15_000)
        assertGoesOnHere()
        assertEquals(listOf(1), attempts())
    }

    @Test fun aMovieThatFallsSilentGoesOnAtItsPlace() {
        rig.provider.fail(Fault.Stall, Endpoint.STREAM, times = 1)
        play()
        untilReconnecting()
        assertTrue("the buffer was played first: $place", place > 15_000)
        assertGoesOnHere()
        assertEquals(listOf(1), attempts())
    }

    /**
     * The player first reads the file from its beginning. If the thread of the player is late, the pictures at the place
     * have arrived by then. It goes on with them and never asks for that part of the file.
     */
    @Test fun aDropGoesOnAtItsPlaceAlsoWithoutARequestForIt() {
        rig.provider.fail(Fault.Stall, Endpoint.STREAM, times = 1)
        play()
        val player = Handler((rig.holder.player as ExoPlayer).playbackLooper)
        rig.beforeRequest = { player.post { Thread.sleep(500) } }
        untilReconnecting()
        assertGoesOnHere()
        assertEquals("one request for each start", listOf(0L, 0L), requests())
    }

    /** The break comes when the test says so, long after the first picture. */
    @Test fun aMovieThatWasResumedBreaksOffWhileItPlaysAndGoesOnAtItsPlace() {
        rig.renderers.firstTakesMs = 500
        rig.provider.fail(Fault.Stall, Endpoint.STREAM)
        play(300_000)
        rig.provider.reset()
        rig.provider.breakOffStalled()
        untilReconnecting()
        assertTrue("the buffer was played first: $place", place in 315_000..325_000)
        assertGoesOnHere()
        assertEquals(listOf(1), attempts())
    }

    @Test fun aMovieThatBreaksOffBeforeItsFirstPictureEachTimePlaysWhatArrivedAndGoesOnBehindIt() {
        rig.renderers.firstTakesMs = 450
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM)
        play(142_000)
        rig.until("the third part plays") { place > 142_000 + 45_000 && isPlaying() }
        assertEquals("each part was steady, so the count began again", listOf(1, 1), attempts())
        val firstBytes = requests().filter { it > 0 }
        assertEquals("each request goes on behind the one before: $firstBytes", firstBytes.sorted().distinct(), firstBytes)
    }

    @Test fun aMovieThatBreaksOffWithoutAPictureEndsAfterItsFourTries() {
        rig.renderers.firstTakesMs = 450
        rig.resetAfter = 100_000
        movies.play(FILTER, MovieId(MOVIE), 0)
        assertEquals(StopCause.ChannelNotResponding, untilStopped())
        assertEquals(4, requests().size)
        assertEquals(emptyList<Int>(), attempts())
    }

    @Test fun aDropAfterAJumpGoesOnBehindTheJump() {
        play()
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        movies.seekTo(400_000)
        untilReconnecting()
        assertTrue("place $place", place in 415_000..430_000)
        assertGoesOnHere()
    }

    @Test fun aJumpWhoseRequestFailsArrivesAnyway() {
        play()
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM, times = 1)
        movies.seekTo(400_000)
        untilReconnecting()
        assertEquals(400_000L, place)
        assertGoesOnHere()
    }

    @Test fun aJumpWhileTheMovieReconnectsCounts() {
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        play()
        rig.provider.fail(Fault.Status(404), Endpoint.STREAM)
        rig.until("some attempts failed") { attempts().lastOrNull() == 3 }
        movies.seekTo(400_000)
        assertEquals("the place changes at once", 400_000L, place)
        rig.provider.reset()
        untilPlaying()
        assertPlace(400_000)
        assertMovesOn()
    }

    @Test fun aLongLossOfTheNetworkStopsWithItsCauseAndRetryGoesOnAtThePlace() {
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        play()
        rig.offline = true
        rig.device.set("hasNetwork", false)
        assertEquals(StopCause.NoNetwork, untilStopped())
        assertEquals((1..6).toList(), attempts().distinct())
        assertFalse(rig.connections.permit!!.isOpen)
        val last = place
        assertTrue("place $last", last > 15_000)
        rig.offline = false
        rig.device.set("hasNetwork", true)
        movies.retry()
        untilPlaying()
        assertPlace(last)
    }

    @Test fun theUserGivesUpWhileItReconnects() {
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        play()
        rig.provider.fail(Fault.Status(404), Endpoint.STREAM)
        // The first attempt is over and the second one waits. So no request is on its way that the provider counts later.
        rig.until("the second attempt waits") { attempts().lastOrNull() == 2 }
        movies.stopTrying()
        assertEquals(StopCause.UserStopped, (state as TitleState.Stopped).cause)
        val before = requests().size
        rig.letRun(8_000)
        assertEquals(before, requests().size)
    }

    @Test fun aStreamThatEndsDuringAPauseShowsOnlyWhenTheUserGoesOn() {
        play()
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM, times = 1)
        pause()
        // The jump makes the stream of the paused movie fail at once.
        movies.seekTo(400_000)
        rig.letRun(5_000)
        assertTrue("$state", state is TitleState.Paused)
        assertEquals(emptyList<Int>(), attempts())
        movies.goOn()
        untilReconnecting()
        assertEquals(400_000L, place)
        assertGoesOnHere()
    }

    @Test fun aMovieThatPlaysWithoutTheCatalogRequestSavesThatTheyCount() {
        rig.connections.syncPermits = 1
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM, times = 1)
        play()
        assertTrue("saveCatalogCounts" in rig.accounts.names())
        assertEquals(emptyList<Int>(), attempts())
    }

    @Test fun aCleanEndThatComesTooEarlyIsTriedOnceMore() {
        rig.provider.fail(Fault.Truncated, Endpoint.STREAM)
        play(270_000)
        untilReconnecting()
        assertEquals("the place of the cut", 280_000.0, place.toDouble(), 1_500.0)
        rig.provider.reset()
        assertGoesOnHere()
        assertEquals(listOf(1), attempts())
    }

    @Test fun aSecondCleanEndAtTheSamePlaceIsTheEnd() {
        rig.provider.fail(Fault.Truncated, Endpoint.STREAM)
        play(270_000)
        rig.until("the movie ends") { state is TitleState.Ended }
        assertEquals(280_000.0, place.toDouble(), 1_500.0)
        assertEquals("tried once more", listOf(1), attempts())
        assertFalse(rig.connections.permit!!.isOpen)
    }

    @Test fun aFileWithoutAPictureIsNoEnd() {
        rig.provider.movieCut = 100_000
        rig.provider.fail(Fault.Truncated, Endpoint.STREAM)
        movies.play(FILTER, MovieId(MOVIE), 0)
        assertEquals(StopCause.ChannelNotResponding, untilStopped())
    }

    // The place

    private fun saved() = rig.history.made.map { it.second[2] as Place }

    /** Runs [action], which has to save exactly one place at once, and returns it. */
    private fun savedBy(action: () -> Unit): Place {
        val before = saved().size
        action()
        return saved().drop(before).single()
    }

    private fun assertSaved(expected: Long, actual: Place) =
        assertEquals("place $actual", expected.toDouble(), actual.positionMs.toDouble(), 1_500.0)

    @Test fun thePlaceIsSavedAfterEachTimeOfPlaying() {
        play(100_000)
        rig.until("three places are saved") { saved().size == 3 }
        saved().forEachIndexed { i, it -> assertSaved(100_000 + (i + 1) * Tunables.SAVE_PLACE_EVERY.inWholeMilliseconds, it) }
        assertEquals(600_000.0, saved().last().durationMs.toDouble(), 100.0)
        assertEquals(listOf(ProfileId(1), MovieId(MOVIE)), rig.history.made.last().second.take(2))
        assertEquals("the requests of the movie alone", 1, rig.connections.calls.names().count { it == "openForPlayback" })
    }

    @Test fun thePlaceIsSavedAtAPauseAfterAJumpAndAtStop() {
        play(100_000)
        assertSaved(100_000, savedBy { pause() })
        assertSaved(400_000, savedBy {
            movies.seekTo(300_000)
            movies.seekTo(400_000)
            rig.letRun(1_000)
        })
        rig.letRest(Tunables.PAUSE_KEEPS_STREAM + 1.minutes)
        assertEquals("a pause saves once", 2, saved().size)
        assertSaved(200_000, savedBy {
            movies.seekTo(200_000)
            rig.letRun(1_000)
        })
        assertSaved(200_000, savedBy { movies.stop() })
    }

    @Test fun aJumpThatStillWaitsIsSavedAtStop() {
        play()
        movies.seekTo(400_000)
        assertSaved(400_000, savedBy { movies.stop() })
    }

    @Test fun thePlaceIsSavedAtADropAndWhenTheMovieIsGivenUp() {
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        play()
        rig.provider.fail(Fault.Status(404), Endpoint.STREAM)
        untilReconnecting()
        assertEquals(place, saved().last().positionMs)
        assertEquals("place $place", place, savedBy { movies.stopTrying() }.positionMs)
        val before = saved().size
        movies.stop()
        assertEquals(before, saved().size)
    }

    @Test fun atTheEndTheLengthIsSavedAndStaysAfterStop() {
        rig.provider.fail(Fault.Truncated, Endpoint.STREAM)
        play(270_000)
        rig.until("the movie ends") { state is TitleState.Ended }
        val length = movies.progress.value.durationMs
        assertEquals(Place(length, length), saved().last())
        movies.stop()
        assertEquals(Place(length, length), saved().last())
    }

    @Test fun aMovieThatWasNeverSeenKeepsItsOldPlace() {
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        movies.play(FILTER, MovieId(MOVIE), 0)
        untilStopped()
        movies.stop()
        assertEquals(emptyList<Place>(), saved())
    }

    @Test fun aFullStorageStopsNothingAndTheNextTimeSavesAgain() {
        rig.history.set("savePlace", Written.StorageFull)
        play()
        rig.until("two tries") { saved().size == 2 }
        assertMovesOn()
        assertEquals(1, requests().size)
    }

    @Test fun aSaveThatHangsDelaysNothing() {
        val release = CompletableDeferred<Unit>()
        val written = mutableListOf<Long>()
        rig.whileSaving = { release.await() }
        rig.onSaved = { written += it.positionMs }
        play(100_000)
        movies.pause()
        movies.goOn()
        assertMovesOn()
        movies.seekTo(300_000)
        rig.letRun(1_000)
        untilPlaying()
        assertPlace(300_000)
        movies.stop()
        assertEquals(TitleState.Idle, state)
        assertEquals(emptyList<Long>(), written)
        release.complete(Unit)
        rig.letRun(100)
        assertEquals("in their order: $written", 3, written.size)
        assertEquals(300_000.0, written.last().toDouble(), 3_000.0)
    }

    /** What a read of the movie list does while the movie plays, when the provider gives the number to another movie. */
    private fun numberGetsAnotherMovie() {
        val now = TunerRig.movie(MOVIE)
        rig.movieStore.set("movieToPlay", now.copy(card = now.card.copy(name = MovieName("Another", null, null, null))))
    }

    @Test fun aNumberThatGetsAnotherMovieGetsNoPlaceOfThisOne() {
        play(100_000)
        numberGetsAnotherMovie()
        pause()
        movies.stop()
        assertEquals(emptyList<Place>(), saved())
    }

    @Test fun aNumberThatGetsAnotherMovieDuringALongPauseIsNotPlayed() {
        play(100_000)
        pause()
        rig.letRest(Tunables.PAUSE_KEEPS_STREAM + 1.minutes)
        val before = requests().size
        numberGetsAnotherMovie()
        movies.goOn()
        assertEquals(TitleState.Stopped(null, StopCause.ChannelGone), state)
        assertEquals(before, requests().size)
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
