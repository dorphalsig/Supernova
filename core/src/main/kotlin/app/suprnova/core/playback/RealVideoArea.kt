@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame

/**
 * Shows the picture of the player in [holder], as a whole and in its own shape, on black. It is a SurfaceView, because
 * only that shows video in the full resolution of a TV (DEC-64).
 */
class RealVideoArea(private val holder: PlayerHolder) : VideoArea {
    @Composable
    override fun Show(modifier: Modifier) {
        // Without this the TV starts its screen saver during a long program, and leaving the app stops the channel.
        Box((if (holder.keepScreenOn) modifier.keepScreenOn() else modifier).background(Color.Black)) {
            ContentFrame(holder.player, Modifier.fillMaxSize())
        }
    }
}
