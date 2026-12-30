package app.suprnova.core.playback

import android.content.Context
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeLiveStore
import app.suprnova.core.parts.FakePermit
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.parts.profileWithLanguages
import app.suprnova.core.parts.FakeXcApi
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.StreamAddress
import app.suprnova.fakeprovider.FakeProvider
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Do the decoders of a device show the picture of a channel, for both formats? */
@RunWith(AndroidJUnit4::class)
class PlaybackDeviceTest {
    // Not createComposeRule: at its end it uses the player on the thread of the test. The player refuses that, and the
    // error hides the result of the test.
    private val screen = ActivityScenario.launch(ComponentActivity::class.java)
    private val provider = FakeProvider()
    private val holder = PlayerHolder()
    private val main = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    /** What the player reported, in order. Only on main. */
    private val events = mutableListOf<String>()
    private val recorder = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = record("state ${stateNames[playbackState]}")
        override fun onRenderedFirstFrame() = record(FIRST_FRAME)
        override fun onPlayerError(error: PlaybackException) =
            record("error ${error.errorCodeName}, causes ${generateSequence(error.cause) { it.cause }.joinToString()}")
    }

    private fun record(event: String) {
        events += event
    }

    @After fun close() {
        val player = holder.player
        screen.close()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { player?.release() }
        provider.close()
    }

    @Test fun aTsChannelPlays() = play(StreamFormat.TS)

    @Test fun anHlsChannelPlays() = play(StreamFormat.HLS)

    private fun play(format: StreamFormat) {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val streams = StreamPlayer(context, holder)
        val tuner = tuner(format, streams)
        val list = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)
        screen.onActivity { activity ->
            streams.player.addListener(recorder)
            activity.setContent { RealVideoArea(holder).Show(Modifier.size(320.dp, 180.dp)) }
            tuner.tune(Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null), TitleId(1), list)
        }
        // An emulator without hardware support decodes slowly. A channel that fails says so earlier.
        runBlocking { withTimeoutOrNull(60.seconds) { tuner.state.first { it is PlayerState.Playing || it is PlayerState.Stopped } } }
        var played = false
        var result = ""
        // On main, so that the player has told both the tuner and this test.
        screen.onActivity {
            val state = tuner.state.value
            played = state is PlayerState.Playing && FIRST_FRAME in events
            result = "$format: ${state::class.simpleName}${(state as? PlayerState.Stopped)?.let { " ${it.cause}" }.orEmpty()}, player: $events"
            // Before the cleanup, so that no fault there can hide it. scripts/device-test.sh prints this tag.
            Log.i("TestResult", result)
            tuner.stop()
        }
        assertTrue(result, played)
    }

    private fun tuner(format: StreamFormat, streams: StreamPlayer): RealTuner {
        val account = AccountId(1)
        val server = ServerAddress(ServerNumber(1), provider.address)
        val listing = PlayableListing(ListingId(1), 1, Quality.NONE, "")
        val card = ChannelCard(TitleId(1), null, "", LogoSource(account, null, null, ""), Quality.NONE, "", false, false, null, listOf(listing))
        val ending = if (format == StreamFormat.HLS) "m3u8" else "ts"
        val address = "${provider.address}/live/${FakeProvider.USER}/${FakeProvider.PASSWORD}/1.$ending".toHttpUrl()
        val client = OkHttpClient()
        val permit = Calls().apply {
            set("isOpen", true)
            set("requests", client)
        }
        fun answers(vararg values: Pair<String, Any?>) = Calls().apply { values.forEach { (name, value) -> set(name, value) } }
        val users = FakeUserStore(answers("watched" to Written.Ok(Unit), "profile" to flowOf(profileWithLanguages())))
        return RealTuner(
            FakeLiveStore(answers("channelToPlay" to PlayableChannel(card, account, format, null, lockedNow = false, isRadio = false))),
            users, FakeSettings(), holder,
            PlaybackParts(
                FakeAccountStore(answers("account" to flowOf(Account(account, "", 0, AccountStatus.ACTIVE, null, 1, true, true, true, null, listOf(server))))),
                FakeConnections(answers("openForPlayback" to FakePermit(permit))), FakeServers(answers("ready" to Ready.Go(server))),
                FakeXcApi(answers("liveAddress" to StreamAddress(address, format == StreamFormat.HLS))), FakeDeviceFacts(), { client },
                streams, { System.currentTimeMillis() / 1000 },
            ),
            Tracks(ApplicationProvider.getApplicationContext(), users), ProgramLock(), { decodableQualities() }, main,
        )
    }

    private companion object {
        const val FIRST_FRAME = "first picture"
        val stateNames = mapOf(
            Player.STATE_IDLE to "idle", Player.STATE_BUFFERING to "buffering", Player.STATE_READY to "ready", Player.STATE_ENDED to "ended",
        )
    }
}
