package app.suprnova.core.playback

import androidx.media3.common.C
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import app.suprnova.core.playback.TunerRig.Companion.FILTER
import app.suprnova.core.playback.TunerRig.Companion.MOVIE
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Does a picture that can't be played get named, on the screen and in the log? */
@RunWith(AndroidJUnit4::class)
class PictureTest {
    @get:Rule val temp = TemporaryFolder()
    private val folder by lazy { temp.newFolder() }
    private lateinit var rig: TunerRig

    @Before fun openLog() {
        LogOutput.detach()
        val context = ApplicationProvider.getApplicationContext<android.content.Context>()
        LogOutput.attach(RealLogFile(folder, temp.newFolder(), context.filesDir, true, 1_000_000), debugOn = false)
        rig = TunerRig()
    }

    @After fun close() {
        rig.close()
        LogOutput.detach()
    }

    private fun formatLines(): List<String> {
        LogOutput.detach()
        val log = folder.walk().filter { it.isFile }.joinToString("") { it.readText() }
        return log.lines().filter { " format: " in it }.map { "Stream " + it.substringAfter(" Stream ") }
    }

    private fun tune(id: Long = 1) {
        rig.tune(id)
        rig.untilPlaying(id)
    }

    private fun playMovie() {
        rig.movies.play(FILTER, MovieId(MOVIE), 0)
        rig.until("the movie plays") { (rig.movies.state.value as? TitleState.Playing)?.waiting == false }
    }

    @Test fun aPictureThatPlaysIsNamedInTheLogOnce() {
        tune()
        assertFalse(rig.tuner.stream.value!!.pictureNotSupported)
        rig.letRun(500)
        rig.tuner.stop()
        assertEquals(
            listOf("Stream 1 format: container TS, video H264 320x180, audio AAC, video track there true, supported true, chosen true"),
            formatLines(),
        )
    }

    @Test fun anHlsChannelIsNamedByTheContainerOfItsParts() {
        rig.channels[1] = TunerRig.channel(1, format = StreamFormat.HLS)
        tune()
        rig.tuner.stop()
        assertEquals(
            "the container of the parts of the stream",
            listOf("Stream 1 format: container TS, video H264 320x180, audio AAC, video track there true, supported true, chosen true"),
            formatLines(),
        )
    }

    @Test fun aChannelWhosePictureCannotBePlayedSaysSo() {
        rig.renderers.notSupported = setOf(C.TRACK_TYPE_VIDEO)
        tune()
        assertTrue(rig.tuner.stream.value!!.pictureNotSupported)
        rig.tuner.stop()
        assertEquals(
            listOf("Stream 1 format: container TS, video H264 320x180, audio AAC, video track there true, supported false, chosen false"),
            formatLines(),
        )
    }

    @Test fun aRadioChannelMissesNoPicture() {
        rig.channels[40] = TunerRig.channel(40, radio = true)
        tune(40)
        assertFalse(rig.tuner.stream.value!!.pictureNotSupported)
        rig.tuner.stop()
        assertEquals(
            listOf("Stream 40 format: container TS, video NONE 0x0, audio AAC, video track there false, supported false, chosen false"),
            formatLines(),
        )
    }

    @Test fun aMovieWhosePictureCannotBePlayedSaysSo() {
        rig.renderers.notSupported = setOf(C.TRACK_TYPE_VIDEO)
        playMovie()
        assertTrue(rig.movies.progress.value.pictureNotSupported)
        rig.movies.stop()
        assertFalse(rig.movies.progress.value.pictureNotSupported)
        assertEquals(
            listOf("Stream 1000 format: container MP4, video H264 320x180, audio AAC, video track there true, supported false, chosen false"),
            formatLines(),
        )
    }

    @Test fun aVideoDecoderThatFailsStopsTheChannelDespiteItsSound() {
        rig.renderers.brokenPicture = true
        rig.tune(1)
        assertEquals(StopCause.FormatNotSupported, rig.untilStopped().cause)
        assertEquals("one line, not one for each try", 1, formatLines().size)
    }

    @Test fun aVideoDecoderThatFailsStopsTheMovieDespiteItsSound() {
        rig.renderers.brokenPicture = true
        rig.movies.play(FILTER, MovieId(MOVIE), 0)
        rig.until("the movie stops") { rig.movies.state.value is TitleState.Stopped }
        assertEquals(StopCause.FormatNotSupported, (rig.movies.state.value as TitleState.Stopped).cause)
    }
}
