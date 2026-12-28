package app.suprnova.core.jointests

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.screens.FrameRules
import app.suprnova.core.screens.FrameRulesTest
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.Page
import app.suprnova.core.screens.ScreenStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Is the user back on Live TV if he leaves the app right after he chose a channel? */
@RunWith(AndroidJUnit4::class)
class LeaveWhileOpeningTest {
    private val rig = LoadRig()
    private val pages = FrameRulesTest.Stack(Page.LIVE_TV)
    private val rules = FrameRules(pages, emptySet())
    private val frame = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    @After fun close() {
        frame.cancel()
        rig.close()
    }

    /** Live TV with its channels, connected to the pages as the frame of each app does it. */
    private fun openLiveTv(): LiveTvViewModel {
        rig.loadOnce()
        val liveTv = rig.liveTv()
        val player = rig.player()
        frame.launch {
            liveTv.playerOpens.collect {
                rules.playerOpens()
                frame.launch {
                    rules.awaitPlayerEnd(player.state.map { it.player })
                    rules.closePlayer(liveTv)
                }
            }
        }
        rig.until("the channels show") { liveTv.state.value.status == ScreenStatus.READY && liveTv.state.value.rows.isNotEmpty() }
        return liveTv
    }

    @Test
    fun leavingBeforeTheChannelIsReadLeadsToLiveTvAndOpensNoStream() {
        val liveTv = openLiveTv()
        val channel = liveTv.state.value.rows.first().channel.title

        // The database answers only when the main thread works again, so the user leaves before that.
        liveTv.watch(channel)
        rig.tuner.stop()
        rig.letRun(2_000)

        assertEquals(PlayerState.Idle, rig.tuner.state.value)
        assertEquals(0, rig.streamRequests())
        assertEquals(Page.LIVE_TV, pages.current)

        // The next tap works as ever.
        liveTv.watch(channel)
        rig.untilPlaying()
        assertEquals(Page.PLAYER, pages.current)
        rig.tuner.stop()
        rig.until("the player closes") { pages.current == Page.LIVE_TV }
    }
}
