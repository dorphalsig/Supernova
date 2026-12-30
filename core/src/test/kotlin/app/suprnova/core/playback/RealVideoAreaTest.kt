package app.suprnova.core.playback

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Does the picture area give its one surface to a player that comes later, and does it keep the screen on? */
@RunWith(AndroidJUnit4::class)
class RealVideoAreaTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val holder = PlayerHolder()

    private fun views(view: View = compose.activity.window.decorView): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    @Test fun aPlayerThatComesLaterGetsTheSurface() {
        compose.setContent { RealVideoArea(holder).Show(Modifier.size(160.dp, 90.dp)) }
        compose.waitForIdle()
        val surface = views().filterIsInstance<SurfaceView>().single()
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(compose.activity).build()
        val given = mutableListOf<Any?>()
        holder.player = recording(player, given)
        compose.waitForIdle()
        assertSame(surface, given.last())
        player.release()
    }

    /** The app was opened twice, such as by the installer and by its icon, and the second activity was closed. */
    @Test fun anActivityThatShowsAgainGetsThePlayerBack() {
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(compose.activity).build()
        val given = mutableListOf<Any?>()
        holder.player = recording(player, given)
        compose.setContent { RealVideoArea(holder).Show(Modifier.size(160.dp, 90.dp)) }
        compose.waitForIdle()
        assertSame(views().filterIsInstance<SurfaceView>().single(), given.last())

        compose.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
        val second = SurfaceView(compose.activity)
        checkNotNull(holder.player).setVideoSurfaceView(second)
        compose.waitForIdle()
        assertSame("The hidden activity took the player", second, given.last())
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        compose.waitForIdle()
        assertSame(views().filterIsInstance<SurfaceView>().single(), given.last())
        player.release()
    }

    /** The player, with the views that it gets in [given]. */
    private fun recording(player: Player, given: MutableList<Any?>) =
        Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, values ->
            if (method.name == "setVideoSurfaceView") given += values[0]
            method.invoke(player, *(values ?: emptyArray()))
        } as Player

    @Test fun theScreenStaysOnOnlyWhileTheTunerSaysSo() {
        compose.setContent { RealVideoArea(holder).Show(Modifier.size(160.dp, 90.dp)) }
        fun kept() = views().any { it.keepScreenOn }
        for (on in listOf(false, true, false)) {
            holder.keepScreenOn = on
            compose.waitForIdle()
            assertEquals(on, kept())
        }
    }
}
