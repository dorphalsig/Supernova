package app.suprnova.core.playback

import android.media.AudioManager
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.TitleId
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlinx.coroutines.CompletableDeferred
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Shadows.shadowOf

/** Does each command do what the user means, and does the app never use more than one connection? */
@RunWith(AndroidJUnit4::class)
class ChannelChangeTest {
    private val lock = object : ProgramLock() {
        var change = CompletableDeferred<Unit>()
        override suspend fun waitForChange(channel: PlayableChannel) {
            change.await()
            change = CompletableDeferred()
        }
    }
    private val rig = TunerRig(programLock = lock)

    @After fun close() = rig.close()

    private fun ended() = rig.connections.calls.names().count { it == "playbackEnded" }
    private fun opened() = rig.connections.calls.names().count { it == "openForPlayback" }

    @Test fun aHundredFastChangesEndOnTheLastChannelWithOneConnection() {
        repeat(100) {
            rig.tuner.step(up = true)
            if (it == 0) rig.tune(1)
            rig.letRun(20)
        }
        // The first step came before any channel and did nothing: 99 steps from channel 1 in a list of 5.
        rig.untilPlaying(5)
        assertEquals(1, rig.connections.openSockets.get())
        assertEquals(1, rig.connections.mostOpenSockets.get())
        assertEquals(0, ended())
        assertEquals(1, opened())
    }

    @Test fun stepsAtTheSameMomentAllCount() {
        rig.tune(1)
        rig.untilPlaying(1)
        repeat(3) { rig.tuner.step(up = true) }
        rig.untilPlaying(4)
        rig.tuner.step(up = false)
        rig.untilPlaying(3)
        assertEquals(0, ended())
    }

    @Test fun aChangeWhileAChannelPlaysNeverPassesThroughIdle() {
        rig.tune(1)
        rig.untilPlaying(1)
        rig.states.clear()
        rig.tune(2)
        rig.untilPlaying(2)
        assertEquals(listOf(PlayerState.Loading::class, PlayerState.Playing::class), rig.states.map { it::class })
        assertEquals(1, rig.connections.mostOpenSockets.get())
    }

    @Test fun aChannelThatIsGoneLeavesTheCurrentOneAlone() {
        rig.tune(1)
        rig.untilPlaying(1)
        rig.tune(99)
        rig.letRun(500)
        assertEquals(1L, (rig.tuner.state.value as PlayerState.Playing).channel.card.title.value)
        rig.tuner.step(up = true)
        rig.untilPlaying(2)
    }

    @Test fun aChannelThatIsGoneIsNamedIfNothingPlays() {
        rig.tune(99)
        assertEquals(PlayerState.Stopped(null, StopCause.ChannelGone, null), rig.untilStopped())
        assertEquals(0, opened())
    }

    @Test fun aListWithOneChannelHasNoStep() {
        rig.channels.keys.retainAll(setOf(1L))
        rig.tune(1)
        rig.untilPlaying(1)
        rig.states.clear()
        rig.tuner.step(up = true)
        rig.letRun(500)
        assertEquals(emptyList<PlayerState>(), rig.states)
    }

    @Test fun stopEndsEverythingAtOnce() {
        rig.tune(1)
        rig.untilPlaying(1)
        assertTrue(rig.holder.keepScreenOn)
        rig.tuner.stop()
        assertEquals(PlayerState.Idle, rig.tuner.state.value)
        assertNull(rig.tuner.list.value)
        assertNull(rig.tuner.stream.value)
        assertFalse(rig.holder.keepScreenOn)
        assertEquals(0, rig.connections.openSockets.get())
        assertEquals(1, ended())
        rig.tuner.step(up = true)
        rig.tuner.retry()
        rig.letRun(500)
        assertEquals(PlayerState.Idle, rig.tuner.state.value)
    }

    @Test fun stopReplacesAChannelThatIsStillLoading() {
        rig.provider.fail(Fault.Silence, Endpoint.STREAM)
        rig.tune(1)
        rig.until("the stream was asked for") { rig.tries(1) == 1 }
        rig.tuner.stop()
        rig.letRun(3_000)
        assertEquals(PlayerState.Idle, rig.tuner.state.value)
        assertEquals(1, rig.tries(1))
    }

    @Test fun stopTryingEndsALoadingChannelAndRetryStartsItAgain() {
        rig.provider.fail(Fault.Silence, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.until("the stream was asked for") { rig.tries(1) == 1 }
        rig.tuner.stopTrying()
        assertEquals(StopCause.UserStopped, (rig.tuner.state.value as PlayerState.Stopped).cause)
        assertEquals(1, ended())
        rig.tuner.retry()
        rig.untilPlaying(1)
        assertEquals("a new permit", 2, opened())
        rig.tuner.stopTrying()
        assertTrue("a playing channel goes on", rig.tuner.state.value is PlayerState.Playing)
    }

    @Test fun anotherListIsUsedUntilStop() {
        val other = LIST.copy(onlyWithGuide = true)
        rig.tuner.useList(other)
        assertNull(rig.tuner.list.value)
        rig.tune(1)
        rig.untilPlaying(1)
        rig.tuner.useList(other)
        assertEquals(other, rig.tuner.list.value)
        rig.tuner.step(up = true)
        rig.untilPlaying(2)
        assertEquals(other, rig.tuner.list.value)
    }

    @Test fun aListThatChangesWhileTheChannelIsReadIsUsed() {
        val other = LIST.copy(onlyWithGuide = true)
        rig.whileReading = { rig.tuner.useList(other) }
        rig.tune(1)
        rig.untilPlaying(1)
        assertEquals(other, rig.tuner.list.value)
    }

    @Test fun aLockedChannelOpensNoConnection() {
        rig.channels[2] = TunerRig.channel(2, locked = true)
        rig.tune(1)
        rig.untilPlaying(1)
        rig.tune(2)
        rig.until("it is locked") { rig.tuner.state.value is PlayerState.Locked }
        assertEquals(1, ended())
        assertEquals(0, rig.connections.openSockets.get())
        assertFalse(rig.holder.keepScreenOn)
    }

    @Test fun aLockedProgramStopsThePictureAndItsEndBringsItBack() {
        rig.tune(1)
        rig.untilPlaying(1)
        rig.channels[1] = TunerRig.channel(1, locked = true)
        lock.change.complete(Unit)
        rig.until("it is locked") { rig.tuner.state.value is PlayerState.Locked }
        rig.channels[1] = TunerRig.channel(1)
        lock.change.complete(Unit)
        rig.untilPlaying(1)
        lock.change.complete(Unit)
        rig.letRun(500)
        assertEquals("nothing changed, so it goes on", 2, rig.tries(1))
    }

    // Pauses of the player

    @Test fun losingTheSoundForGoodStopsTheChannel() {
        rig.tune(1)
        rig.untilPlaying(1)
        changeFocus(AudioManager.AUDIOFOCUS_LOSS)
        assertEquals(StopCause.UserStopped, rig.untilStopped().cause)
        assertEquals(1, ended())
        assertFalse(rig.holder.keepScreenOn)
        rig.tuner.retry()
        rig.untilPlaying(1)
    }

    @Test fun losingTheSoundForAMomentChangesNothing() {
        rig.tune(1)
        rig.untilPlaying(1)
        changeFocus(AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
        rig.until("the player is silent") { !rig.holder.player!!.isPlaying }
        changeFocus(AudioManager.AUDIOFOCUS_GAIN)
        rig.until("the player goes on") { rig.holder.player!!.isPlaying }
        assertTrue(rig.tuner.state.value is PlayerState.Playing)
        assertEquals(1, rig.tries(1))
    }

    private fun changeFocus(change: Int) {
        val request = shadowOf(rig.context.getSystemService(AudioManager::class.java)).lastAudioFocusRequest
        request.listener.onAudioFocusChange(change)
    }
}
