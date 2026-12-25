package app.suprnova.core.playback

import androidx.media3.common.Player
import app.suprnova.core.common.ProfileId

/** What the tracks of a stream give to [StreamFacts]. */
internal data class TrackFacts(
    val audio: List<TrackChoice> = emptyList(),
    val subtitles: List<TrackChoice> = emptyList(),
    val soundNotSupported: Boolean = false,
)

/** The choice of audio and subtitles. T80 writes it. Until then the player chooses. */
internal open class Tracks {
    /** Called before a channel opens, so that it starts with the languages of the profile. */
    open suspend fun prepare(player: Player, profile: ProfileId) = Unit

    /** Called whenever the tracks of the stream change. */
    open fun read(player: Player): TrackFacts = TrackFacts()

    /** The user chose the audio track [id] of [TrackChoice]. */
    open suspend fun selectAudio(player: Player, profile: ProfileId, id: String) = Unit

    /** The user chose the subtitles [id]. null: none. */
    open suspend fun selectSubtitles(player: Player, profile: ProfileId, id: String?) = Unit
}
