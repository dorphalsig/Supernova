package app.suprnova.core.screens

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StreamFacts
import app.suprnova.core.playback.TrackChoice
import app.suprnova.core.storage.PlayableListing
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Which sections and rows has the panel for sound, subtitles and quality, and what are they called? */
@RunWith(AndroidJUnit4::class)
@OptIn(ExperimentalTestApi::class)
class PlayerOptionsTest {
    private val playing = ExampleStates.placeholderPlayer.player as PlayerState.Playing

    private fun listing(id: Long, quality: Quality) = PlayableListing(ListingId(id), id, quality, "Example")

    private fun track(id: String, selected: Boolean = false, supported: Boolean = true) =
        TrackChoice(id, "Track $id", selected, supported)

    private fun stream(
        audio: List<TrackChoice> = emptyList(), subtitles: List<TrackChoice> = emptyList(),
        listings: List<PlayableListing> = listOf(listing(1, Quality.HD)),
    ) = StreamFacts(audio, subtitles, listings, listings.first().listing, soundNotSupported = false, hasVideo = true)

    private fun parts(sections: List<OptionsSection>) = sections.map { it.part }

    @Test fun aSectionShowsOnlyIfThereIsSomethingToChoose() {
        assertEquals(emptyList<OptionsPart>(), parts(channelOptions(playing, stream())))
        assertEquals(listOf(OptionsPart.AUDIO), parts(channelOptions(playing, stream(audio = listOf(track("1"))))))
        assertEquals(listOf(OptionsPart.SUBTITLES), parts(channelOptions(playing, stream(subtitles = listOf(track("1"))))))
        val two = listOf(listing(1, Quality.HD), listing(2, Quality.SD))
        assertEquals(listOf(OptionsPart.QUALITY), parts(channelOptions(playing, stream(listings = two))))
        assertEquals(emptyList<OptionsPart>(), parts(movieOptions(MovieTracks(emptyList(), emptyList()))))
        assertEquals(
            listOf(OptionsPart.AUDIO, OptionsPart.SUBTITLES),
            parts(movieOptions(MovieTracks(listOf(track("1")), listOf(track("2"))))),
        )
    }

    @Test fun offIsTheFirstSubtitleAndIsChosenWithoutAnother() {
        fun rows(vararg tracks: TrackChoice) = movieOptions(MovieTracks(emptyList(), tracks.toList())).single().rows
        assertEquals(listOf(null to true, "1" to false), rows(track("1")).map { (it.choice as OptionChoice.Subtitles).id to it.chosen })
        assertEquals(listOf(false, true), rows(track("1", selected = true)).map { it.chosen })
    }

    /** While another listing opens there is no stream for a moment. The rows of the qualities stay, without a check mark. */
    @Test fun theQualitiesStayWithoutAStream() {
        val card = playing.channel.card.copy(listings = listOf(listing(1, Quality.HD), listing(2, Quality.SD)))
        val section = channelOptions(PlayerState.Loading(playing.channel.copy(card = card)), null).single()
        assertEquals(listOf(false, false), section.rows.map { it.chosen })
    }

    @Test fun listingsOfTheSameQualityHaveDifferentNames() = runComposeUiTest {
        val listings = listOf(Quality.HD, Quality.NONE, Quality.HD, Quality.HD, Quality.NONE).mapIndexed { place, quality -> listing(place + 1L, quality) }
        val rows = channelOptions(playing, stream(listings = listings)).single().rows
        var names = emptyList<String>()
        var values = emptyList<String?>()
        setContent {
            names = rows.map { optionName(it) }
            values = rows.map { optionValue(it) }
        }
        waitForIdle()
        assertEquals(listOf("HD", "Unknown quality", "HD 2", "HD 3", "Unknown quality 2"), names)
        assertEquals(listOf("Now playing", null, null, null, null), values)
    }

    @Test fun aRowThatTheDeviceCannotPlayChoosesNothing() {
        val model = FakePlayerViewModel(ExampleStates.placeholderPlayer)
        val movie = FakeMoviePlayerViewModel()
        val rows = movieOptions(MovieTracks(listOf(track("1", supported = false), track("2")), emptyList())).single().rows
        rows.forEach {
            model.choose(it)
            movie.choose(it)
        }
        assertEquals(listOf("chooseAudio(2)"), model.calls.toList())
        assertEquals(listOf("chooseAudio(2)"), movie.calls.toList())
    }
}
