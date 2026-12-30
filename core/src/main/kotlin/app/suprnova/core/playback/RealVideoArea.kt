@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.SubtitleView
import androidx.media3.ui.compose.ContentFrame
import androidx.media3.ui.compose.modifiers.resizeWithContentScale
import androidx.media3.ui.compose.state.rememberPresentationState

/**
 * Shows the picture of the player in [holder], as a whole and in its own shape, on black. It is a SurfaceView, because
 * only that shows video in the full resolution of a TV (DEC-64). Subtitles stand over the picture.
 */
class RealVideoArea(private val holder: PlayerHolder) : VideoArea {
    @Composable
    override fun Show(modifier: Modifier) {
        // Without this the TV starts its screen saver during a long program, and leaving the app stops the channel.
        Box((if (holder.keepScreenOn) modifier.keepScreenOn() else modifier).background(Color.Black)) {
            ContentFrame(holder.player, Modifier.fillMaxSize())
            Subtitles(holder.player)
        }
    }
}

/** Draws what the subtitles say now, over the area of the picture, in the size and style that the user set in Android. */
@Composable
private fun BoxScope.Subtitles(player: Player?) {
    var cues by remember { mutableStateOf(emptyList<Cue>()) }
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onCues(cueGroup: CueGroup) {
                cues = cueGroup.cues
            }
        }
        player?.addListener(listener)
        // A surface that comes late, such as after the small picture, shows the line that stands already.
        cues = if (player?.isCommandAvailable(Player.COMMAND_GET_TEXT) == true) player.currentCues.cues else emptyList()
        onDispose { player?.removeListener(listener) }
    }
    val picture = rememberPresentationState(player)
    AndroidView(
        factory = { context ->
            SubtitleView(context).apply {
                setUserDefaultStyle()
                setUserDefaultTextSize()
            }
        },
        modifier = Modifier.align(Alignment.Center).resizeWithContentScale(ContentScale.Fit, picture.videoSizeDp),
        update = { it.setCues(cues) },
    )
}
