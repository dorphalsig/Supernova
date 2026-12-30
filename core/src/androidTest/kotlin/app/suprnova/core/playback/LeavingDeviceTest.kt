package app.suprnova.core.playback

import android.app.ActivityManager
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.connections.RealConnections
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeLiveStore
import app.suprnova.core.parts.FakeServers
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeTitlePlayer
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
import app.suprnova.core.storage.Profile
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.StreamAddress
import app.suprnova.fakeprovider.FakeProvider
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.flowOf
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Tells [leaving] what the table of behavior.md, Leaving, says for the tablet. It has no floating window. */
class LeavingActivity : ComponentActivity() {
    override fun onUserLeaveHint() {
        events += "onUserLeaveHint"
        leaving?.leave(pipAllowed = true)
    }

    override fun onStop() {
        super.onStop()
        events += "onStop"
        leaving?.hidden()
        leaving?.windowClosed()
    }

    companion object {
        var leaving: Leaving? = null
        val events = CopyOnWriteArrayList<String>()
    }
}

/** The other half of a split screen. */
class NeighborActivity : ComponentActivity()

/** Does Android let the radio go on without the app on the screen, and a video in split screen? With the real player. */
@RunWith(AndroidJUnit4::class)
class LeavingDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val provider = FakeProvider()
    private val holder = PlayerHolder()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val screen = ActivityScenario.launch(LeavingActivity::class.java)
    private lateinit var tuner: Tuner

    @After fun end() {
        Log.i("TestResult", "activity: ${LeavingActivity.events}, provider: ${provider.state()}")
        shell("input keyevent KEYCODE_WAKEUP")
        shell("wm dismiss-keyguard")
        LeavingActivity.leaving = null
        LeavingActivity.events.clear()
        onMain {
            tuner.stop()
            holder.player?.release()
            scope.cancel()
        }
        screen.close()
        provider.close()
    }

    @Test fun radioGoesOnWithTheScreenOffUntilStopIsPressed() {
        play(RADIO, isRadio = true)
        waitFor("the media service in the foreground") { serviceInForeground() == true }

        shell("input keyevent KEYCODE_SLEEP")
        waitFor("the end of the activity's time on the screen") { "onStop" in LeavingActivity.events }
        val before = position()
        SystemClock.sleep(20_000)

        assertTrue("state: ${tuner.state.value}", tuner.state.value is PlayerState.Playing)
        assertTrue("The sound stands still", position() - before > 10_000)
        assertEquals(true, serviceInForeground())
        assertTrue(provider.state(), "streaming: 1" in provider.state())

        val notification = checkNotNull(notification()) { "Android shows no notification" }
        Log.i("TestResult", "notification: ${notification.actions.map { it.title }}")
        notification.actions.single { it.title == context.getString(R.string.player_stop) }.actionIntent.send()

        waitFor("the closed connection") { tuner.state.value == PlayerState.Idle && "streaming: 0" in provider.state() }
        waitFor("the end of the service and its notification") { serviceInForeground() == null && notification() == null }
    }

    // Older versions split the screen only from the recent apps.
    @SdkSuppress(minSdkVersion = 32)
    @Test fun aVideoGoesOnInSplitScreen() {
        play(VIDEO, isRadio = false)

        screen.onActivity {
            val beside = Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT or Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK
            it.startActivity(Intent(it, NeighborActivity::class.java).addFlags(beside))
        }
        waitFor("the split screen") { onActivity { it.isInMultiWindowMode } }
        val before = position()
        SystemClock.sleep(10_000)

        assertTrue("The screen is not split any more", onActivity { it.isInMultiWindowMode })
        assertTrue("state: ${tuner.state.value}", tuner.state.value is PlayerState.Playing)
        assertTrue("The picture stands still", position() - before > 5_000)
    }

    private fun play(channel: Long, isRadio: Boolean) {
        onMain {
            tuner = tuner(channel, isRadio)
            LeavingActivity.leaving = RealLeaving(
                context, tuner, FakeTitlePlayer(), holder, FakeGate(), FakeUserStore(answers("profile" to flowOf(owner))), FakeSettings(answers("get" to "1")),
                FakeDeviceFacts(answers("type" to DeviceType.TABLET)), ProcessLifecycleOwner.get().lifecycle.currentStateFlow, scope,
            )
        }
        screen.onActivity { it.setContent { RealVideoArea(holder).Show(Modifier.fillMaxSize()) } }
        onMain { tuner.tune(Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null), TitleId(channel), LIST) }
        waitFor("channel $channel") { tuner.state.value is PlayerState.Playing }
    }

    /** null: the service does not run. */
    @Suppress("DEPRECATION") // It still names the services of the app itself.
    private fun serviceInForeground(): Boolean? = context.getSystemService(ActivityManager::class.java).getRunningServices(100)
        .firstOrNull { it.service.className == RadioService::class.java.name }?.foreground

    private fun notification(): Notification? =
        context.getSystemService(NotificationManager::class.java).activeNotifications.firstOrNull()?.notification

    private fun position(): Long = onMain { holder.player!!.currentPosition }

    private fun waitFor(what: String, isThere: () -> Boolean) {
        // A slow emulator needs its time for the first picture.
        val end = SystemClock.uptimeMillis() + 60_000
        while (!isThere()) {
            if (SystemClock.uptimeMillis() > end) {
                throw AssertionError("Waited in vain for $what. ${tuner.state.value::class.simpleName}, ${LeavingActivity.events}, ${provider.state()}")
            }
            SystemClock.sleep(100)
        }
    }

    private fun shell(command: String) =
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command)).use { it.readBytes() }

    private fun <T> onMain(work: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(work) }
        return checkNotNull(result).getOrThrow()
    }

    private fun <T> onActivity(work: (LeavingActivity) -> T): T {
        var result: Result<T>? = null
        screen.onActivity { result = runCatching { work(it) } }
        return checkNotNull(result).getOrThrow()
    }

    /** The real tuner and player on the fake provider, with fakes for what comes from the stores. */
    private fun tuner(channel: Long, isRadio: Boolean): Tuner {
        val account = AccountId(1)
        val server = ServerAddress(ServerNumber(1), provider.address)
        val listing = PlayableListing(ListingId(channel), channel, Quality.NONE, "")
        val card = ChannelCard(TitleId(channel), null, "Sample", LogoSource(account, null, null, ""), Quality.NONE, "", false, false, null, listOf(listing))
        val address = "${provider.address}/live/${FakeProvider.USER}/${FakeProvider.PASSWORD}/$channel.ts".toHttpUrl()
        val client = OkHttpClient()
        val users = FakeUserStore(answers("watched" to Written.Ok(Unit), "profile" to flowOf(profileWithLanguages())))
        return RealTuner(
            FakeLiveStore(answers("channelToPlay" to PlayableChannel(card, account, StreamFormat.TS, null, lockedNow = false, isRadio))),
            users, FakeSettings(), holder,
            PlaybackParts(
                FakeAccountStore(answers("account" to flowOf(Account(account, "", 0, AccountStatus.ACTIVE, null, 1, true, true, true, null, listOf(server))))),
                RealConnections(), FakeServers(answers("ready" to Ready.Go(server))),
                FakeXcApi(answers("liveAddress" to StreamAddress(address, false))), FakeDeviceFacts(), { client },
                StreamPlayer(context, holder), { System.currentTimeMillis() / 1000 },
            ),
            Tracks(context, users), ProgramLock(), { decodableQualities() }, scope,
        )
    }

    private fun answers(vararg values: Pair<String, Any?>) = Calls().apply { values.forEach { (name, value) -> set(name, value) } }

    private companion object {
        /** Channels of the fake provider. */
        const val VIDEO = 1L
        const val RADIO = 40L
        val LIST = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)
        val owner = Profile(ProfileId(1), ProfileType.OWNER, "", 0, false, null, null, null, null, null, null, emptyList())
    }
}
