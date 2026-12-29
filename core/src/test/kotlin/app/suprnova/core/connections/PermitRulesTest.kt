package app.suprnova.core.connections

import app.cash.turbine.test
import app.suprnova.core.common.AccountId
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Who gets a permit, and who has to give one back? The rows of the rules table that need no network. */
class PermitRulesTest {
    private val account = AccountId(1)
    private val other = AccountId(2)
    private val connections = RealConnections()

    private fun limit(count: Int, catalogCounts: Boolean = true) = connections.setLimit(account, count, catalogCounts)
    private fun background() = connections.openForSync(account, onScreen = false)
    private fun onScreen() = connections.openForSync(account, onScreen = true)
    private fun picture() = connections.openForPicture(account)
    private fun playback() = connections.openForPlayback(account)

    // Limit

    @Test
    fun aLimitBelowOneCountsAsOne() {
        for (count in listOf(0, -3)) {
            limit(count)
            background()!!.use { assertNull(background()) }
        }
    }

    @Test
    fun aLowerLimitClosesWhatNoLongerFitsTheWeakestFirst() {
        limit(4)
        val permits = listOf(playback(), onScreen()!!, background()!!, picture()!!)
        for (left in 3 downTo 1) {
            limit(left)
            assertEquals(List(4) { it < left }, permits.map { it.isOpen })
        }
    }

    @Test
    fun noLimitClosesTheChannelThatPlays() {
        limit(3)
        val playing = playback()
        for (count in listOf(1, 0)) limit(count)
        limit(1, catalogCounts = false)
        limit(1, catalogCounts = true)
        assertTrue(playing.isOpen)
    }

    @Test
    fun theLimitHoldsAsSoonAsCatalogRequestsCount() {
        limit(1, catalogCounts = false)
        val playing = playback()
        val sync = background()!!
        limit(1, catalogCounts = true)
        assertTrue(playing.isOpen)
        assertFalse(sync.isOpen)
    }

    // Playback

    @Test
    fun playbackAlwaysGetsAPermitAndClosesTheOneBefore() {
        limit(1)
        val first = playback()
        val second = playback()
        val third = connections.openForPlayback(other)
        assertEquals(listOf(false, false, true), listOf(first, second, third).map { it.isOpen })
    }

    @Test
    fun playbackGetsAPermitWhileTheCatalogIsPaused() {
        connections.pauseCatalog(account)
        assertTrue(playback().isOpen)
    }

    // Sync

    @Test
    fun atMostFourSyncPermitsAlsoWithAHighLimit() {
        for (counts in listOf(false, true)) {
            limit(10, counts)
            val permits = List(4) { onScreen()!! }
            assertNull(onScreen())
            assertNull(background())
            permits.forEach { it.close() }
        }
    }

    @Test
    fun syncRunsBesidePlaybackWhileCatalogRequestsDoNotCount() {
        limit(1, catalogCounts = false)
        val permits = listOf(playback(), background()!!, background()!!)
        assertTrue(permits.all { it.isOpen })
    }

    @Test
    fun syncGetsWhatPlaybackLeavesWhenCatalogRequestsCount() {
        limit(2)
        playback()
        assertNotNull(background())
        assertNull(background())
        limit(1)
        assertNull(onScreen())
    }

    @Test
    fun playbackClosesOnlyAsManySyncPermitsAsNeeded() {
        limit(2)
        val onScreen = onScreen()!!
        val background = background()!!
        playback()
        assertTrue(onScreen.isOpen)
        assertFalse(background.isOpen)
        limit(1)
        assertFalse(onScreen.isOpen)
    }

    // Order

    @Test
    fun anOnScreenRequestTakesThePlaceOfABackgroundOne() {
        limit(1, catalogCounts = false)
        val (older, middle, newer) = List(3) { background()!! }
        assertNotNull(onScreen())
        assertTrue("a page that opens stops none of the three lists", newer.isOpen)
        assertNotNull(onScreen())
        // The older ones stay, because they have loaded more.
        assertTrue(older.isOpen && middle.isOpen)
        assertFalse(newer.isOpen)
        repeat(2) { assertNotNull(onScreen()) }
        assertFalse(older.isOpen || middle.isOpen)
        assertNull(onScreen())
    }

    @Test
    fun aRequestThatGetsNoPermitClosesNone() {
        limit(2)
        val permits = listOf(playback(), onScreen()!!)
        assertNull(onScreen())
        assertNull(background())
        assertNull(picture())
        assertTrue(permits.all { it.isOpen })
    }

    @Test
    fun aPictureNeedsRoomAndEveryOtherRequestMayTakeItsPlace() {
        limit(1)
        val requests = listOf<() -> Permit>({ playback() }, { onScreen()!! }, { background()!! })
        for (request in requests) {
            val picture = picture()!!
            val permit = request()
            assertFalse(picture.isOpen)
            assertNull(picture())
            permit.close()
        }
    }

    @Test
    fun aPictureStaysWhenAnotherPlaceIsNeeded() {
        limit(5)
        val picture = picture()!!
        repeat(4) { background() }
        assertNotNull(onScreen())
        assertTrue(picture.isOpen)
    }

    @Test
    fun atMostOnePictureForEachAccount() {
        limit(5)
        val first = picture()!!
        assertNull(picture())
        assertNotNull(connections.openForPicture(other))
        first.close()
        assertNotNull(picture())
    }

    @Test
    fun picturesNeedNoPlaceWhileCatalogRequestsDoNotCount() {
        limit(1, catalogCounts = false)
        val permits = listOf(playback(), background()!!, background()!!, picture()!!)
        assertTrue(permits.all { it.isOpen })
        assertNull(picture())
    }

    @Test
    fun accountsDoNotTakePlacesFromEachOther() {
        limit(1)
        connections.setLimit(other, 1, true)
        val sync = background()!!
        connections.openForPlayback(other)
        assertTrue(sync.isOpen)
    }

    // playbackEnded and playbackActive

    @Test
    fun playbackEndedIsSentOnceAfterCloseAndNotForAReplacedPermit() = runTest {
        connections.playbackEnded.test {
            val first = playback()
            val second = playback()
            first.close()
            background()!!.close()
            expectNoEvents()
            second.close()
            second.close()
            assertEquals(account, awaitItem())
            expectNoEvents()
        }
    }

    @Test
    fun playbackActiveStaysOnWhileAChannelReplacesAnother() = runTest {
        connections.playbackActive.test {
            assertFalse(awaitItem())
            val first = playback()
            assertTrue(awaitItem())
            val second = playback()
            first.close()
            expectNoEvents()
            second.close()
            assertFalse(awaitItem())
        }
    }

    // pauseCatalog and catalogFree

    @Test
    fun aPauseClosesSyncAndPicturesAndRefusesNewOnes() {
        limit(4)
        val playing = playback()
        val catalog = listOf(background()!!, onScreen()!!, picture()!!)
        assertTrue(connections.pauseCatalog(account))
        assertTrue(playing.isOpen)
        assertTrue(catalog.none { it.isOpen })
        assertEquals(listOf(null, null, null), listOf(background(), onScreen(), picture()))
        assertNotNull(connections.openForSync(other, onScreen = false))
        assertFalse(connections.pauseCatalog(account))
        connections.resumeCatalog(account)
        assertNotNull(background())
    }

    @Test
    fun catalogFreeFollowsPlaybackPauseAndTheOtherPermits() = runTest {
        limit(1)
        connections.catalogFree(account).test {
            assertTrue(awaitItem())
            val playing = playback()
            assertFalse(awaitItem())
            playing.close()
            assertTrue(awaitItem())

            // A background request may close the picture, so it is still free.
            val picture = picture()!!
            expectNoEvents()
            picture.close()

            connections.pauseCatalog(account)
            assertFalse(awaitItem())
            connections.resumeCatalog(account)
            assertTrue(awaitItem())

            val sync = background()!!
            assertFalse(awaitItem())
            sync.close()
            assertTrue(awaitItem())
        }
    }

    @Test
    fun aSecondCloseGivesNoPlaceBack() {
        limit(1)
        val first = background()!!
        first.close()
        val second = background()!!
        first.close()
        assertTrue(second.isOpen)
        assertNull(background())
    }

    @Test
    fun aPermitKnowsWhetherAnotherOneWasOpenDuringItsRequest() {
        limit(1, catalogCounts = false)
        connections.openForPicture(other)
        val list = background()!!
        list.requests(OkHttpClient())
        assertFalse("another account does not matter", list.wasBesideOthers)
        val poster = picture()!!
        assertTrue(list.wasBesideOthers)
        poster.close()
        assertTrue("it was there", list.wasBesideOthers)
        list.requests(OkHttpClient())
        assertFalse("the next request is alone", list.wasBesideOthers)
    }
}
