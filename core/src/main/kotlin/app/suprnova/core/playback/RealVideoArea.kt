@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.keepScreenOn
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.ContentFrame

/**
 * Shows the picture of the player in [holder], as a whole and in its own shape, on black. It is a SurfaceView, because
 * only that shows video in the full resolution of a TV (DEC-64).
 */
class RealVideoArea(private val holder: PlayerHolder) : VideoArea {
    private val surfaces = SurfaceLog(holder)

    @Composable
    override fun Show(modifier: Modifier) {
        val orientation = LocalConfiguration.current.orientation
        LaunchedEffect(orientation) { surfaces.turned(orientation) }
        // The surface gives itself to this player, so that the log learns which view it is.
        val player = remember(holder.player) { holder.player?.let(surfaces::watch) }
        // Without this the TV starts its screen saver during a long program, and leaving the app stops the channel.
        Box((if (holder.keepScreenOn) modifier.keepScreenOn() else modifier).background(Color.Black)) {
            // While this activity was not visible, another one can have taken the player to its own surface. The player keeps
            // that one even after the other activity is closed. A new surface after each absence gets the player back.
            // It is made when this one shows, not when it hides: then it would take the player from the other activity.
            var returns by remember { mutableIntStateOf(0) }
            var wasHidden by remember { mutableStateOf(false) }
            LifecycleStartEffect(Unit) {
                if (wasHidden) returns++
                onStopOrDispose { wasHidden = true }
            }
            key(returns) { ContentFrame(player, Modifier.fillMaxSize(), shutter = { Cover() }) }
        }
    }

    /** The black cover of ContentFrame, which hides the surface until the player has a picture. */
    @Composable
    private fun Cover() {
        DisposableEffect(Unit) {
            surfaces.covered(true)
            onDispose { surfaces.covered(false) }
        }
        Box(Modifier.fillMaxSize().background(Color.Black))
    }
}
