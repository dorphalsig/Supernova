package app.suprnova.core.playback

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.storage.PlayableListing
import org.slf4j.LoggerFactory

private val worstToBest = listOf(Quality.SD, Quality.NONE, Quality.HD, Quality.FHD, Quality.UHD_4K, Quality.UHD_8K)

/** The picture size that a quality stands for. NONE says nothing about it, so every device may try it. */
private val pictureSizes = mapOf(
    Quality.SD to (720 to 576), Quality.HD to (1280 to 720), Quality.FHD to (1920 to 1080),
    Quality.UHD_4K to (3840 to 2160), Quality.UHD_8K to (7680 to 4320),
)

/**
 * The listings of a channel in the order in which they are tried: the chosen one, then from the best to the worst that
 * the device decodes. What the device says it can't decode comes last, the smallest picture first, because some devices
 * play more than they name. Equal ones keep their order, the lowest number first.
 */
internal fun inOrder(listings: List<PlayableListing>, chosen: ListingId?, decodable: Set<Quality>): List<PlayableListing> {
    fun rank(listing: PlayableListing) = worstToBest.indexOf(listing.quality)
    val (possible, others) = listings.partition { it.quality in decodable }
    val sorted = possible.sortedByDescending(::rank) + others.sortedBy(::rank)
    return sorted.sortedByDescending { it.listing == chosen }
}

/** The qualities that a video decoder of this device supports for H.264 or H.265. The first call can take a while. */
internal fun decodableQualities(): Set<Quality> {
    val decoders = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { !it.isEncoder }.flatMap(::videoSizes)
    val sizes = pictureSizes.filterValues { (width, height) -> decoders.any { it.isSizeSupported(width, height) } }
    LoggerFactory.getLogger("playback").info("The best picture that this device decodes: {}", sizes.keys.maxByOrNull(worstToBest::indexOf))
    return sizes.keys + Quality.NONE
}

private fun videoSizes(codec: MediaCodecInfo): List<MediaCodecInfo.VideoCapabilities> =
    codec.supportedTypes.filter { it.equals(MediaFormat.MIMETYPE_VIDEO_AVC, true) || it.equals(MediaFormat.MIMETYPE_VIDEO_HEVC, true) }
        .mapNotNull { codec.getCapabilitiesForType(it).videoCapabilities }
