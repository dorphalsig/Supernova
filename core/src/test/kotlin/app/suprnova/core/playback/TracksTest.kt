@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks as PlayerTracks
import androidx.media3.common.util.UnstableApi
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.parts.profileWithLanguages
import app.suprnova.core.playback.TunerRig.Companion.FILTER
import app.suprnova.core.playback.TunerRig.Companion.MOVIE
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import java.lang.reflect.Proxy
import java.util.Base64
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Can the user choose sound and subtitles, and does the choice stay? With the real player and the fake provider. */
@RunWith(AndroidJUnit4::class)
class TracksTest {
    private val rig = TunerRig()
    private val movies = rig.movies
    private val player get() = rig.holder.player!!

    @After fun close() = rig.close()

    private fun playMovie() {
        movies.play(FILTER, MovieId(MOVIE), 0)
        untilMoviePlays()
    }

    private fun untilMoviePlays() = rig.until("the movie plays") { (movies.state.value as? TitleState.Playing)?.waiting == false }

    private fun tune(title: Long) {
        rig.tune(title)
        rig.untilPlaying(title)
    }

    private val sound get() = movies.tracks.value.audio
    private val subtitles get() = movies.tracks.value.subtitles
    private val channelSound get() = rig.tuner.stream.value!!.audio

    private fun selected(tracks: List<TrackChoice>) = tracks.filter { it.selected }.map { it.label }

    /** The language of the sound that the player plays, not only what the list says. */
    private fun playedSound() = player.currentTracks.groups.single { it.type == C.TRACK_TYPE_AUDIO && it.isSelected }.getTrackFormat(0).language

    private fun line() = player.currentCues.cues.joinToString { it.text.toString() }

    private fun untilLine(start: String) = rig.until("a line of subtitles that starts with $start") { line().startsWith(start) }

    private fun chooseGermanSound() {
        movies.selectAudio(sound.single { it.label == "German" }.id)
        rig.until("the German sound plays") { selected(sound) == listOf("German") }
    }

    private fun chooseSubtitles(language: String) = movies.selectSubtitles(subtitles.single { it.label == language }.id)

    // Which tracks there are

    @Test fun theMovieNamesItsSoundAndItsSubtitles() {
        assertEquals(MovieTracks(emptyList(), emptyList()), movies.tracks.value)
        playMovie()
        assertEquals(listOf("German", "English"), sound.map { it.label })
        assertEquals("the language of the device", listOf("English"), selected(sound))
        assertEquals(listOf("Mono", "Mono"), sound.map { it.detail })
        assertEquals(listOf("German", "English"), subtitles.map { it.label })
        assertEquals(emptyList<String>(), selected(subtitles))
        assertTrue((sound + subtitles).all { it.supported })
        assertEquals("", line())
        movies.stop()
        assertEquals(MovieTracks(emptyList(), emptyList()), movies.tracks.value)
    }

    @Test fun aChannelNamesItsSound() {
        tune(1)
        assertEquals(listOf("German", "English"), channelSound.map { it.label })
        assertEquals(listOf("English"), selected(channelSound))
        assertEquals(emptyList<TrackChoice>(), rig.tuner.stream.value!!.subtitles)
    }

    @Test fun theCaptionTrackThatMedia3AddsIsNotInTheList() {
        // Media3 adds it to the parts of an HLS stream.
        rig.channels[1] = TunerRig.channel(1, format = StreamFormat.HLS)
        tune(1)
        assertTrue("Media3 added one", player.currentTracks.containsType(C.TRACK_TYPE_TEXT))
        assertEquals(emptyList<TrackChoice>(), rig.tuner.stream.value!!.subtitles)
    }

    // Choosing

    @Test fun anotherSoundOfAMoviePlaysWithoutANewRequest() {
        playMovie()
        val requests = rig.provider.requests.toList()
        chooseGermanSound()
        val before = movies.progress.value.positionMs
        rig.until("the movie moves on") { movies.progress.value.positionMs > before + 2_000 }
        assertEquals("de", playedSound())
        assertEquals(requests, rig.provider.requests.toList())
        assertEquals("de", rig.profile.audioLanguage)
        assertEquals(null, rig.profile.subtitleLanguage)
    }

    @Test fun anotherSoundOfAChannelPlaysWithoutANewRequest() {
        tune(1)
        rig.tuner.selectAudio(channelSound.single { it.label == "German" }.id)
        rig.until("the German sound plays") { selected(channelSound) == listOf("German") }
        rig.letRun(1_000)
        assertEquals("de", playedSound())
        assertEquals(1, rig.tries(1))
        assertEquals("de", rig.profile.audioLanguage)
    }

    @Test fun subtitlesShowAndOffTakesThemAway() {
        playMovie()
        chooseSubtitles("German")
        untilLine("Untertitel")
        assertEquals(listOf("German"), selected(subtitles))
        assertEquals("de", rig.profile.subtitleLanguage)
        chooseSubtitles("English")
        untilLine("Subtitle")
        movies.selectSubtitles(null)
        rig.until("the line is gone") { line() == "" && selected(subtitles).isEmpty() }
        rig.letRun(1_000)
        assertEquals("", line())
        assertEquals(null, rig.profile.subtitleLanguage)
    }

    /** The movie of the fake provider marks no subtitle, so one that is marked as default is added to it. */
    private fun addSubtitleMarkedAsDefault() {
        val exo = player as ExoPlayer
        val words = Base64.getEncoder().encodeToString("1\n00:00:00,000 --> 00:09:00,000\nMarked\n".toByteArray())
        val marked = MediaItem.SubtitleConfiguration.Builder(Uri.parse("data:${MimeTypes.APPLICATION_SUBRIP};base64,$words"))
            .setMimeType(MimeTypes.APPLICATION_SUBRIP).setLanguage("es").setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()
        val item = exo.currentMediaItem!!.buildUpon().setSubtitleConfigurations(listOf(marked)).build()
        exo.setMediaSource(DefaultMediaSourceFactory(ApplicationProvider.getApplicationContext<Context>()).createMediaSource(item))
        exo.prepare()
        rig.until("the added subtitles are listed") { subtitles.any { it.label == "Spanish" } }
        untilMoviePlays()
        val flags = exo.currentTracks.groups.filter { it.type == C.TRACK_TYPE_TEXT }.map { it.getTrackFormat(0).selectionFlags }
        assertTrue("$flags", flags.any { it and C.SELECTION_FLAG_DEFAULT != 0 })
        rig.letRun(1_000)
    }

    @Test fun aSubtitleTrackMarkedAsDefaultStaysOffWithoutASavedLanguage() {
        playMovie()
        addSubtitleMarkedAsDefault()
        assertEquals(emptyList<String>(), selected(subtitles))
        assertEquals("", line())
    }

    @Test fun aSubtitleTrackMarkedAsDefaultStaysOffIfTheSavedLanguageIsMissing() {
        rig.profile = profileWithLanguages(subtitles = "fr")
        playMovie()
        addSubtitleMarkedAsDefault()
        assertEquals(emptyList<String>(), selected(subtitles))
        assertEquals("", line())
    }

    @Test fun anIdThatTheStreamDoesNotHaveDoesNothing() {
        playMovie()
        movies.selectAudio("99")
        movies.selectAudio(subtitles.first().id)
        movies.selectSubtitles(sound.first().id)
        movies.selectSubtitles("x")
        rig.letRun(500)
        assertEquals(listOf("English"), selected(sound))
        assertEquals(emptyList<String>(), selected(subtitles))
        assertEquals(profileWithLanguages(), rig.profile)
    }

    // The choice stays

    @Test fun theNextMovieAndChannelStartWithTheLanguagesOfTheProfile() {
        rig.profile = profileWithLanguages("de", "de")
        playMovie()
        assertEquals(listOf("German"), selected(sound))
        assertEquals(listOf("German"), selected(subtitles))
        untilLine("Untertitel")
        tune(1)
        assertEquals(listOf("German"), selected(channelSound))
    }

    @Test fun theChoiceOfTheStreamBeforeIsGone() {
        playMovie()
        chooseGermanSound()
        chooseSubtitles("English")
        untilLine("Subtitle")
        movies.stop()
        // As after a change of the profile.
        rig.profile = profileWithLanguages()
        playMovie()
        assertEquals(listOf("English"), selected(sound))
        assertEquals(emptyList<String>(), selected(subtitles))
    }

    @Test fun theNextChannelStartsWithTheChosenSound() {
        tune(1)
        rig.tuner.selectAudio(channelSound.single { it.label == "German" }.id)
        rig.until("the German sound plays") { selected(channelSound) == listOf("German") }
        tune(2)
        assertEquals(listOf("German"), selected(channelSound))
    }

    @Test fun aStreamWithoutTheSavedLanguagePlaysItsDefaultSound() {
        rig.profile = profileWithLanguages("fr", "fr")
        playMovie()
        assertEquals(listOf("English"), selected(sound))
        assertEquals(emptyList<String>(), selected(subtitles))
        rig.letRun(1_000)
        assertEquals("", line())
        assertEquals("fr", rig.profile.audioLanguage)
    }

    @Test fun afterADropOfAMovieTheChosenLanguagesAreThereAgain() {
        rig.renderers.firstTakesMs = 500
        rig.provider.fail(Fault.Stall, Endpoint.STREAM)
        playMovie()
        chooseGermanSound()
        chooseSubtitles("English")
        untilLine("Subtitle")
        rig.provider.reset()
        rig.provider.breakOffStalled()
        rig.until("the movie reconnects") { movies.state.value is TitleState.Reconnecting }
        assertEquals("no stream, no tracks", MovieTracks(emptyList(), emptyList()), movies.tracks.value)
        untilMoviePlays()
        assertEquals(listOf("German"), selected(sound))
        assertEquals(listOf("English"), selected(subtitles))
        untilLine("Subtitle")
    }

    @Test fun anotherListingPlaysTheChosenSound() {
        rig.channels[1] = TunerRig.channel(1, 2L to Quality.HD, 3L to Quality.FHD)
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, id = "3", times = 1)
        tune(1)
        rig.tuner.selectAudio(channelSound.single { it.label == "German" }.id)
        rig.until("the German sound plays") { selected(channelSound) == listOf("German") }
        rig.provider.fail(Fault.Status(404), Endpoint.STREAM, id = "3")
        rig.until("the other listing plays") { (rig.tuner.state.value as? PlayerState.Playing)?.listing?.listing?.value == 2L }
        assertEquals(listOf("German"), selected(channelSound))
        assertEquals("de", playedSound())
    }

    // What the device can't play

    @Test fun aSoundThatTheDeviceCannotPlayIsMarkedAndCannotBeChosen() {
        rig.renderers.cannotPlay = { MimeTypes.isAudio(it.sampleMimeType) && it.language == "de" }
        playMovie()
        assertEquals(listOf(false, true), sound.map { it.supported })
        assertFalse(movies.progress.value.soundNotSupported)
        movies.selectAudio(sound.first().id)
        rig.letRun(500)
        assertEquals(listOf("English"), selected(sound))
        assertEquals(null, rig.profile.audioLanguage)
    }

    @Test fun aMovieWhoseSoundsCannotBePlayedSaysSo() {
        rig.renderers.notSupported = setOf(C.TRACK_TYPE_AUDIO)
        playMovie()
        assertEquals(listOf(false, false), sound.map { it.supported })
        assertTrue(movies.progress.value.soundNotSupported)
    }

    // Names, with tracks that the fake provider does not have

    private fun read(vararg formats: Format): TrackFacts {
        val groups = formats.mapIndexed { i, format ->
            PlayerTracks.Group(TrackGroup(i.toString(), format), false, intArrayOf(C.FORMAT_HANDLED), booleanArrayOf(false))
        }
        val tracks = PlayerTracks(groups)
        val stream = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, _ ->
            check(method.name == "getCurrentTracks")
            tracks
        } as Player
        return Tracks(ApplicationProvider.getApplicationContext(), FakeUserStore(Calls())).read(stream)
    }

    private fun audio(language: String? = null, channels: Int = Format.NO_VALUE, roles: Int = 0, label: String? = null) =
        Format.Builder().setSampleMimeType(MimeTypes.AUDIO_AAC).setLanguage(language).setChannelCount(channels)
            .setRoleFlags(roles).setLabel(label).build()

    private fun caption(language: String? = null, channel: Int = Format.NO_VALUE, roles: Int = 0) =
        Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_CEA608).setLanguage(language).setAccessibilityChannel(channel)
            .setRoleFlags(roles).build()

    @Test fun aRealClosedCaptionTrackIsInTheList() {
        val asCues = Format.Builder().setSampleMimeType(MimeTypes.APPLICATION_MEDIA3_CUES).setCodecs(MimeTypes.APPLICATION_CEA608).build()
        val found = read(caption(), asCues, caption(language = "en"), caption(channel = 1, roles = C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND))
        assertEquals(
            listOf(TrackChoice("2", "English", false, true, null), TrackChoice("3", "Track 2", false, true, "With sounds")),
            found.subtitles,
        )
    }

    @Test fun soundTracksHaveNamesAndDetails() {
        val found = read(
            audio("de", channels = 2), audio("de", channels = 6), audio(label = "Commentary", channels = 8),
            audio("und", channels = 2, roles = C.ROLE_FLAG_DESCRIBES_VIDEO), audio(), audio(channels = 1),
        )
        assertEquals(listOf("German", "German", "Commentary", "Track 4", "Track 5", "Track 6"), found.audio.map { it.label })
        assertEquals(listOf("Stereo", "5.1", "7.1", "Stereo  ·  Audio description", null, "Mono"), found.audio.map { it.detail })
        assertTrue("none of them is selected", found.soundNotSupported)
    }
}
