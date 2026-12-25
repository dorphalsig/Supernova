package app.suprnova.core.playback

import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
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
import kotlinx.coroutines.withTimeout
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

    @After fun close() {
        val player = holder.player
        screen.close()
        InstrumentationRegistry.getInstrumentation().runOnMainSync { player?.release() }
        provider.close()
    }

    @Test fun aTsChannelPlays() = play(StreamFormat.TS)

    @Test fun anHlsChannelPlays() = play(StreamFormat.HLS)

    private fun play(format: StreamFormat) {
        val tuner = tuner(format)
        val list = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)
        screen.onActivity { activity ->
            activity.setContent { RealVideoArea(holder).Show(Modifier.size(320.dp, 180.dp)) }
            tuner.tune(Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null), TitleId(1), list)
        }
        // An emulator without hardware support decodes slowly. A channel that fails says so earlier.
        val end = runBlocking { withTimeout(60.seconds) { tuner.state.first { it is PlayerState.Playing || it is PlayerState.Stopped } } }
        assertTrue("$end", end is PlayerState.Playing)
        assertTrue(tuner.stream.value!!.hasVideo)
        screen.onActivity { tuner.stop() }
    }

    private fun tuner(format: StreamFormat): RealTuner {
        val context = ApplicationProvider.getApplicationContext<Context>()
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
        return RealTuner(
            FakeLiveStore(answers("channelToPlay" to PlayableChannel(card, account, format, null, lockedNow = false, isRadio = false))),
            FakeUserStore(answers("watched" to Written.Ok(Unit))), FakeSettings(), holder,
            PlaybackParts(
                FakeAccountStore(answers("account" to flowOf(Account(account, "", 0, AccountStatus.ACTIVE, null, 1, true, true, true, null, listOf(server))))),
                FakeConnections(answers("openForPlayback" to FakePermit(permit))), FakeServers(answers("ready" to Ready.Go(server))),
                FakeXcApi(answers("liveAddress" to StreamAddress(address, format == StreamFormat.HLS))), FakeDeviceFacts(), { client },
                StreamPlayer(context, holder), { System.currentTimeMillis() / 1000 },
            ),
            Tracks(), ProgramLock(), { decodableQualities() }, main,
        )
    }
}
