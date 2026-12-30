package app.suprnova.core.playback

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.Tracks as PlayerTracks
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/** Whether the stream has a picture, but the player chose none. A radio stream has no picture, so it misses none. */
internal val PlayerTracks.pictureNotSupported: Boolean
    get() = containsType(C.TRACK_TYPE_VIDEO) && !isTypeSelected(C.TRACK_TYPE_VIDEO)

// Enums, because the logger removes every text.
private enum class Container { TS, HLS, MP4, MATROSKA, AVI, OTHER, UNKNOWN }

private enum class VideoCodec { NONE, H264, H265, MPEG2, MPEG4, VP9, AV1, VC1, DOLBY_VISION, OTHER }

private enum class AudioCodec { NONE, AAC, MPEG, AC3, EAC3, AC4, DTS, TRUEHD, OPUS, VORBIS, FLAC, PCM, OTHER }

/** Says in the log what the stream [number] holds. It holds no name and no address. */
internal fun logFormat(number: Long, tracks: PlayerTracks) {
    val video = tracks.formatOf(C.TRACK_TYPE_VIDEO)
    val audio = tracks.formatOf(C.TRACK_TYPE_AUDIO)
    log.info(
        "Stream {} format: container {}, video {} {}x{}, audio {}, video track there {}, supported {}, chosen {}",
        number, containerOf((video ?: audio)?.containerMimeType), videoCodecOf(video), video?.width?.coerceAtLeast(0) ?: 0,
        video?.height?.coerceAtLeast(0) ?: 0, audioCodecOf(audio), tracks.containsType(C.TRACK_TYPE_VIDEO),
        tracks.isTypeSupported(C.TRACK_TYPE_VIDEO), tracks.isTypeSelected(C.TRACK_TYPE_VIDEO),
    )
}

/** The chosen format of this type, otherwise the first one. */
private fun PlayerTracks.formatOf(type: Int): Format? {
    val groups = groups.filter { it.type == type }
    val chosen = groups.firstNotNullOfOrNull { group ->
        (0 until group.length).firstOrNull(group::isTrackSelected)?.let(group::getTrackFormat)
    }
    return chosen ?: groups.firstOrNull()?.getTrackFormat(0)
}

private fun containerOf(mimeType: String?) = when (mimeType) {
    null -> Container.UNKNOWN
    MimeTypes.VIDEO_MP2T -> Container.TS
    MimeTypes.APPLICATION_M3U8 -> Container.HLS
    MimeTypes.VIDEO_MP4, MimeTypes.AUDIO_MP4 -> Container.MP4
    MimeTypes.VIDEO_MATROSKA, MimeTypes.VIDEO_WEBM, MimeTypes.AUDIO_MATROSKA, MimeTypes.AUDIO_WEBM -> Container.MATROSKA
    MimeTypes.VIDEO_AVI -> Container.AVI
    else -> Container.OTHER
}

private fun videoCodecOf(format: Format?) = if (format == null) VideoCodec.NONE else when (format.sampleMimeType) {
    MimeTypes.VIDEO_H264 -> VideoCodec.H264
    MimeTypes.VIDEO_H265 -> VideoCodec.H265
    MimeTypes.VIDEO_MPEG2 -> VideoCodec.MPEG2
    MimeTypes.VIDEO_MP4V -> VideoCodec.MPEG4
    MimeTypes.VIDEO_VP9 -> VideoCodec.VP9
    MimeTypes.VIDEO_AV1 -> VideoCodec.AV1
    MimeTypes.VIDEO_VC1 -> VideoCodec.VC1
    MimeTypes.VIDEO_DOLBY_VISION -> VideoCodec.DOLBY_VISION
    else -> VideoCodec.OTHER
}

private fun audioCodecOf(format: Format?) = if (format == null) AudioCodec.NONE else when (format.sampleMimeType) {
    MimeTypes.AUDIO_AAC -> AudioCodec.AAC
    MimeTypes.AUDIO_MPEG, MimeTypes.AUDIO_MPEG_L1, MimeTypes.AUDIO_MPEG_L2 -> AudioCodec.MPEG
    MimeTypes.AUDIO_AC3 -> AudioCodec.AC3
    MimeTypes.AUDIO_E_AC3, MimeTypes.AUDIO_E_AC3_JOC -> AudioCodec.EAC3
    MimeTypes.AUDIO_AC4 -> AudioCodec.AC4
    MimeTypes.AUDIO_DTS, MimeTypes.AUDIO_DTS_HD, MimeTypes.AUDIO_DTS_EXPRESS -> AudioCodec.DTS
    MimeTypes.AUDIO_TRUEHD -> AudioCodec.TRUEHD
    MimeTypes.AUDIO_OPUS -> AudioCodec.OPUS
    MimeTypes.AUDIO_VORBIS -> AudioCodec.VORBIS
    MimeTypes.AUDIO_FLAC -> AudioCodec.FLAC
    MimeTypes.AUDIO_RAW -> AudioCodec.PCM
    else -> AudioCodec.OTHER
}
