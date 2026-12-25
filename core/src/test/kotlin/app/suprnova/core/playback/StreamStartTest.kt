package app.suprnova.core.playback

import androidx.media3.common.C
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Quality
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.Tunables
import app.suprnova.core.xc.LoginCheck
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does a channel play, and does each row of the two tables "When a stream does not start" end as it says? */
@RunWith(AndroidJUnit4::class)
class StreamStartTest {
    private lateinit var rig: TunerRig
    private val allTries = 1 + Tunables.START_RETRY_WAITS.size

    private fun start(addresses: (app.suprnova.fakeprovider.FakeProvider) -> List<String> = { listOf(it.address) }) =
        TunerRig(addresses).also { rig = it }

    @After fun close() = rig.close()

    private fun failStream(fault: Fault, channel: Long? = null, times: Int? = null) =
        rig.provider.fail(fault, Endpoint.STREAM, id = channel?.toString(), times = times)

    private fun stopCause(): StopCause {
        rig.tune(1)
        val stopped = rig.untilStopped()
        assertFalse("Stopped closes the permit", rig.connections.permit!!.isOpen)
        assertEquals(1, rig.connections.calls.names().count { it == "playbackEnded" })
        return stopped.cause
    }

    private fun loginChecks() = rig.servers.calls.names().count { it == "check" }

    // Playing

    @Test fun aTsChannelPlaysAndIsSavedAsWatched() {
        start().tune(1)
        val playing = rig.untilPlaying(1)
        assertEquals(1L, playing.listing.listing.value)
        assertEquals(listOf("watched"), rig.users.names())
        assertTrue(rig.tuner.stream.value!!.hasVideo)
        assertEquals(LIST, rig.tuner.list.value)
        assertEquals(listOf(PlayerState.Idle::class, PlayerState.Loading::class, PlayerState.Playing::class), rig.states.map { it::class })
        assertEquals(1, rig.tries(1))
    }

    @Test fun anHlsChannelPlays() {
        start().channels[1] = TunerRig.channel(1, format = StreamFormat.HLS)
        rig.tune(1)
        rig.untilPlaying(1)
        assertTrue(rig.provider.requests.any { it.startsWith("hls/1/") })
    }

    @Test fun aRadioChannelPlaysAtItsFirstSound() {
        start().channels[40] = TunerRig.channel(40, radio = true)
        rig.tune(40)
        rig.untilPlaying(40)
        assertFalse(rig.tuner.stream.value!!.hasVideo)
        assertFalse("radio lets the screen go off", rig.holder.keepScreenOn)
    }

    @Test fun aStreamOnAnotherHostPlays() {
        start()
        failStream(Fault.Redirect())
        rig.tune(1)
        rig.untilPlaying(1)
    }

    // First table

    @Test fun aRefusedStreamGetsThreeRetriesAndThenTheLoginCheck() {
        start()
        failStream(Fault.Status(404))
        assertEquals(StopCause.ChannelNotResponding, stopCause())
        assertEquals(allTries, rig.tries(1))
        assertEquals(1, loginChecks())
    }

    @Test fun aStreamThatIsRefusedOncePlays() {
        start()
        failStream(Fault.Status(403), times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        assertEquals(0, loginChecks())
    }

    @Test fun aSilentStreamGetsOneMoreTry() {
        start()
        failStream(Fault.Silence)
        assertEquals(StopCause.ChannelNotResponding, stopCause())
        assertEquals(2, rig.tries(1))
    }

    @Test fun dataWithoutAPictureGetsOneMoreTry() {
        // The provider still counts the stream that was just closed. It must not be named as the cause.
        start().renderers.noPicture = true
        assertEquals(StopCause.ChannelNotResponding, stopCause())
        assertEquals(2, rig.tries(1))
    }

    @Test fun aWebPageInPlaceOfAStreamCountsAsAFailedTry() {
        start()
        failStream(Fault.Html, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        assertEquals(2, rig.tries(1))
    }

    @Test fun aServerErrorRunsTheLoginCheckBeforeEachRetry() {
        start()
        failStream(Fault.Status(511))
        assertEquals(StopCause.ChannelNotResponding, stopCause())
        assertEquals(allTries, rig.tries(1))
        assertEquals(allTries, loginChecks())
        assertEquals(listOf(ACCOUNT, ServerNumber(1), true), rig.servers.calls.made.first { it.first == "noAnswer" }.second)
    }

    @Test fun anAddressWithoutAConnectionGivesWayToTheNextOne() {
        start { listOf(it.refusedAddress, it.address) }.tune(1)
        rig.untilPlaying(1)
        assertEquals(listOf(ACCOUNT, ServerNumber(1), false), rig.servers.calls.made.first { it.first == "noAnswer" }.second)
        assertEquals(1, rig.tries(1))
    }

    @Test fun aNameThatNobodyKnowsIsNoConnection() {
        start { listOf(it.unknownNameAddress, it.address) }.tune(1)
        rig.untilPlaying(1)
        assertEquals(1, rig.tries(1))
    }

    @Test fun aRefusedHostGetsNoRetry() {
        start().refuseRedirects = true
        failStream(Fault.Redirect())
        assertEquals(StopCause.ChannelNotResponding, stopCause())
        assertEquals("the request and its redirect", 2, rig.tries(1))
        assertEquals(0, loginChecks())
    }

    @Test fun eachListingGetsAllItsTriesFromTheBestToTheWorst() {
        start().channels[1] = TunerRig.channel(1, 2L to Quality.SD, 3L to Quality.FHD, 4L to Quality.HD)
        failStream(Fault.Status(404))
        val shown = mutableListOf<Long>()
        rig.tune(1)
        rig.until("the channel stops") {
            rig.tuner.stream.value?.current?.value?.let { if (shown.lastOrNull() != it) shown += it }
            rig.tuner.state.value is PlayerState.Stopped
        }
        assertEquals(listOf(3L, 4L, 2L), shown)
        for (listing in 2L..4L) assertEquals(allTries, rig.tries(listing))
        assertEquals(1, loginChecks())
        assertEquals(3L, (rig.tuner.state.value as PlayerState.Stopped).otherListing!!.listing.value)
    }

    @Test fun theNextListingPlaysIfTheBestOneFails() {
        start().channels[1] = TunerRig.channel(1, 2L to Quality.HD, 3L to Quality.FHD)
        failStream(Fault.Status(404), channel = 3)
        rig.tune(1)
        assertEquals(2L, rig.untilPlaying(1).listing.listing.value)
    }

    @Test fun theChosenListingIsTriedFirst() {
        start().channels[1] = TunerRig.channel(1, 2L to Quality.SD, 3L to Quality.FHD)
        rig.tune(1, listing = 2)
        assertEquals(2L, rig.untilPlaying(1).listing.listing.value)
    }

    // Second table

    @Test fun allConnectionsInUse() {
        start().provider.otherDevices = 1
        assertEquals(StopCause.AllConnectionsInUse(1), stopCause())
    }

    @Test fun aRefusedLogin() {
        start().provider.login("auth", 0)
        failStream(Fault.Status(401))
        assertEquals(StopCause.LoginRefused, stopCause())
    }

    @Test fun anExpiredAccount() {
        start().provider.login("status", "Expired")
        rig.provider.login("exp_date", "1000")
        failStream(Fault.Status(403))
        assertEquals(StopCause.AccountExpired(1000), stopCause())
    }

    @Test fun aProviderThatNobodyReaches() {
        start { listOf(it.refusedAddress) }
        assertEquals(StopCause.ProviderUnreachable, stopCause())
    }

    @Test fun aDeviceWithoutANetwork() {
        start { listOf(it.refusedAddress) }.device.set("hasNetwork", false)
        assertEquals(StopCause.NoNetwork, stopCause())
    }

    @Test fun tooManyRequests() {
        start().provider.fail(Fault.Status(429), Endpoint.STREAM, Endpoint.LOGIN)
        assertEquals(StopCause.ChannelNotResponding, stopCause())
    }

    @Test fun aPermitThatWasTakenBack() {
        start().servers.forced = LoginCheck.NotNow
        failStream(Fault.Status(404))
        assertEquals(StopCause.ChannelNotResponding, stopCause())
    }

    @Test fun aLoginThatCannotBeRead() {
        start().loginUnreadable = true
        assertEquals(StopCause.LoginUnreadable, stopCause())
        assertEquals(0, rig.tries(1))
        rig.loginUnreadable = false
        rig.servers.forced = LoginCheck.LoginUnreadable
        failStream(Fault.Status(404))
        rig.tuner.retry()
        rig.until("it stops again") { rig.states.count { it is PlayerState.Stopped } == 2 }
        assertEquals(StopCause.LoginUnreadable, rig.untilStopped().cause)
    }

    // Formats

    @Test fun aFormatThatTheDeviceCannotDecodeGetsNoRetryAndNoLoginCheck() {
        start().renderers.notSupported = TunerRig.VIDEO_AND_AUDIO
        assertEquals(StopCause.FormatNotSupported, stopCause())
        assertEquals(1, rig.tries(1))
        assertEquals(0, loginChecks())
    }

    @Test fun aDecoderThatFailsIsTriedAgainAndNamedAsTheCause() {
        start().renderers.broken = true
        assertEquals(StopCause.FormatNotSupported, stopCause())
        assertEquals(allTries, rig.tries(1))
    }

    @Test fun thePictureGoesOnWithoutASupportedSound() {
        start().renderers.notSupported = setOf(C.TRACK_TYPE_AUDIO)
        rig.tune(1)
        rig.untilPlaying(1)
    }

    @Test fun aListingWithoutASupportedPictureGivesWayToTheNextOne() {
        start().renderers.notSupported = setOf(C.TRACK_TYPE_VIDEO)
        rig.channels[1] = TunerRig.channel(1, 2L to Quality.HD, 3L to Quality.FHD)
        rig.tune(1)
        assertEquals("the last one plays with its sound alone", 2L, rig.untilPlaying(1).listing.listing.value)
        assertEquals(1, rig.tries(3))
    }

    @Test fun theOnlyListingHasNoOtherOne() {
        start()
        failStream(Fault.Silence)
        rig.tune(1)
        assertNull(rig.untilStopped().otherListing)
    }
}
