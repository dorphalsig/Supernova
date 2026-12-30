@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import app.suprnova.core.R
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Written
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.UserStore
import java.util.Locale
import kotlinx.coroutines.flow.first
import org.slf4j.LoggerFactory
import androidx.media3.common.Tracks as PlayerTracks

private val log = LoggerFactory.getLogger("playback")

/** What the tracks of a stream give to [StreamFacts] and [MovieTracks]. */
internal data class TrackFacts(
    val audio: List<TrackChoice> = emptyList(),
    val subtitles: List<TrackChoice> = emptyList(),
    val soundNotSupported: Boolean = false,
)

/**
 * The choice of sound and subtitles, for channels and movies. It keeps the chosen languages in the profile. All functions
 * are called on main.
 */
internal class Tracks(private val context: Context, private val users: UserStore) {
    /** Called before a channel or a movie opens, so that it starts with the languages of the profile. */
    suspend fun prepare(player: Player, profile: ProfileId) {
        val saved = users.profile(profile).first()
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .setPreferredAudioLanguages(*listOfNotNull(saved.audioLanguage).toTypedArray())
            .setPreferredTextLanguages(*listOfNotNull(saved.subtitleLanguage).toTypedArray())
            // Only the saved language turns subtitles on, not a mark of the stream.
            .setIgnoredTextSelectionFlags(C.SELECTION_FLAG_DEFAULT or C.SELECTION_FLAG_FORCED)
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, saved.subtitleLanguage == null)
            .build()
    }

    /** Called whenever the tracks of the stream change. */
    fun read(player: Player): TrackFacts {
        val tracks = player.currentTracks
        return TrackFacts(
            audio = choices(tracks, C.TRACK_TYPE_AUDIO),
            subtitles = choices(tracks, C.TRACK_TYPE_TEXT),
            soundNotSupported = tracks.containsType(C.TRACK_TYPE_AUDIO) && !tracks.isTypeSelected(C.TRACK_TYPE_AUDIO),
        )
    }

    /** The user chose the sound [id] of [TrackChoice]. */
    suspend fun selectAudio(player: Player, profile: ProfileId, id: String) {
        val group = group(player, C.TRACK_TYPE_AUDIO, id) ?: return
        val language = languageOf(group.getTrackFormat(0))
        val parameters = player.trackSelectionParameters.buildUpon().setOverrideForType(overrideOf(group))
        if (language != null) parameters.setPreferredAudioLanguages(language)
        player.trackSelectionParameters = parameters.build()
        log.debug("Sound track {} is chosen", id.toInt())
        if (language != null) save(profile) { it.copy(audioLanguage = language) }
    }

    /** The user chose the subtitles [id]. null: none. */
    suspend fun selectSubtitles(player: Player, profile: ProfileId, id: String?) {
        val parameters = player.trackSelectionParameters.buildUpon()
        if (id == null) {
            player.trackSelectionParameters =
                parameters.clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            log.debug("Subtitles are off")
            save(profile) { it.copy(subtitleLanguage = null) }
            return
        }
        val group = group(player, C.TRACK_TYPE_TEXT, id) ?: return
        val language = languageOf(group.getTrackFormat(0))
        parameters.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setOverrideForType(overrideOf(group))
        if (language != null) parameters.setPreferredTextLanguages(language)
        player.trackSelectionParameters = parameters.build()
        log.debug("Subtitle track {} is chosen", id.toInt())
        if (language != null) save(profile) { it.copy(subtitleLanguage = language) }
    }

    private suspend fun save(profile: ProfileId, change: (Profile) -> Profile) {
        val new = change(users.profile(profile).first())
        if (users.savePlayerLanguages(profile, new.audioLanguage, new.subtitleLanguage) !is Written.Ok) {
            log.info("The languages of the profile were not saved")
        }
    }

    /** The group [id] of the stream, if it is one of this type and can be chosen. */
    private fun group(player: Player, type: Int, id: String): PlayerTracks.Group? =
        id.toIntOrNull()?.let(player.currentTracks.groups::getOrNull)?.takeIf { it.type == type && it.isSupported(true) }

    private fun overrideOf(group: PlayerTracks.Group): TrackSelectionOverride {
        // All tracks that play, so that the player can still adapt between them.
        val playable = (0 until group.length).filter { group.isTrackSupported(it, true) }
        return TrackSelectionOverride(group.mediaTrackGroup, playable)
    }

    private fun choices(tracks: PlayerTracks, type: Int): List<TrackChoice> = tracks.groups.withIndex()
        .filter { (_, group) -> group.type == type && !isAddedCaption(group.getTrackFormat(0)) }
        .mapIndexed { place, (number, group) ->
            val format = group.getTrackFormat(0)
            TrackChoice(
                id = number.toString(),
                label = labelOf(format, place),
                selected = group.isSelected,
                supported = group.isSupported(true),
                detail = if (type == C.TRACK_TYPE_AUDIO) soundDetail(format) else subtitleDetail(format),
            )
        }

    /** Media3 adds this track to each MPEG-TS stream with H.264 or H.265 video, whether it has captions or not. */
    private fun isAddedCaption(format: Format): Boolean {
        // Subtitles that are read while loading name their first type in codecs.
        val type = if (format.sampleMimeType == MimeTypes.APPLICATION_MEDIA3_CUES) format.codecs else format.sampleMimeType
        val isCaption = type == MimeTypes.APPLICATION_CEA608 || type == MimeTypes.APPLICATION_CEA708
        return isCaption && languageOf(format) == null && format.accessibilityChannel == Format.NO_VALUE
    }

    private fun languageOf(format: Format): String? = format.language?.takeIf { it != C.LANGUAGE_UNDETERMINED }

    private fun labelOf(format: Format, place: Int): String {
        val device = context.resources.configuration.locales[0]
        val language = languageOf(format)?.let { Locale.forLanguageTag(it).getDisplayName(device) }
        return language?.replaceFirstChar { it.titlecase(device) }
            ?: format.label
            ?: context.getString(R.string.common_track_number, (place + 1).toString())
    }

    private fun soundDetail(format: Format): String? {
        val speakers = when (val count = format.channelCount) {
            Format.NO_VALUE -> null
            1 -> context.getString(R.string.common_sound_mono)
            2 -> context.getString(R.string.common_sound_stereo)
            // From 6 channels on, one of them is the speaker for the deep tones: 5.1 and 7.1.
            else -> context.getString(
                R.string.common_sound_speakers, (if (count >= 6) count - 1 else count).toString(), (if (count >= 6) 1 else 0).toString(),
            )
        }
        if (format.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO == 0) return speakers
        val described = context.getString(R.string.common_sound_audio_description)
        return if (speakers == null) described else context.getString(R.string.common_two_parts, speakers, described)
    }

    private fun subtitleDetail(format: Format): String? =
        if (format.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND == 0) null
        else context.getString(R.string.common_subtitles_with_sounds)
}
