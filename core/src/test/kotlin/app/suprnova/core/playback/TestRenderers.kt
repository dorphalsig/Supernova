@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.os.Handler
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.DecoderInputBuffer
import androidx.media3.exoplayer.BaseRenderer
import androidx.media3.exoplayer.DecoderCounters
import androidx.media3.exoplayer.FormatHolder
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RendererCapabilities
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.metadata.MetadataOutput
import androidx.media3.exoplayer.text.TextOutput
import androidx.media3.exoplayer.video.VideoRendererEventListener

/**
 * Stands in for the decoders, which a computer does not have. Everything before them is the real player: requests,
 * reading of MPEG-TS and HLS, track choice and buffer. The first sample counts as the first picture or sound.
 */
internal class TestRenderers : RenderersFactory {
    private companion object {
        /** The name of the decoder that the video renderer says it starts. */
        const val DECODER = "c2.test.avc.decoder"
    }

    /** Track types that this device can't decode. */
    @Volatile var notSupported: Set<Int> = emptySet()

    /** The decoder reads data, but never gives a picture. */
    @Volatile var noPicture = false

    /** The decoder fails at its first sample. */
    @Volatile var broken = false

    /** How long the decoder needs for its first picture or sound, on the clock of the player. */
    @Volatile var firstTakesMs = 0L

    /** Only the video decoder fails. */
    @Volatile var brokenPicture = false

    /** The place in the movie of the first picture that the running stream gave. */
    @Volatile var firstPictureMs = -1L

    override fun createRenderers(
        eventHandler: Handler, videoRendererEventListener: VideoRendererEventListener,
        audioRendererEventListener: AudioRendererEventListener, textRendererOutput: TextOutput, metadataRendererOutput: MetadataOutput,
    ): Array<Renderer> {
        val video = VideoRendererEventListener.EventDispatcher(eventHandler, videoRendererEventListener)
        val audio = AudioRendererEventListener.EventDispatcher(eventHandler, audioRendererEventListener)
        return arrayOf(
            TestRenderer(C.TRACK_TYPE_VIDEO, video) { if (!noPicture) video.renderedFirstFrame(Any()) },
            TestRenderer(C.TRACK_TYPE_AUDIO, null) { if (!noPicture) audio.positionAdvancing(0) },
        )
    }

    private inner class TestRenderer(
        type: Int, private val video: VideoRendererEventListener.EventDispatcher?, private val onFirst: () -> Unit,
    ) : BaseRenderer(type) {
        private var counters = DecoderCounters()
        private val holder = FormatHolder()
        private val sample = DecoderInputBuffer(DecoderInputBuffer.BUFFER_REPLACEMENT_MODE_NORMAL)
        private var format: Format? = null
        private var first = true
        private var enabledAtMs = 0L
        private var readUntilUs = Long.MIN_VALUE

        /** The buffer is empty. Only then does the player report that a stream broke off. */
        private var starved = false

        override fun getName() = "TestRenderer"
        override fun isReady() = !first && !starved
        override fun isEnded() = hasReadStreamToEnd()

        override fun supportsFormat(format: Format) = RendererCapabilities.create(
            when {
                MimeTypes.getTrackType(format.sampleMimeType) != trackType -> C.FORMAT_UNSUPPORTED_TYPE
                trackType in notSupported -> C.FORMAT_UNSUPPORTED_SUBTYPE
                else -> C.FORMAT_HANDLED
            },
        )

        override fun onEnabled(joining: Boolean, mayRenderStartOfStream: Boolean) {
            first = true
            enabledAtMs = clock.elapsedRealtime()
            readUntilUs = Long.MIN_VALUE
            counters = DecoderCounters()
            video?.enabled(counters)
        }

        override fun onDisabled() {
            // Only the video renderer has a dispatcher.
            if (format != null) video?.decoderReleased(DECODER)
            format = null
            video?.disabled(counters)
        }

        override fun onPositionReset(positionUs: Long, joining: Boolean, sampleStreamIsResetToKeyFrame: Boolean) {
            readUntilUs = Long.MIN_VALUE
            starved = true
        }

        override fun render(positionUs: Long, elapsedRealtimeUs: Long) {
            starved = false
            if (first && clock.elapsedRealtime() - enabledAtMs < firstTakesMs) return
            while (readUntilUs <= positionUs) {
                sample.clear()
                when (readSource(holder, sample, 0)) {
                    C.RESULT_FORMAT_READ -> {
                        if (format == null) video?.decoderInitialized(DECODER, 0, 0)
                        format = holder.format
                        video?.inputFormatChanged(checkNotNull(format), null)
                    }
                    C.RESULT_BUFFER_READ -> if (sample.isEndOfStream) return else take()
                    else -> {
                        starved = true
                        return
                    }
                }
            }
        }

        private fun take() {
            if (broken || (brokenPicture && trackType == C.TRACK_TYPE_VIDEO)) throw createRendererException(IllegalStateException("broken"), format, PlaybackException.ERROR_CODE_DECODING_FAILED)
            readUntilUs = sample.timeUs
            if (first) video?.videoSizeChanged(VideoSize(1920, 1080))
            if (first && trackType == C.TRACK_TYPE_VIDEO) firstPictureMs = (sample.timeUs - streamOffsetUs) / 1_000
            if (first) onFirst()
            first = false
            counters.renderedOutputBufferCount++
        }
    }
}
