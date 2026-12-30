package app.suprnova.core.playback

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import org.robolectric.shadows.ShadowSurfaceView.FakeSurfaceHolder
import org.robolectric.shadows.ShadowLog
import org.robolectric.Shadows.shadowOf
import org.junit.rules.TemporaryFolder
import org.junit.Before
import org.junit.Assert.assertTrue
import org.junit.After
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Dispatchers
import java.time.Duration
import java.io.ByteArrayOutputStream
import app.suprnova.core.log.RealLogFile
import app.suprnova.core.log.LogOutput
import android.os.Looper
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

    @get:Rule val temp = TemporaryFolder()
    private lateinit var file: RealLogFile

    @Before fun startLog() {
        LogOutput.detach()
        file = RealLogFile(temp.root.resolve("log"), temp.root.resolve("cache"), null, testBuild = false, io = Dispatchers.Unconfined)
    }

    @After fun stopLog() = LogOutput.detach()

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

    @Test fun aResizeWritesOnlyItsLastSizeAndTwoViewsAreToldApart() {
        ShadowLog.clear()
        val surfaces = SurfaceLog(holder)
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(compose.activity).build()
        val first = SurfaceView(compose.activity)
        val second = SurfaceView(compose.activity)
        holder.stream = 7
        compose.runOnUiThread {
            val watched = surfaces.watch(player)
            watched.setVideoSurfaceView(first)
            val callbacks = (first.holder as FakeSurfaceHolder).callbacks.toList()
            callbacks.forEach { it.surfaceCreated(first.holder) }
            for (width in listOf(10, 20, 30)) callbacks.forEach { it.surfaceChanged(first.holder, 0, width, 9) }
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(1))
            callbacks.forEach { it.surfaceChanged(first.holder, 0, 40, 9) }
            callbacks.forEach { it.surfaceDestroyed(first.holder) }
            watched.clearVideoSurfaceView(first)
            watched.setVideoSurfaceView(second)
        }
        // The test build writes to logcat, and before a log file exists the lines wait, so this reads them from the file.
        val lines = written().lines().filter { "Stream 7 view" in it }.map { it.substringAfter("Stream 7 ") }
        assertEquals(
            listOf(
                "view 1: attached to the player", "view 1: surface created", "view 1: surface is 30x9",
                "view 1: surface is 40x9", "view 1: surface destroyed", "view 1: detached from the player",
                "view 2: attached to the player",
            ),
            lines.filter { "the view is" !in it && "surface is not" !in it && "already" !in it },
        )
        player.release()
    }

    private fun written(): String = runBlocking {
        assertTrue(file.prepare())
        ByteArrayOutputStream().also { file.writeTo(it) }.toString()
    }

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
