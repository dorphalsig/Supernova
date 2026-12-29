package app.suprnova

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.runtime.CompositionLocalProvider
import app.suprnova.core.playback.Leaving
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.screens.LocalBackdrop
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.tv.frame.AppFrame

/** The one activity of the TV app. It shows the frame of the screens and tells [Leaving] when the app is left. */
class TvActivity : ComponentActivity() {
    /** Null if this activity only started the other one. */
    private var leaving: Leaving? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!isTelevision()) return switchTo(TabletActivity::class.java)
        val parts = (application as SuprnovaApp).parts
        // First, so that it follows the tuner from the start.
        leaving = parts.leaving
        setContent {
            CompositionLocalProvider(
                LocalVideoArea provides parts.videoArea,
                LocalChannelLogo provides parts.channelLogo,
                LocalPoster provides parts.poster,
                LocalBackdrop provides parts.backdrop,
            ) {
                AppFrame(parts.viewModels)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        leaving?.run {
            // A TV has no floating window.
            leave(pipAllowed = false)
            hidden()
        }
    }
}
