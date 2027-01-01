package app.suprnova.core.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Quality
import app.suprnova.core.common.StreamFormat
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** What happens when a catalog request takes the connection, and when a playing stream ends? */
@RunWith(AndroidJUnit4::class)
class BreakTest {
    private lateinit var rig: TunerRig

    @After fun close() = rig.close()

    private fun connectionCalls() = rig.connections.calls.names()

    // Refused stream while a catalog request runs

    @Test fun aStreamThatPlaysWithoutTheCatalogRequestSavesThatTheyCount() {
        rig = TunerRig()
        rig.connections.syncPermits = 1
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        assertEquals(listOf(ACCOUNT, true), rig.accounts.made.last { it.first == "saveCatalogCounts" }.second)
        assertEquals(
            listOf("setLimit", "openForPlayback", "pauseCatalog", "setLimit", "resumeCatalog"), connectionCalls(),
        )
        assertEquals(listOf(ACCOUNT, 1, true), rig.connections.calls.made[3].second)
    }

    @Test fun aStreamThatIsRefusedAnywayLeavesTheSettingOffAndKeepsItsRetries() {
        rig = TunerRig()
        rig.connections.syncPermits = 1
        rig.provider.fail(Fault.Status(511), Endpoint.STREAM)
        rig.tune(1)
        rig.untilStopped()
        assertTrue("saveCatalogCounts" !in rig.accounts.names())
        assertEquals("one try more than without the rule", 5, rig.tries(1))
        assertEquals(1, connectionCalls().count { it == "pauseCatalog" })
        assertEquals(1, connectionCalls().count { it == "resumeCatalog" })
        assertEquals("no login check for the first refusal", 4, rig.servers.calls.names().count { it == "noAnswer" })
    }

    @Test fun withoutACatalogRequestTheUsualRetriesFollow() {
        rig = TunerRig()
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        rig.tune(1)
        rig.untilStopped()
        assertEquals(4, rig.tries(1))
        assertEquals(connectionCalls().count { it == "pauseCatalog" }, connectionCalls().count { it == "resumeCatalog" })
    }

    @Test fun theRuleRestsWhileTheRequestsCountAlready() {
        rig = TunerRig()
        rig.catalogCounts(true)
        rig.connections.syncPermits = 1
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        rig.tune(1)
        rig.untilStopped()
        assertEquals(4, rig.tries(1))
        assertTrue("pauseCatalog" !in connectionCalls())
    }

    @Test fun aStreamThatBreaksOffDuringACatalogRequestComesBackWithoutIt() {
        rig = TunerRig()
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        rig.connections.syncPermits = 1
        rig.until("it plays again") { rig.states.count { it is PlayerState.Playing } == 2 }
        assertEquals(1, rig.states.filterIsInstance<PlayerState.Reconnecting>().single().attempt)
        assertTrue("saveCatalogCounts" in rig.accounts.names())
        assertEquals("watched is saved once", 1, rig.users.names().size)
        assertEquals("the permit stays", 0, connectionCalls().count { it == "playbackEnded" })
    }

    @Test fun aRefusedAttemptToReconnectPausesTheCatalogRequest() {
        rig = TunerRig()
        rig.provider.fail(Fault.Stall, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        // A list takes the free connection until it is paused.
        rig.connections.syncPermits = 1
        rig.connections.whenPaused = { rig.provider.reset() }
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        rig.until("it plays again") { rig.states.count { it is PlayerState.Playing } == 2 }
        assertEquals(1, attempts().last())
        assertTrue("saveCatalogCounts" in rig.accounts.names())
    }

    // A stream that ends while the user watches

    private fun attempts() = rig.states.filterIsInstance<PlayerState.Reconnecting>().map { it.attempt }

    private fun untilPlayingAgain() = rig.until("it plays again") {
        rig.tuner.state.value is PlayerState.Playing && rig.states.any { it is PlayerState.Reconnecting }
    }

    /** Channel 1 plays until its stream breaks off, and the network is away for this time from then on. */
    private fun loseTheNetworkFor(seconds: Int) {
        rig = TunerRig()
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        rig.offline = true
        rig.device.set("hasNetwork", false)
        rig.until("the buffer is empty") { rig.tuner.state.value is PlayerState.Reconnecting }
        rig.letRun(seconds * 1000L)
        rig.offline = false
        rig.device.set("hasNetwork", true)
    }

    @Test fun aBreakOfOneSecondHealsItself() {
        loseTheNetworkFor(seconds = 1)
        untilPlayingAgain()
        assertTrue("${attempts()}", attempts().last() <= 3)
        assertEquals("watched is saved once", 1, rig.users.names().size)
        assertEquals("the permit stays", 0, connectionCalls().count { it == "playbackEnded" })
    }

    @Test fun aBreakOfTenSecondsHealsItself() {
        loseTheNetworkFor(seconds = 10)
        untilPlayingAgain()
        assertTrue("${attempts()}", attempts().last() in 5..6)
    }

    @Test fun aBreakOfAMinuteEndsWithItsCauseAndRetryStartsTheChannel() {
        loseTheNetworkFor(seconds = 60)
        assertEquals(StopCause.NoNetwork, rig.untilStopped().cause)
        assertEquals((1..6).toList(), attempts().distinct())
        assertEquals("the permit is closed", 1, connectionCalls().count { it == "playbackEnded" })
        rig.tuner.retry()
        rig.untilPlaying(1)
    }

    /** Each request brings about 1.5 seconds before the decoder has its first picture. They play, and the attempts still end. */
    private fun playsWhatArrivedBeforeEachBreak(format: StreamFormat) {
        rig = TunerRig()
        rig.channels[1] = TunerRig.channel(1, format = format)
        rig.renderers.firstTakesMs = 450
        rig.resetAfter = 45_000
        rig.tune(1)
        rig.untilPlaying(1)
        // An HLS channel asks for its playlist more than once in each try.
        val counted = format == StreamFormat.TS
        if (counted) assertEquals("the first try plays", 1, rig.tries(1))
        assertEquals(StopCause.ChannelNotResponding, rig.untilStopped().cause)
        assertEquals((1..6).toList(), attempts().distinct())
        if (counted) assertEquals("the start and six attempts", 7, rig.tries(1))
        assertTrue("never two connections", rig.connections.mostOpenSockets <= 1)
    }

    @Test fun aTsChannelPlaysWhatArrivedBeforeEachBreak() = playsWhatArrivedBeforeEachBreak(StreamFormat.TS)

    @Test fun anHlsChannelPlaysWhatArrivedBeforeEachBreak() = playsWhatArrivedBeforeEachBreak(StreamFormat.HLS)

    @Test fun aChannelThatBreaksOffWithoutAPictureEndsAfterItsFourTries() {
        rig = TunerRig()
        rig.renderers.firstTakesMs = 450
        rig.resetAfter = 1_000
        rig.tune(1)
        assertEquals(StopCause.ChannelNotResponding, rig.untilStopped().cause)
        assertEquals(4, rig.tries(1))
        assertEquals(emptyList<Int>(), attempts())
    }

    @Test fun aCleanEndCountsAsADrop() {
        rig = TunerRig()
        rig.provider.fail(Fault.Truncated, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        untilPlayingAgain()
        assertEquals(1, attempts().last())
    }

    @Test fun aStreamThatFallsSilentComesBack() {
        rig = TunerRig()
        rig.provider.fail(Fault.Stall, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        untilPlayingAgain()
        assertEquals(1, attempts().last())
    }

    @Test fun theNextListingPlaysIfThisOneStaysAway() {
        rig = TunerRig()
        rig.channels[1] = TunerRig.channel(1, 2L to Quality.HD, 3L to Quality.FHD)
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, id = "3", times = 1)
        rig.tune(1)
        assertEquals(3L, rig.untilPlaying(1).listing.listing.value)
        rig.provider.fail(Fault.Status(404), Endpoint.STREAM, id = "3")
        rig.until("the other listing plays") { (rig.tuner.state.value as? PlayerState.Playing)?.listing?.listing?.value == 2L }
        assertEquals("the start and six attempts", 7, rig.tries(3))
        assertEquals(2L, rig.tuner.stream.value?.current?.value)
    }

    @Test fun stopTryingEndsTheAttemptsAtOnce() {
        rig = TunerRig()
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        rig.provider.fail(Fault.Status(404), Endpoint.STREAM)
        rig.until("it reconnects") { rig.tuner.state.value is PlayerState.Reconnecting }
        rig.tuner.stopTrying()
        assertEquals(StopCause.UserStopped, (rig.tuner.state.value as PlayerState.Stopped).cause)
        val tries = rig.tries(1)
        rig.letRun(8_000)
        assertEquals(tries, rig.tries(1))
    }
}
