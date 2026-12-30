@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ForwardingRenderer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory

/**
 * The renderers of [factory], which play all that arrived before they report that the connection broke off.
 *
 * Media3 asks a renderer for this error as soon as it can't show anything. That is the case when its data is used up, but
 * also while its decoder still works on the first picture. Then the player would end with seconds of the stream unplayed.
 */
internal fun playWhatArrived(factory: RenderersFactory) = RenderersFactory { handler, video, audio, text, metadata ->
    factory.createRenderers(handler, video, audio, text, metadata).map {
        // Media3 looks for the classes of the other renderers, so they stay as they are.
        if (it.trackType == C.TRACK_TYPE_VIDEO || it.trackType == C.TRACK_TYPE_AUDIO) PatientRenderer(it) else it
    }.toTypedArray()
}

private class PatientRenderer(renderer: Renderer) : ForwardingRenderer(renderer) {
    /** The error stays in the stream, so it comes when the data is used up. START_LIMIT ends a decoder that takes none. */
    override fun maybeThrowStreamError() {
        if (stream?.isReady != true) super.maybeThrowStreamError()
    }
}
