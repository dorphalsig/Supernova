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
            CompositionLocalProvider(LocalVideoArea provides parts.videoArea, LocalChannelLogo provides parts.channelLogo) {
                AppFrame(parts.viewModels)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // There is no floating window yet (S39), so it is not allowed and the answer is never to open one.
        leaving?.leave(pipAllowed = false)
    }

    override fun onStop() {
        super.onStop()
        leaving?.run {
            hidden()
            windowClosed()
        }
    }
}
