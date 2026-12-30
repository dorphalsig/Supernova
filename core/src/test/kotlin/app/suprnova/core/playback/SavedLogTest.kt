package app.suprnova.core.playback

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.MovieName
import app.suprnova.core.common.MovieId
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import app.suprnova.core.playback.TunerRig.Companion.FILTER
import app.suprnova.core.playback.TunerRig.Companion.MOVIE
import app.suprnova.fakeprovider.FakeProvider
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/**
 * Does the saved log of a normal build tell what happened to the picture of a movie and of a channel, and nothing of the
 * user? With the real player, the fake provider and the real log file.
 */
@RunWith(AndroidJUnit4::class)
class SavedLogTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    @get:Rule val temp = TemporaryFolder()

    private lateinit var file: RealLogFile
    private lateinit var rig: TunerRig

    @Before fun start() {
        LogOutput.detach()
        file = RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), null, testBuild = false, io = Dispatchers.Unconfined)
        rig = TunerRig()
    }

    @After fun stop() {
        rig.close()
        LogOutput.detach()
    }

    private fun saved(): String = runBlocking {
        assertTrue(file.prepare())
        ByteArrayOutputStream().also { assertTrue(file.writeTo(it)) }.toString()
    }

    @Test
    fun theLogOfAMovieAndAChannelHasEachStepAndNothingOfTheUser() {
        compose.setContent { RealVideoArea(rig.holder).Show(Modifier.size(160.dp, 90.dp)) }
        val movie = TunerRig.movie(MOVIE)
        val named = movie.copy(card = movie.card.copy(name = MovieName("Zebrafjord Nights", null, null, null)))
        rig.movieStore.set("movieToPlay", named)
        rig.channels[1] = TunerRig.channel(1).let { it.copy(card = it.card.copy(name = "Quokka Sport")) }

        rig.movies.play(FILTER, MovieId(MOVIE), 0)
        rig.until("the movie plays") { (rig.movies.state.value as? TitleState.Playing)?.waiting == false }
        rig.letRun(1_000)
        compose.waitForIdle()
        rig.movies.stop()
        rig.letRun(1_000)
        compose.waitForIdle()
        rig.tune(1)
        rig.untilPlaying(1)
        rig.letRun(1_000)
        rig.tuner.stop()
        rig.letRun(1_000)

        val log = saved()
        println(log)
        for (line in listOf(
            "Stream $MOVIE opens, the device is UPRIGHT",
            "Stream $MOVIE view 1: attached to the player",
            "view 1: its surface is",
            "view 1: the view is 160x90 at",
            "Stream $MOVIE: 1 video tracks, one chosen true, of",
            "Stream $MOVIE: video decoder c2.test.avc.decoder started",
            "Stream $MOVIE: the video is 1920x1080",
            "Stream $MOVIE: first picture reported",
            "Stream $MOVIE: the player stops",
            "Stream $MOVIE: video decoder c2.test.avc.decoder released",
            "Stream 1 opens",
            "Stream 1: first picture reported",
            "Stream 1: the player stops",
        )) assertTrue("\"$line\" is missing in:\n$log", line in log)
        for (private in listOf(
            "://", "127.0.0.1", rig.provider.address.substringAfterLast(':'), FakeProvider.USER, FakeProvider.PASSWORD,
            "Zebrafjord", "Quokka",
        )) assertFalse("$private is in:\n$log", private in log)
    }

    @Test
    fun anErrorOfThePlayerIsInTheLogWithItsCode() {
        rig.renderers.broken = true
        rig.tune(1)
        rig.untilStopped()
        assertTrue(Regex("Stream 1: player error with the code \\d+").containsMatchIn(saved()))
    }
}
