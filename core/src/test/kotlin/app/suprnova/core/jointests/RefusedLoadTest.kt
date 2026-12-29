package app.suprnova.core.jointests

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.hasLoginProblem
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A first load that ends at the login: the loading screen, Live TV and Movies all name the problem that they show the
 * button "Check login and address" for. With the real load, in which the lists run beside each other.
 */
@RunWith(AndroidJUnit4::class)
class RefusedLoadTest {
    private val rig = LoadRig()
    private val loading = rig.loading()
    private val liveTv = rig.liveTv()
    private val movies = rig.movies()

    @After fun close() = rig.close()

    /** Runs the first load to its end and checks what the three screens name. */
    private fun firstLoadEndsWith(problem: SyncProblem, during: () -> Unit = {}) {
        movies.open()
        rig.queue.start(rig.account, SyncQueue.Reason.FIRST_LOAD)
        during()
        rig.until("the channels fail") { rig.line(CatalogPart.CHANNELS) == PartState.Failed(problem) }
        rig.untilLoaded()
        rig.until("Live TV names the problem") { liveTv.state.value.problem == problem }
        rig.until("Movies names the problem") { movies.state.value.problem == problem }
        rig.until("the loading screen shows the button") { hasLoginProblem(loading.state.value.parts) }
        assertFalse(loading.state.value.canStart)
        assertTrue("Movies has nothing to show", movies.state.value.content in setOf(Content.LOADING, Content.FAILED))
    }

    @Test
    fun theLoginCheckIsRefused() {
        rig.provider.password = "changed"
        firstLoadEndsWith(SyncProblem.WRONG_LOGIN)
        assertEquals("nothing is asked for after it", 1, rig.provider.requests.size)
    }

    @Test
    fun nobodyAnswersTheLoginCheck() {
        rig.provider.fail(Fault.Status(502), Endpoint.LOGIN)
        firstLoadEndsWith(SyncProblem.NO_ANSWER)
    }

    /**
     * The movies are refused beside the channels, so movies and series wait for a turn of their own. The login ends
     * meanwhile, and the next request of the channels meets that.
     */
    @Test
    fun theLoginEndsWhileTheListsLoadTogether() {
        rig.provider.fail(Fault.Html, Endpoint.MOVIES, Endpoint.SERIES)
        rig.provider.fail(Fault.Slow(5_000), Endpoint.LIVE)
        firstLoadEndsWith(SyncProblem.WRONG_LOGIN) {
            rig.until("channels and movies are asked for") { rig.requests("get_live_streams") > 0 && rig.requests("get_vod_streams") > 0 }
            rig.provider.password = "changed"
        }
        assertTrue("the login was checked again", rig.loginChecks() > 1)
    }
}
