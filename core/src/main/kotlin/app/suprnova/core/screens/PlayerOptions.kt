package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StreamFacts
import app.suprnova.core.playback.TrackChoice
import app.suprnova.core.storage.ChannelCard

/** The sections of "Sound, subtitles and quality", and where the panel opens. TV and tablet order them as their frames do. */
enum class OptionsPart { AUDIO, SUBTITLES, QUALITY }

/** What a row of the panel chooses. */
sealed interface OptionChoice {
    data class Sound(val id: String, val label: String) : OptionChoice

    /** "Off" has neither [id] nor [label]. */
    data class Subtitles(val id: String?, val label: String?) : OptionChoice

    /** @param number 2 or more tells listings of the same quality apart */
    data class Listing(val listing: ListingId, val quality: Quality, val number: Int) : OptionChoice
}

/** One row of the panel. [chosen] follows what plays. A row that is not [supported] does nothing. */
data class OptionRow(val choice: OptionChoice, val chosen: Boolean, val supported: Boolean = true, val detail: String? = null) {
    /** Stays the same while the rows change. */
    val key: String
        get() = when (choice) {
            is OptionChoice.Sound -> "audio:${choice.id}"
            is OptionChoice.Subtitles -> "subtitles:${choice.id}"
            is OptionChoice.Listing -> "quality:${choice.listing.value}"
        }
}

data class OptionsSection(val part: OptionsPart, val rows: List<OptionRow>)

/** The channel of the player, for the favorite button. Null when nothing plays, and for a channel that is gone. */
val PlayerState.channelCard: ChannelCard? get() = channel?.card

/** The sections of a channel that have something to choose, in the order of [OptionsPart]. */
fun channelOptions(player: PlayerState, stream: StreamFacts?): List<OptionsSection> {
    // While another listing opens, the stream is gone for a moment. The listings of the channel stay.
    val listings = stream?.listings ?: player.channelCard?.listings.orEmpty()
    val qualities = listings.takeIf { it.size > 1 }.orEmpty().mapIndexed { place, listing ->
        val number = listings.take(place + 1).count { it.quality == listing.quality }
        OptionRow(OptionChoice.Listing(listing.listing, listing.quality, number), chosen = listing.listing == stream?.current)
    }
    return sections(stream?.audio.orEmpty(), stream?.subtitles.orEmpty(), qualities)
}

/** The sections of a movie that have something to choose. */
fun movieOptions(tracks: MovieTracks): List<OptionsSection> = sections(tracks.audio, tracks.subtitles, emptyList())

private fun sections(audio: List<TrackChoice>, subtitles: List<TrackChoice>, qualities: List<OptionRow>): List<OptionsSection> {
    val sound = audio.map { OptionRow(OptionChoice.Sound(it.id, it.label), it.selected, it.supported, it.detail) }
    val words = if (subtitles.isEmpty()) emptyList() else {
        listOf(OptionRow(OptionChoice.Subtitles(null, null), chosen = subtitles.none { it.selected })) +
            subtitles.map { OptionRow(OptionChoice.Subtitles(it.id, it.label), it.selected, it.supported, it.detail) }
    }
    return listOf(
        OptionsSection(OptionsPart.AUDIO, sound), OptionsSection(OptionsPart.SUBTITLES, words), OptionsSection(OptionsPart.QUALITY, qualities),
    ).filter { it.rows.isNotEmpty() }
}

/** A choice in the panel of a channel. */
fun PlayerViewModel.choose(row: OptionRow) {
    if (!row.supported) return
    when (val choice = row.choice) {
        is OptionChoice.Sound -> chooseAudio(choice.id)
        is OptionChoice.Subtitles -> chooseSubtitles(choice.id)
        is OptionChoice.Listing -> chooseQuality(choice.listing)
    }
}

/** A choice in the panel of a movie. */
fun MoviePlayerViewModel.choose(row: OptionRow) {
    if (!row.supported) return
    when (val choice = row.choice) {
        is OptionChoice.Sound -> chooseAudio(choice.id)
        is OptionChoice.Subtitles -> chooseSubtitles(choice.id)
        // The quality of a movie is chosen on its page.
        is OptionChoice.Listing -> Unit
    }
}

/** The heading of a section, and the name of its button. */
@Composable
fun optionsTitle(part: OptionsPart): String = stringResource(
    when (part) {
        OptionsPart.AUDIO -> R.string.player_audio
        OptionsPart.SUBTITLES -> R.string.player_subtitles
        OptionsPart.QUALITY -> R.string.common_quality
    },
)

/** What stands at the left of a row. */
@Composable
fun optionName(row: OptionRow): String = when (val choice = row.choice) {
    is OptionChoice.Sound -> choice.label
    is OptionChoice.Subtitles -> choice.label ?: stringResource(R.string.player_subtitles_off)
    is OptionChoice.Listing -> {
        val name = qualityName(choice.quality).ifEmpty { stringResource(R.string.common_quality_standard) }
        if (choice.number < 2) name else stringResource(R.string.player_quality_numbered, name, numberText(choice.number))
    }
}

/** What stands at the right of a row, or null. */
@Composable
fun optionValue(row: OptionRow): String? = when {
    !row.supported -> stringResource(R.string.player_not_on_device)
    row.choice is OptionChoice.Listing -> if (row.chosen) stringResource(R.string.player_now_playing) else null
    else -> row.detail
}
