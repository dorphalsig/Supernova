package app.suprnova.core.jointests

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.ListType
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue.Reason
import app.suprnova.fakeprovider.Endpoint
import app.suprnova.fakeprovider.Fault
import kotlin.random.Random
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

private const val DAY = 86_400L
private const val MOVIES = "get_vod_streams"
private const val SERIES = "get_series"
private const val LIVE = "get_live_streams"

/** Does a channel keep playing while the catalog loads, over one connection? */
@RunWith(AndroidJUnit4::class)
class LoadTest {
    private val rig = LoadRig()

    @After fun close() = rig.close()

    /** Makes the next request of each list so slow that a channel starts in the middle of it. */
    private fun slowLists(vararg lists: Endpoint, millis: Long = 20_000) = lists.forEach { rig.provider.fail(Fault.Slow(millis), it, times = 1) }

    /** Starts a round and stops when movies and series are on their way and the channels can be watched. */
    private fun firstLoadUpToMovies(millis: Long = 20_000) {
        slowLists(Endpoint.MOVIES, Endpoint.SERIES, millis = millis)
        rig.queue.start(rig.account, Reason.FIRST_LOAD)
        rig.until("movies and series load") {
            rig.requests(MOVIES) == 1 && rig.requests(SERIES) == 1 && rig.connections.runningCatalogRequests == 2 && rig.line(CatalogPart.CHANNELS) == PartState.Done
        }
    }

    /** Issue 266: the provider refuses each list that it is asked for beside another one. */
    @Test
    fun aProviderThatRefusesTheSecondRequestGivesAllListsOneAfterAnother() {
        rig.provider.catalogCounts = true
        slowLists(Endpoint.LIVE, millis = 1_000)
        rig.loadOnce()
        assertEquals("one was refused at least", true, rig.requests(MOVIES) + rig.requests(SERIES) > 2)
        // The whole list and the category that checks it.
        assertEquals("the channels were not disturbed", 2, rig.requests(LIVE))
        assertTrue(rig.stored(ListType.LIVE) > 0 && rig.stored(ListType.MOVIE) > 0 && rig.stored(ListType.SERIES) > 0)
        assertEquals("the same round", 1, rig.loginChecks())
        assertEquals("no file is left", 0, rig.listFiles())
    }

    /**
     * The movies take so long that the category that checks the channels would run into them.
     *
     * @param code what the provider answers to a second request, 0 if it ends the connection
     */
    private fun loadWithSlowMovies(code: Int, byCategory: Boolean = false) {
        rig.provider.catalogCounts = true
        rig.provider.refusalCode = code
        if (byCategory) ListType.entries.forEach(rig::readByCategory)
        slowLists(Endpoint.LIVE, millis = 1_000)
        rig.provider.fail(Fault.Slow(if (byCategory) 1_000 else 4_000), Endpoint.MOVIES)
        rig.loadOnce()
        assertTrue(ListType.entries.all { rig.stored(it) > 0 })
        assertTrue("only what began beside the channels: ${rig.provider.refused}", rig.provider.refused.size in 1..2)
    }

    @Test fun a403BesideAnotherRequestCostsNoList() = loadWithSlowMovies(403)

    @Test fun a429BesideAnotherRequestCostsNoList() = loadWithSlowMovies(429)

    @Test fun aConnectionThatBreaksBesideAnotherRequestCostsNoList() = loadWithSlowMovies(0)

    @Test fun a403BesideAnotherRequestCostsNoCategory() = loadWithSlowMovies(403, byCategory = true)

    @Test fun a429BesideAnotherRequestCostsNoCategory() = loadWithSlowMovies(429, byCategory = true)

    @Test fun aConnectionThatBreaksBesideAnotherRequestCostsNoCategory() = loadWithSlowMovies(0, byCategory = true)

    /** Issue 303: Movies is open while a list loads. Returns whether the app noted that catalog requests count. */
    private fun loadSeriesBesideAPoster(code: Int): Boolean {
        rig.loadOnce()
        assertFalse(rig.catalogCounts())
        rig.provider.catalogCounts = true
        rig.provider.refusalCode = code
        rig.provider.fail(Fault.Slow(3_000), Endpoint.PICTURE)
        val before = rig.requests(SERIES)
        rig.startPoster()
        rig.queue.retry(rig.account, CatalogPart.SERIES)
        rig.until("the series are asked for again") { rig.requests(SERIES) > before }
        rig.untilLoaded()
        assertTrue("the poster was in the way", rig.provider.refused.isNotEmpty())
        assertEquals(PartState.Done, rig.line(CatalogPart.SERIES))
        return rig.catalogCounts()
    }

    @Test fun aListThatIsRefusedBesideAPosterLoadsAgainAndIsNoted() = assertTrue(loadSeriesBesideAPoster(403))

    @Test fun aListThatIsOneRequestTooManyBesideAPosterLoadsAgainAndIsNoted() = assertTrue(loadSeriesBesideAPoster(429))

    /** The network may break off too, so this says nothing about the provider. */
    @Test fun aListThatBreaksOffBesideAPosterLoadsAgain() = assertFalse(loadSeriesBesideAPoster(0))

    /** Issue 306: the channel came first, so it was not refused. Returns whether the app noted that catalog requests count. */
    private fun loadBesideAChannel(code: Int): Boolean {
        rig.loadOnce()
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        rig.provider.catalogCounts = true
        rig.provider.refusalCode = code
        rig.queue.start(rig.account, Reason.MANUAL)
        val parts = listOf(CatalogPart.CHANNELS, CatalogPart.MOVIES, CatalogPart.SERIES)
        rig.until("the lists wait for the end of playback") { rig.provider.refused.isNotEmpty() && parts.all { rig.line(it) == PartState.WaitingForPlayback } }
        // Each step asks once before it waits.
        rig.letRun(5_000)
        val refused = rig.provider.refused.size
        rig.tuner.step(up = true)
        rig.untilPlaying("the next channel plays")
        rig.letRun(5_000)
        assertEquals("nobody asks while a channel plays", refused, rig.provider.refused.size)
        assertTrue(rig.queue.status.value.running)

        rig.tuner.stop()
        rig.untilLoaded()
        assertEquals(parts.map { PartState.Done }, parts.map(rig::line))
        // Without an answer the address is in doubt, and each of those requests asks for a login check of its own.
        if (code != 0) assertEquals("the same round", 2, rig.loginChecks())
        return rig.catalogCounts()
    }

    @Test fun listsThatAreRefusedBesideAChannelWaitForItsEndAndThatIsNoted() = assertTrue(loadBesideAChannel(403))

    @Test fun listsThatAreOneRequestTooManyBesideAChannelWaitForItsEndAndThatIsNoted() = assertTrue(loadBesideAChannel(429))

    @Test fun listsThatBreakOffBesideAChannelWaitForItsEnd() = assertFalse(loadBesideAChannel(0))

    /**
     * The provider allows several requests and says no once while a channel plays. Only that request waits for the channel.
     *
     * @param waits the line of the refused request
     */
    private fun refreshWithOneRefusal(fault: Fault, refused: Endpoint, waits: CatalogPart) {
        rig.provider.maxConnections = 4
        rig.loadOnce()
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        val before = listOf(LIVE, MOVIES, SERIES).associateWith(rig::requests)
        fun loadedAgain(list: String) = rig.requests(list) > before.getValue(list)
        rig.provider.fail(fault, refused, times = 1)
        rig.queue.start(rig.account, Reason.MANUAL)
        rig.until("the other lists load beside the channel") {
            rig.line(waits) == PartState.WaitingForPlayback && loadedAgain(SERIES) && loadedAgain(MOVIES) && loadedAgain(LIVE) &&
                CatalogPart.entries.filter { it != waits }.mapNotNull(rig::line).all { it == PartState.Done }
        }
        rig.letRun(2_000)
        assertEquals("the request still waits", PartState.WaitingForPlayback, rig.line(waits))
        assertTrue(rig.tuner.state.value is PlayerState.Playing)
        assertEquals("the channel was not disturbed", 1, rig.streamRequests())

        rig.tuner.stop()
        rig.untilLoaded()
        assertEquals(PartState.Done, rig.line(waits))
    }

    @Test fun oneRefusedListBesideAChannelHoldsUpNoOtherList() =
        refreshWithOneRefusal(Fault.Status(403), Endpoint.MOVIES, CatalogPart.MOVIES)

    @Test fun oneListThatBreaksOffBesideAChannelHoldsUpNoOtherList() =
        refreshWithOneRefusal(Fault.BreakOff, Endpoint.MOVIES, CatalogPart.MOVIES)

    @Test fun refusedChannelsHoldUpNoOtherList() = refreshWithOneRefusal(Fault.Status(403), Endpoint.LIVE, CatalogPart.CHANNELS)

    @Test fun refusedCategoriesHoldUpNoList() = refreshWithOneRefusal(Fault.Status(403), Endpoint.CATEGORIES, CatalogPart.CHANNELS)

    /** The channel starts while the movies load and the series still have to. */
    @Test
    fun aChannelThatStartsBetweenTwoListsCostsNoList() {
        slowLists(Endpoint.MOVIES, millis = 1_500)
        slowLists(Endpoint.SERIES, millis = 1_500)
        rig.queue.start(rig.account, Reason.FIRST_LOAD)
        rig.until("the channels are there") { rig.line(CatalogPart.CHANNELS) == PartState.Done }
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        rig.provider.catalogCounts = true
        rig.until("the checks of the lists are refused") { rig.provider.refused.isNotEmpty() }
        rig.until("they wait") { PartState.WaitingForPlayback in rig.queue.status.value.parts.values }
        assertTrue(rig.tuner.state.value is PlayerState.Playing)
        rig.tuner.stop()
        rig.untilLoaded()
        assertEquals(listOf(PartState.Done, PartState.Done), listOf(rig.line(CatalogPart.MOVIES), rig.line(CatalogPart.SERIES)))
        assertTrue(rig.catalogCounts())
    }

    @Test
    fun ifCatalogRequestsCountTheChannelPlaysAtTheSecondTryAndTheLoadGoesOnAfterwards() {
        firstLoadUpToMovies()
        rig.provider.catalogCounts = true
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        assertEquals("one refused try and one that plays", 2, rig.streamRequests())
        // The channel plays a moment before this is saved.
        rig.until("it is saved that catalog requests count") { rig.catalogCounts() }

        rig.letRun(5_000)
        assertTrue(rig.tuner.state.value is PlayerState.Playing)
        assertEquals(PartState.WaitingForPlayback, rig.line(CatalogPart.MOVIES))
        assertEquals(PartState.WaitingForPlayback, rig.line(CatalogPart.SERIES))
        assertEquals("nothing loads beside the channel", 2, rig.requests(MOVIES) + rig.requests(SERIES))

        rig.tuner.stop()
        rig.untilLoaded()
        assertEquals(PartState.Done, rig.line(CatalogPart.MOVIES))
        assertEquals(PartState.Done, rig.line(CatalogPart.SERIES))
        assertEquals("the same round", 1, rig.loginChecks())
        assertTrue(rig.stored(ListType.MOVIE) > 0 && rig.stored(ListType.SERIES) > 0)
    }

    @Test
    fun aChannelChangeRightAfterTheSecondTryKeepsWhatItFound() {
        firstLoadUpToMovies()
        rig.provider.catalogCounts = true
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        rig.tuner.stop()
        rig.letRun(500)
        assertTrue(rig.catalogCounts())
    }

    @Test
    fun aChannelThatIsRefusedForAnotherReasonLeavesTheSettingOff() {
        firstLoadUpToMovies()
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        rig.tune(rig.channels().first())
        rig.until("the channel gives up") { rig.tuner.state.value is PlayerState.Stopped }
        assertFalse(rig.catalogCounts())
        rig.untilLoaded()
        assertEquals("the lists that gave way load again", PartState.Done, rig.line(CatalogPart.MOVIES))
        assertEquals(PartState.Done, rig.line(CatalogPart.SERIES))
        assertFalse(rig.catalogCounts())
    }

    @Test
    fun aFirstLoadAndAManualRefreshEndWhileAChannelPlays() {
        firstLoadUpToMovies(millis = 6_000)
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        assertTrue("movies load beside the channel", rig.line(CatalogPart.MOVIES) is PartState.Loading)
        rig.untilLoaded()
        assertEquals(PartState.Done, rig.line(CatalogPart.MOVIES))
        assertEquals(PartState.Done, rig.line(CatalogPart.SERIES))
        assertTrue(rig.tuner.state.value is PlayerState.Playing)

        rig.queue.start(rig.account, Reason.MANUAL)
        rig.until("the refresh reads all lists") { rig.requests(LIVE) > 1 && rig.requests(MOVIES) > 1 && rig.requests(SERIES) > 1 }
        rig.untilLoaded()
        assertTrue(rig.tuner.state.value is PlayerState.Playing)
        assertEquals("one try", 1, rig.streamRequests())
        assertFalse(rig.catalogCounts())
    }

    @Test
    fun aDailyListStopsForAChannelAndTwentyChannelChangesStartNothing() {
        rig.loadOnce()
        rig.later = 2 * DAY
        rig.provider.requests.clear()
        slowLists(Endpoint.MOVIES)
        rig.queue.start(rig.account, Reason.TIMER)
        rig.until("the daily movies load") { rig.requests(MOVIES) == 1 }

        rig.tune(rig.channels().first())
        rig.untilPlaying()
        rig.until("the movies wait") { rig.line(CatalogPart.MOVIES) == PartState.WaitingForPlayback }
        repeat(20) {
            rig.tuner.step(up = true)
            rig.letRun(100)
        }
        rig.untilPlaying("the last channel plays")
        assertEquals("no list loads", listOf(1, 0), listOf(rig.requests(MOVIES), rig.requests(SERIES)))
        assertEquals("one round", 1, rig.loginChecks())
        assertEquals(PartState.WaitingForPlayback, rig.line(CatalogPart.MOVIES))

        rig.tuner.stop()
        rig.untilLoaded()
        assertEquals("a new read after playback", listOf(2, 1), listOf(rig.requests(MOVIES), rig.requests(SERIES)))
        assertEquals("the same round", 1, rig.loginChecks())
        assertEquals(PartState.Done, rig.line(CatalogPart.MOVIES))
    }

    @Test
    fun theLinesStayLoadingDuringASlowSecondTry() {
        firstLoadUpToMovies()
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM)
        // The fault that was switched on last comes first: refused, then no answer, then refused for good.
        rig.provider.fail(Fault.Silence, Endpoint.STREAM, times = 1)
        rig.provider.fail(Fault.Status(403), Endpoint.STREAM, times = 1)
        rig.tune(rig.channels().first())
        val lines = mutableSetOf<PartState?>()
        rig.until("the third try") {
            lines += rig.line(CatalogPart.MOVIES)
            lines += rig.line(CatalogPart.SERIES)
            rig.streamRequests() == 3
        }
        assertFalse("$lines", PartState.WaitingForPlayback in lines)
        assertTrue("$lines", lines.any { it is PartState.Loading })
    }

    /** One hour of the player's time with a provider that counts every request and allows one connection. */
    @Test
    fun inOneHourOfBreaksAndChannelChangesThereIsNeverASecondStream() {
        firstLoadUpToMovies()
        rig.provider.catalogCounts = true
        rig.tune(rig.channels().first())
        rig.untilPlaying()
        rig.connections.forgetPeak()

        val random = Random(4)
        var minutes = 0L
        var breaks = 0
        var changes = 0
        while (minutes < 60) {
            val pause = random.nextLong(1, 4)
            rig.letRun(pause * 60_000, step = 5_000)
            minutes += pause
            when (random.nextInt(4)) {
                0 -> {
                    rig.connections.breakStream()
                    breaks++
                    rig.until("the stream is missed") { rig.tuner.state.value !is PlayerState.Playing }
                }
                1 -> repeat(random.nextInt(1, 6)) {
                    rig.tuner.step(up = random.nextBoolean())
                    rig.letRun(random.nextLong(10, 300))
                    changes++
                }
                2 -> {
                    rig.tuner.stop()
                    rig.letRun(random.nextLong(10, 2_000))
                    rig.tune(rig.channels().random(random))
                }
                3 -> {
                    rig.later += DAY
                    rig.queue.start(rig.account, if (random.nextBoolean()) Reason.MANUAL else Reason.TIMER)
                }
            }
            rig.untilPlaying("a channel plays after $minutes minutes")
        }
        assertTrue("$breaks breaks, $changes changes", breaks > 2 && changes > 5)
        assertEquals("streams at the same time", 1, rig.connections.mostStreams)
        assertEquals("connections at the same time, with the load", 1, rig.connections.most)

        rig.tuner.stop()
        rig.untilLoaded()
        assertEquals(PartState.Done, rig.line(CatalogPart.MOVIES))
        assertEquals(PartState.Done, rig.line(CatalogPart.SERIES))
    }
}
