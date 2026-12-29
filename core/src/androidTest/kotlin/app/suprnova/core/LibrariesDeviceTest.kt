package app.suprnova.core

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.hls.HlsMediaSource
import androidx.media3.session.MediaSession
import androidx.media3.ui.compose.PlayerSurface
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.work.WorkManager
import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import com.mikepenz.aboutlibraries.Libs
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

class ProbeViewModel : ViewModel() {
    val ready = MutableStateFlow(true)
}

/** Calls one function of each library that needs a device, so that a version conflict shows. */
@RunWith(AndroidJUnit4::class)
class LibrariesDeviceTest {
    @get:Rule
    val compose = createComposeRule()

    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun playerWithHlsOkHttpSessionAndSurface() {
        lateinit var player: ExoPlayer
        lateinit var session: MediaSession
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            player = ExoPlayer.Builder(context).build()
            val source = HlsMediaSource.Factory(OkHttpDataSource.Factory(OkHttpClient()))
                .createMediaSource(MediaItem.fromUri("http://localhost/none.m3u8"))
            player.setMediaSource(source)
            session = MediaSession.Builder(context, player).build()
        }
        compose.setContent { PlayerSurface(player, Modifier.size(64.dp)) }
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            session.release()
            player.release()
        }
    }

    @Test
    fun screensLibraries() {
        var ready = false
        compose.setContent {
            val navigation = rememberNavController()
            NavHost(navigation, startDestination = "start") {
                composable("start") {
                    val state by viewModel<ProbeViewModel>().ready.collectAsStateWithLifecycle()
                    ready = state
                    BackHandler {}
                    val loader = ImageLoader.Builder(context)
                        .components { add(OkHttpNetworkFetcherFactory()) }
                        .build()
                    AsyncImage(model = null, contentDescription = null, imageLoader = loader)
                }
            }
        }
        compose.waitForIdle()
        assertTrue(ready)
    }

    @Test
    fun workLifecycleAndLicenses() {
        // This process has no SuprnovaApp, so WorkManager is configured here.
        WorkManager.initialize(context, androidx.work.Configuration.Builder().build())
        WorkManager.getInstance(context).cancelAllWork().result.get()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { ProcessLifecycleOwner.get().lifecycle.currentState }
        assertTrue(Libs.Builder().withJson("""{"libraries":[],"licenses":{}}""").build().libraries.isEmpty())
    }
}
