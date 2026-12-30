package app.suprnova.core.playback

import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.ui.SubtitleView
import androidx.media3.common.Player
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.lang.reflect.Proxy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Does the picture area give its one surface to a player that comes later, keep the screen on and show subtitles? */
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

    private fun linesShown(): List<String> {
        val view = views().filterIsInstance<SubtitleView>().single()
        // The view has no question for what it shows.
        val cues = SubtitleView::class.java.getDeclaredField("cues").apply { isAccessible = true }.get(view) as List<*>
        return cues.map { (it as Cue).text.toString() }
    }

    @Test fun whatTheSubtitlesSayStandsOverThePicture() {
        val player = androidx.media3.exoplayer.ExoPlayer.Builder(compose.activity).build()
        val listeners = mutableListOf<Player.Listener>()
        var current = CueGroup(listOf(Cue.Builder().setText("First").build()), 0)
        holder.player = Proxy.newProxyInstance(Player::class.java.classLoader, arrayOf(Player::class.java)) { _, method, values ->
            val result = method.invoke(player, *(values ?: emptyArray()))
            when (method.name) {
                "addListener" -> listeners.add(values[0] as Player.Listener)
                "removeListener" -> listeners.remove(values[0])
            }
            if (method.name == "getCurrentCues") current else if (method.name == "isCommandAvailable") true else result
        } as Player
        compose.setContent { RealVideoArea(holder).Show(Modifier.size(160.dp, 90.dp)) }
        compose.waitForIdle()
        assertEquals("the line that stood already", listOf("First"), linesShown())
        for (lines in listOf(listOf("Second"), emptyList())) {
            current = CueGroup(lines.map { Cue.Builder().setText(it).build() }, 0)
            compose.runOnUiThread { listeners.toList().forEach { it.onCues(current) } }
            compose.waitForIdle()
            assertEquals(lines, linesShown())
        }
        // Over the picture: the view of the subtitles is drawn after the surface.
        val all = views()
        assertTrue(all.indexOfFirst { it is SubtitleView } > all.indexOfFirst { it is SurfaceView })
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
