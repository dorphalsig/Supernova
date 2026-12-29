@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DecoderCounters
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.MovieId
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import app.suprnova.core.playback.TunerRig.Companion.FILTER
import app.suprnova.core.playback.TunerRig.Companion.MOVIE
import app.suprnova.fakeprovider.FakeProvider
import java.io.File
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Does the log say how smoothly a stream plays? */
@kotlin.OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class SmoothnessTest {
    @get:Rule val temp = TemporaryFolder()
    private lateinit var folder: File
    private var counters: DecoderCounters? = DecoderCounters()

    @Before fun openLog() {
        LogOutput.detach()
        val context = ApplicationProvider.getApplicationContext<Context>()
        folder = temp.newFolder()
        LogOutput.attach(RealLogFile(folder, temp.newFolder(), context.filesDir, true, 1_000_000), debugOn = false)
    }

    @After fun closeLog() = LogOutput.detach()

    private fun log(): String {
        LogOutput.detach()
        return folder.listFiles().orEmpty().joinToString("") { it.readText() }
    }

    private fun lines() = log().lines().filter { " smooth: " in it }.map { "Stream " + it.substringAfter("Stream ") }

    private fun TestScope.meter() = Smoothness({ counters }, { VideoSize(1920, 1080) }, { testScheduler.currentTime })

    private fun show(rendered: Int, dropped: Int = 0) = counters!!.run {
        renderedOutputBufferCount += rendered
        droppedBufferCount += dropped
    }

    private fun TestScope.pass(seconds: Int) {
        advanceTimeBy(seconds * 1000L)
        runCurrent()
    }

    @Test fun aLineHoldsTheDifferencesOfTwoReadings() {
        val same = Any()
        val line = smoothBetween(1204, Reading(same, 3, 100, 60_000, 1, 500), Reading(same, 15, 1588, 120_000, 3, 1_900), 1920, 1080)
        assertEquals(Smooth(1204, 12, 1500, 60, 1920, 1080, 2, 1400), line)
    }

    @Test fun newCountersCountFromZero() {
        val line = smoothBetween(7, Reading(Any(), 30, 900, 0, 0, 0), Reading(Any(), 2, 48, 20_000, 0, 0), 720, 576)
        assertEquals(Smooth(7, 2, 50, 20, 720, 576, 0, 0), line)
    }

    @Test fun aLineAfterEachMinuteAndOneForTheRest() = runTest {
        val meter = meter()
        meter.playing(true)
        val following = launch { meter.follow(5) }
        runCurrent()
        show(1_498, 2)
        pass(60)
        show(1_500)
        pass(60)
        show(750)
        pass(30)
        meter.end()
        meter.end()
        following.cancel()
        assertEquals(
            listOf("2 of 1500 pictures dropped in 60 s", "0 of 1500 pictures dropped in 60 s", "0 of 750 pictures dropped in 30 s")
                .map { "Stream 5 smooth: $it, 1920x1080, waited 0 times for 0 ms" },
            lines(),
        )
    }

    @Test fun aPauseAddsNoTimeAndAShortRestNoLine() = runTest {
        val meter = meter()
        meter.playing(true)
        val following = launch { meter.follow(5) }
        pass(40)
        meter.playing(false)
        pass(3_600)
        meter.playing(true)
        show(100)
        pass(20)
        pass(9)
        meter.end()
        following.cancel()
        assertEquals(listOf("Stream 5 smooth: 0 of 100 pictures dropped in 60 s, 1920x1080, waited 0 times for 0 ms"), lines())
    }

    @Test fun aWaitForDataCountsAndAWaitAfterAJumpDoesNot() = runTest {
        val meter = meter()
        meter.buffering(true)
        val following = launch { meter.follow(5) }
        runCurrent()
        pass(2)
        meter.buffering(false)
        meter.playing(true)
        pass(5)
        meter.playing(false)
        meter.buffering(true)
        pass(1)
        meter.buffering(false)
        meter.playing(true)
        pass(5)
        meter.playing(false)
        meter.jumped(isBuffering = true)
        meter.buffering(true)
        pass(3)
        meter.buffering(false)
        meter.playing(true)
        pass(5)
        meter.end()
        following.cancel()
        assertTrue(lines().single().endsWith("in 15 s, 1920x1080, waited 1 times for 1000 ms"))
    }

    @Test fun aStreamWithoutAPictureGivesNoLine() = runTest {
        counters = null
        val meter = meter()
        meter.playing(true)
        val following = launch { meter.follow(5) }
        pass(150)
        meter.end()
        following.cancel()
        assertEquals(emptyList<String>(), lines())
    }

    @Test fun anErrorWhileReadingStaysInside() = runTest {
        val meter = Smoothness({ error("no counters") }, { VideoSize.UNKNOWN }, { testScheduler.currentTime })
        meter.playing(true)
        val following = launch { meter.follow(5) }
        pass(150)
        assertTrue(following.isActive)
        meter.end()
        following.cancel()
    }

    // With the real player and the fake provider

    private fun withRig(work: (TunerRig) -> Unit) = TunerRig().use {
        // A slow machine needs longer for the same playing.
        it.limitSeconds = 120
        work(it)
    }

    /**
     * Lets the stream play for [millis] of its own time. The time in which the player waits does not count. A fixed time
     * on the clock would not do: how much of it is played depends on the speed of the machine.
     */
    private fun TunerRig.playFor(millis: Long) {
        var played = 0L
        until("$millis ms are played") {
            if (holder.player?.isPlaying == true) played += stepMillis
            played >= millis
        }
    }

    private fun assertNothingPrivate(log: String) = log.lines().filter { " smooth: " in it }.forEach {
        listOf("http", "/", FakeProvider.USER, FakeProvider.PASSWORD, "Sample").forEach { part -> assertFalse(it, part in it.substringAfter("Stream ")) }
    }

    @Test fun aMovieOf150SecondsGivesTwoLinesAndOneForTheRest() {
        // The movie of the fake provider has 600 s.
        withRig { rig ->
            rig.movies.play(FILTER, MovieId(MOVIE), 450_000)
            rig.until("the movie plays") { rig.movies.state.value is TitleState.Playing }
            // Large steps only now, because the start would take them for a silent server.
            rig.stepMillis = 100
            rig.until("the movie ends") { rig.movies.state.value is TitleState.Ended }
        }
        val log = log()
        val found = log.lines().filter { " smooth: " in it }
        found.forEach(::println)
        assertEquals(found.toString(), 3, found.size)
        // The large steps of the test can make a line a little late.
        found.take(2).forEach { assertTrue(it, Regex(" in 6[01] s, ").containsMatchIn(it)) }
        assertNothingPrivate(log)
    }

    @Test fun aChannelThatIsStoppedGetsALineForTheRest() {
        withRig { rig ->
            rig.tune(1)
            rig.untilPlaying(1)
            rig.playFor(15_000)
            rig.tuner.stop()
        }
        val log = log()
        val line = log.lines().single { " smooth: " in it }
        println(line)
        assertTrue(line, Regex("""Stream 1 smooth: 0 of [1-9]\d* pictures dropped in [1-5]\d s, 1920x1080, """).containsMatchIn(line))
        assertNothingPrivate(log)
    }

    @Test fun theWaitAfterAJumpInAMovieDoesNotCount() {
        withRig { rig ->
            val isPlaying = { (rig.movies.state.value as? TitleState.Playing)?.waiting == false }
            rig.movies.play(FILTER, MovieId(MOVIE), 0)
            rig.until("the movie plays", isPlaying)
            rig.playFor(8_000)
            rig.movies.seekTo(300_000)
            rig.until("the player waits for the new place") { !isPlaying() }
            rig.until("the movie plays again", isPlaying)
            rig.playFor(8_000)
            rig.movies.stop()
        }
        val line = log().lines().single { " smooth: " in it }
        assertTrue(line, line.endsWith("waited 0 times for 0 ms"))
    }

    @Test fun soundAloneGivesNoLine() {
        withRig { rig ->
            rig.renderers.notSupported = setOf(C.TRACK_TYPE_VIDEO)
            rig.tune(1)
            rig.untilPlaying(1)
            rig.playFor(15_000)
            rig.tuner.stop()
        }
        assertFalse(" smooth: " in log())
    }
}
