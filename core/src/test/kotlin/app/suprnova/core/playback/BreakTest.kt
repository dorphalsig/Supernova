package app.suprnova.core.playback

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Quality
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlin.time.Duration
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

    // A stream that ends while the user watches. T78 brings it back.

    @Test fun aStreamWithACleanEndStopsAndRetryStartsIt() {
        rig = TunerRig()
        rig.provider.fail(Fault.Truncated, Endpoint.STREAM, times = 1)
        rig.tune(1)
        rig.untilPlaying(1)
        assertEquals(StopCause.ChannelNotResponding, rig.untilStopped().cause)
        rig.tuner.retry()
        rig.untilPlaying(1)
    }

    @Test fun theRulesOfT78CanBringThePictureBackOrLeaveItToTheNextListing() {
        val results = mutableListOf<Boolean>()
        val breaks = object : Breaks() {
            override suspend fun recover(failure: Failure, playedFor: Duration, tryAgain: suspend (attempt: Int) -> Failure?): Boolean =
                (results.isEmpty() && tryAgain(7) == null).also { results += it }
        }
        rig = TunerRig(breaks = breaks)
        rig.channels[1] = TunerRig.channel(1, 2L to Quality.HD, 3L to Quality.FHD)
        rig.provider.fail(Fault.BreakOff, Endpoint.STREAM, id = "3")
        rig.tune(1)
        rig.until("the other listing plays") { (rig.tuner.state.value as? PlayerState.Playing)?.listing?.listing?.value == 2L }
        assertEquals(listOf(true, false), results)
        assertEquals(7, rig.states.filterIsInstance<PlayerState.Reconnecting>().single().attempt)
        assertEquals(2, rig.tries(3))
    }
}
