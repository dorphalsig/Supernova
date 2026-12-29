package app.suprnova

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import app.suprnova.core.playback.Leaving
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.screens.LocalBackdrop
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.tablet.frame.AppFrame

/** The one activity of the tablet app. It shows the frame of the screens and tells [Leaving] when the app is left. */
class TabletActivity : ComponentActivity() {
    /** Null if this activity only started the other one. */
    private var leaving: Leaving? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (isTelevision()) return switchTo(TvActivity::class.java)
        // The screens get the size of the on-screen keyboard and make room for it themselves.
        enableEdgeToEdge(SystemBarStyle.dark(Color.TRANSPARENT), SystemBarStyle.dark(Color.TRANSPARENT))
        @Suppress("DEPRECATION") // Without it Android 10 and older do not report the keyboard.
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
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

    // onUserLeaveHint does not call Leaving.leave until the floating window exists (S39). On Android 36 that event also comes
    // when another app opens beside this one. The app stays visible then, and the video must go on. When the app is really
    // left, onStop follows and stops the video.
    override fun onStop() {
        super.onStop()
        leaving?.run {
            hidden()
            windowClosed()
        }
    }
}
