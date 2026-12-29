package app.suprnova

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.media3.common.FlagSet
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import app.suprnova.core.playback.PlayerHolder
import app.suprnova.core.playback.RealVideoArea
import app.suprnova.core.playback.TitleState
import app.suprnova.core.playback.VideoArea
import app.suprnova.core.screens.ExampleStates
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.VideoPlace
import app.suprnova.tablet.frame.VideoLayer
import app.suprnova.tablet.player.MoviePlayerScreen
import java.lang.reflect.Proxy
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.ParameterizedRobolectricTestRunner
import org.robolectric.Robolectric
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode

@RunWith(ParameterizedRobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MoviePictureSizeTest(private val dpi: Int, private val upright: Boolean, private val afterChannel: Boolean) {
    private var place by mutableStateOf(VideoPlace.HIDDEN)
    private var size = VideoSize.UNKNOWN
    private val listeners = mutableListOf<Player.Listener>()
    private val player = Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Player::class.java)) { self, method, values ->
        when (method.name) {
            "addListener" -> { listeners += values[0] as Player.Listener; null }
            "removeListener" -> { listeners -= values[0] as Player.Listener; null }
            "getVideoSize" -> size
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
        androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
        shadowOf(Looper.getMainLooper()).idleFor(300, TimeUnit.MILLISECONDS)
        // Robolectric draws no frame by itself, and Compose lays out before it draws.
        shown?.let { it.draw(Canvas(Bitmap.createBitmap(it.width, it.height, Bitmap.Config.ARGB_8888))) }
    }

    private var shown: View? = null

    private fun hasSize(new: VideoSize) {
        size = new
        val events = Player.Events(FlagSet.Builder().add(Player.EVENT_VIDEO_SIZE_CHANGED).add(Player.EVENT_RENDERED_FIRST_FRAME).build())
        listeners.toList().forEach { it.onEvents(player, events) }
        settle()
    }

    private fun setScreen() {
        val w = 1512 * 160 / dpi
        val h = 2419 * 160 / dpi
        RuntimeEnvironment.setQualifiers(if (upright) "w${w}dp-h${h}dp-port-${dpi}dpi" else "w${h}dp-h${w}dp-land-${dpi}dpi")
    }

    private fun views(view: View): List<View> =
        listOf(view) + if (view is ViewGroup) (0 until view.childCount).flatMap { views(view.getChildAt(it)) } else emptyList()

    @Test fun theSurfaceHasTheShapeOfTheMovie() {
        setScreen()
        val holder = PlayerHolder()
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        shown = activity.window.decorView
        activity.setContent {
            CompositionLocalProvider(LocalVideoArea provides RealVideoArea(holder)) { Box(Modifier.fillMaxSize()) { VideoLayer(place) } }
        }
        settle()
        val surface = views(activity.window.decorView).filterIsInstance<SurfaceView>().single()
        fun now() = "${surface.width}x${surface.height}"
        val steps = mutableListOf("hidden ${now()}")
        holder.player = player
        settle()
        if (afterChannel) {
            place = VideoPlace.FULL
            hasSize(VideoSize(1920, 1080))
            steps += "channel ${now()}"
            place = VideoPlace.HIDDEN
            settle()
            steps += "left ${now()}"
        }
        place = VideoPlace.FULL
        settle()
        steps += "opened ${now()}"
        assertTrue("$steps", surface.width > 0 && surface.height > 0)
        hasSize(VideoSize(1920, 816))
        steps += "movie ${now()}"
        println("SURFACE $dpi upright=$upright afterChannel=$afterChannel screen ${activity.window.decorView.width}x${activity.window.decorView.height}: $steps")
        assertTrue("$steps", surface.width == activity.window.decorView.width && surface.height in surface.width * 816 / 1920 - 2..surface.width * 816 / 1920 + 2)
    }

    @Test fun nothingOpaqueLiesOverThePicture() {
        setScreen()
        val models = FakeViewModels()
        val red = object : VideoArea {
            @Composable override fun Show(modifier: Modifier) = Box(modifier.background(Color.Red)) {}
        }
        val activity = Robolectric.buildActivity(ComponentActivity::class.java).setup().get()
        val playing = TitleState.Playing(ExampleStates.playedMovie, waiting = false)
        for (controls in listOf(true, false)) {
            models.moviePlayerModel.state.value = ExampleStates.moviePlayer(playing, controlsVisible = controls)
            activity.setContent {
                CompositionLocalProvider(LocalVideoArea provides red) {
                    Box(Modifier.fillMaxSize()) {
                        VideoLayer(VideoPlace.FULL)
                        MoviePlayerScreen(models.moviePlayerModel, models.features, {}, {})
                    }
                }
            }
            settle()
            val view = activity.window.decorView
            val shot = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) }
            val points = (0 until 400).map { shot.getPixel(view.width * (it % 20) / 20, view.height * (35 + it / 20 * 30 / 20) / 100) }
            val seen = points.count { android.graphics.Color.red(it) > 120 } * 100 / points.size
            println("COVER $dpi upright=$upright controls=$controls: $seen% of the picture seen")
            assertTrue("$seen%", seen > 70)
        }
    }

    companion object {
        @JvmStatic @ParameterizedRobolectricTestRunner.Parameters(name = "{0}dpi upright={1} afterChannel={2}")
        fun ways() = listOf(240, 320).flatMap { d -> listOf(true, false).flatMap { u -> listOf(true, false).map { arrayOf<Any>(d, u, it) } } }
    }
}
