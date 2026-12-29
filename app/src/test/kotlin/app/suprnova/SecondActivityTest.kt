package app.suprnova

import android.os.Looper
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Modifier
import androidx.media3.common.Player
import app.suprnova.core.playback.PlayerHolder
import app.suprnova.core.playback.RealVideoArea
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertSame
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf

@RunWith(RobolectricTestRunner::class)
class SecondActivityTest {
    private val given = mutableListOf<Any?>()
    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { self, method, values ->
        when (method.name) {
            "setVideoSurfaceView" -> { given += values[0]; null }
            "getVideoSize" -> androidx.media3.common.VideoSize.UNKNOWN
            "getPlaybackState" -> Player.STATE_READY
            "getApplicationLooper" -> Looper.getMainLooper()
            "isCommandAvailable" -> true
            "getCurrentTracks" -> androidx.media3.common.Tracks.EMPTY
            "equals" -> self === values[0]
            "hashCode" -> 1
            "toString" -> "player"
            else -> null
        }
    } as Player

    private fun settle() = repeat(3) {
        Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
    }

    private fun surface(view: View): SurfaceView? = view as? SurfaceView
        ?: (view as? ViewGroup)?.let { group -> (0 until group.childCount).firstNotNullOfOrNull { surface(group.getChildAt(it)) } }

    @Test fun theFirstActivityGetsThePictureBack() {
        val holder = PlayerHolder().also { it.player = player }
        fun open() = Robolectric.buildActivity(ComponentActivity::class.java).setup().also {
            it.get().setContent { RealVideoArea(holder).Show(Modifier.fillMaxSize()) }
            settle()
        }
        val first = open()
        val own = surface(first.get().window.decorView)
        assertSame(own, given.last())
        first.pause().stop()
        val second = open()
        assertSame(surface(second.get().window.decorView), given.last())
        second.pause()
        first.restart().start().resume()
        settle()
        second.stop().destroy()
        settle()
        assertSame("The player still draws on the closed activity", own, given.last())
    }
}
