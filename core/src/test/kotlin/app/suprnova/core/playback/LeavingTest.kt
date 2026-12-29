package app.suprnova.core.playback

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.os.Looper
import androidx.lifecycle.Lifecycle
import androidx.media3.common.Player
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.DeviceType
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeTitlePlayer
import app.suprnova.core.parts.FakeTuner
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.storage.Profile
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController

/** Does the right thing stop or go on when the user leaves, and does the media service live as long as the radio? */
@RunWith(AndroidJUnit4::class)
class LeavingTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    private val stream = MutableStateFlow<StreamFacts?>(null)
    private val tuner = Calls().apply {
        set("state", state)
        set("stream", stream)
    }
    private val movies = Calls()
    private val gate = Calls()
    private val users = Calls().apply { set("profile", flowOf(profile(ProfileType.OWNER))) }
    private val settings = Calls().apply { set("get", "1") }
    private val device = Calls().apply { set("type", DeviceType.TABLET) }
    private val visible = MutableStateFlow(Lifecycle.State.RESUMED)
    private val player = FakePlayer()
    private val holder = PlayerHolder().apply { player = this@LeavingTest.player }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var service: ServiceController<RadioService>? = null

    @After fun end() {
        service?.destroy()
        state.value = PlayerState.Idle
        idle()
        scope.cancel()
    }

    private fun leaving(context: Context = app): Leaving = RealLeaving(
        context, FakeTuner(tuner), FakeTitlePlayer(movies), holder, FakeGate(gate), FakeUserStore(users), FakeSettings(settings), FakeDeviceFacts(device), visible, scope,
    )

    private fun idle() = shadowOf(Looper.getMainLooper()).idle()

    private fun stops() = tuner.names().count { it == "stop" }

    private fun plays(title: Long = 1, radio: Boolean = true, hasVideo: Boolean = false) {
        val channel = TunerRig.channel(title, radio = radio)
        state.value = PlayerState.Loading(channel)
        stream.value = StreamFacts(emptyList(), emptyList(), channel.card.listings, ListingId(title), soundNotSupported = false, hasVideo)
        state.value = PlayerState.Playing(channel, channel.card.listings.first())
        idle()
    }

    private fun serviceStarted() = shadowOf(app).nextStartedService?.component?.className == RadioService::class.java.name

    private fun serviceStopped() = shadowOf(app).nextStoppedService?.component?.className == RadioService::class.java.name

    // Leaving

    @Test fun whileNothingPlaysTheAnswerIsStop() {
        val leaving = leaving()
        val channel = TunerRig.channel(1, radio = true)
        for (nothing in listOf(PlayerState.Idle, PlayerState.Stopped(channel, StopCause.UserStopped, null), PlayerState.Locked(channel))) {
            state.value = nothing
            idle()
            tuner.made.clear()

            assertEquals("$nothing", LeaveAction.STOP, leaving.leave(pipAllowed = true))
            assertEquals("A channel can still be on its way", 1, stops())
        }
    }

    @Test fun aVideoOnTheTabletGoesIntoTheWindowAndStopsWithIt() {
        val leaving = leaving()
        plays(radio = false, hasVideo = true)

        assertEquals(LeaveAction.FLOATING_WINDOW, leaving.leave(pipAllowed = true))
        assertEquals(0, stops())
        leaving.windowClosed()
        assertEquals(1, stops())
    }

    @Test fun aVideoWithoutAWindowStops() {
        val leaving = leaving()
        plays(radio = false, hasVideo = true)

        assertEquals(LeaveAction.STOP, leaving.leave(pipAllowed = false))
        assertEquals(1, stops())
    }

    @Test fun aVideoOnTheTvStops() {
        device.set("type", DeviceType.TV)
        val leaving = leaving()
        plays(radio = false, hasVideo = true)

        assertEquals(LeaveAction.STOP, leaving.leave(pipAllowed = true))
        assertEquals(1, stops())
    }

    @Test fun radioGoesOnAlsoWhenTheScreenGoesOff() {
        val leaving = leaving()
        plays()

        assertEquals(LeaveAction.KEEP_SOUND, leaving.leave(pipAllowed = true))
        leaving.hidden()
        leaving.windowClosed()
        visible.value = Lifecycle.State.CREATED
        idle()

        assertEquals(0, stops())
        assertEquals(listOf("hidden"), gate.names())
    }

    @Test fun whileARadioChannelLoadsItIsRadio() {
        val leaving = leaving()
        // The facts of the channel before it.
        plays(title = 1, radio = false, hasVideo = true)
        state.value = PlayerState.Loading(TunerRig.channel(2, radio = true))
        idle()

        assertEquals(LeaveAction.KEEP_SOUND, leaving.leave(pipAllowed = true))
    }

    @Test fun aRadioChannelWithAPictureIsAVideo() {
        val leaving = leaving()
        plays(radio = true, hasVideo = true)

        assertEquals(LeaveAction.STOP, leaving.leave(pipAllowed = false))
        assertFalse(serviceStarted())
    }

    @Test fun aRadioChannelThatShowsAPictureAfterTheUserLeftStops() {
        val leaving = leaving()
        state.value = PlayerState.Loading(TunerRig.channel(1, radio = true))
        idle()
        assertEquals(LeaveAction.KEEP_SOUND, leaving.leave(pipAllowed = false))
        visible.value = Lifecycle.State.CREATED
        idle()
        assertEquals(0, stops())

        plays(radio = true, hasVideo = true)

        assertTrue(stops() > 0)
    }

    @Test fun anAdultProfileLeavesNoSound() {
        users.set("profile", flowOf(profile(ProfileType.ADULT)))
        val leaving = leaving()
        plays()

        assertEquals(LeaveAction.STOP, leaving.leave(pipAllowed = true))
        assertEquals(1, stops())
    }

    @Test fun anUnknownProfileLeavesNoSound() {
        settings.set("get", null)
        val leaving = leaving()
        plays()

        assertEquals(LeaveAction.STOP, leaving.leave(pipAllowed = true))
    }

    @Test fun creatingItReadsNothing() {
        leaving()
        idle()

        assertEquals(emptyList<String>(), users.names() + settings.names() + device.names() + gate.names())
        assertFalse(serviceStarted())
    }

    // The media service

    @Test fun theServiceRunsAsSoonAsARadioChannelPlaysAndEndsWithIt() {
        leaving()
        val channel = TunerRig.channel(1, radio = true)
        state.value = PlayerState.Loading(channel)
        idle()
        assertFalse("Too early", serviceStarted())

        plays()
        assertTrue(serviceStarted())

        state.value = PlayerState.Reconnecting(channel, 1)
        idle()
        assertFalse("A short interruption is no end", serviceStopped())
        val shown = RadioService.radio!!
        assertEquals(Player.STATE_READY, shown.playbackState)

        state.value = PlayerState.Idle
        idle()
        assertTrue(serviceStopped())
        assertNull(RadioService.radio)
        player.idle = true
        player.refresh()
        idle()
        assertEquals("The player of the app is not followed any more", Player.STATE_READY, shown.playbackState)
    }

    @Test fun aVideoStartsNoServiceAndEndsTheOneOfTheRadio() {
        leaving()
        plays(title = 1, radio = false, hasVideo = true)
        assertFalse(serviceStarted())

        plays(title = 2)
        assertTrue(serviceStarted())
        plays(title = 3, radio = false, hasVideo = true)
        assertTrue(serviceStopped())
    }

    @Test fun ifAndroidRefusesTheServiceTheRadioStops() {
        leaving(object : ContextWrapper(app) {
            override fun startService(service: Intent?) = throw IllegalStateException("in the background")
        })
        plays()

        assertEquals(1, stops())
    }

    @Test fun theNotificationNamesTheChannelAndHoldsNoAddress() {
        leaving()
        plays()
        val shown = notification()

        assertEquals(name(1), shown.extras.getCharSequence(Notification.EXTRA_TITLE).toString())
        assertNull(RadioService.radio!!.currentMediaItem!!.localConfiguration)

        plays(title = 2)
        assertFalse("The same service shows the next radio channel", serviceStopped())
        idle()
        assertEquals(name(2), notification().extras.getCharSequence(Notification.EXTRA_TITLE).toString())
    }

    @Test fun stopInTheNotificationStopsTheChannel() = pressStops("Stop")

    @Test fun pauseInTheNotificationStopsTheChannel() = pressStops("Pause")

    /** With the real tuner and the real player, up to the socket. */
    @Test fun stopClosesTheConnectionToTheProvider() = TunerRig().use { rig ->
        rig.channels[RADIO] = TunerRig.channel(RADIO, radio = true)
        val leaving = RealLeaving(
            app, rig.tuner, rig.movies, rig.holder, FakeGate(gate), FakeUserStore(users), FakeSettings(settings), FakeDeviceFacts(device), visible, scope,
        )
        rig.tune(RADIO)
        rig.untilPlaying(RADIO)
        idle()
        assertTrue(serviceStarted())
        assertEquals(LeaveAction.KEEP_SOUND, leaving.leave(pipAllowed = false))
        assertEquals(1, rig.connections.openSockets)

        RadioService.radio!!.stop()

        assertEquals(PlayerState.Idle, rig.tuner.state.value)
        assertFalse(rig.connections.permit!!.isOpen)
        rig.until("the connection is closed") { rig.connections.openSockets == 0 }
        assertTrue(serviceStopped())
    }

    // A movie, with the real player

    private fun leaveWithAMovie(before: (TunerRig) -> Unit) = TunerRig().use { rig ->
        // Even where a channel would go on in the floating window.
        val leaving = RealLeaving(
            app, rig.tuner, rig.movies, rig.holder, FakeGate(gate), FakeUserStore(users), FakeSettings(settings), FakeDeviceFacts(device), visible, scope,
        )
        rig.movies.play(TunerRig.FILTER, MovieId(TunerRig.MOVIE), 0)
        before(rig)
        assertEquals(LeaveAction.STOP, leaving.leave(pipAllowed = true))
        assertEquals(TitleState.Idle, rig.movies.state.value)
        assertEquals(false, rig.connections.permit?.isOpen ?: false)
        rig.until("the connection is given back") { rig.connections.openSockets == 0 }
        val permit = rig.connections.permit
        // The provider can read a request that was sent just before the end a moment after it.
        rig.letRun(500)
        val requests = rig.provider.requests.size
        rig.letRun(2_000)
        assertEquals("nothing starts again", requests, rig.provider.requests.size)
        assertSame("nothing starts again", permit, rig.connections.permit)
        assertEquals(TitleState.Idle, rig.movies.state.value)
    }

    private fun untilTheMoviePlays(rig: TunerRig) = rig.until("the movie plays") { (rig.movies.state.value as? TitleState.Playing)?.waiting == false }

    @Test fun aPlayingMovieStops() = leaveWithAMovie(::untilTheMoviePlays)

    @Test fun aPausedMovieStops() = leaveWithAMovie { rig ->
        untilTheMoviePlays(rig)
        rig.movies.pause()
        rig.letRun(500)
        assertTrue(rig.movies.state.value is TitleState.Paused)
    }

    @Test fun aLoadingMovieStops() = leaveWithAMovie { rig -> assertTrue(rig.movies.state.value is TitleState.Loading) }

    @Test fun aMovieThatReconnectsStops() = leaveWithAMovie { rig ->
        untilTheMoviePlays(rig)
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        rig.movies.seekTo(400_000)
        rig.until("the movie reconnects") { rig.movies.state.value is TitleState.Reconnecting }
    }

    private fun pressStops(button: String) {
        leaving()
        plays()
        val action = notification().actions.single { it.title == button }

        val press = shadowOf(action.actionIntent).savedIntent
        service!!.withIntent(press).startCommand(0, 2)
        idle()

        assertEquals(1, stops())
        assertEquals("Only the tuner stops the player", 0, player.stops)
    }

    @Test fun whileThePlayerIsIdleBetweenTwoAttemptsTheRadioStillCounts() {
        leaving()
        plays()
        player.idle = true
        player.refresh()
        idle()

        assertEquals(Player.STATE_BUFFERING, RadioService.radio!!.playbackState)
        assertTrue(RadioService.radio!!.playWhenReady)
    }

    @Test fun aServiceWithoutARadioEndsItself() {
        service = Robolectric.buildService(RadioService::class.java).create().startCommand(0, 1)

        assertTrue(shadowOf(service!!.get()).isStoppedBySelf)
    }

    /** The notification of the service, which the test creates in place of Android. */
    private fun notification(): Notification {
        if (service == null) {
            service = Robolectric.buildService(RadioService::class.java, Intent(app, RadioService::class.java)).create().startCommand(0, 1)
        }
        idle()
        val all = shadowOf(app.getSystemService(NotificationManager::class.java)).allNotifications
        assertNotNull(shadowOf(service!!.get()).lastForegroundNotification)
        return all.single()
    }

    private fun name(title: Long) = TunerRig.channel(title).card.name

    private fun profile(type: ProfileType) = Profile(ProfileId(1), type, "", 0, false, null, null, null, null, null, null, emptyList())

    private companion object {
        const val RADIO = 40L // the radio channel of the fake provider
    }
}
