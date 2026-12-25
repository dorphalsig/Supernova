package app.suprnova.core.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.Feed
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.sortedChannel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does a favorite find its channel again after the provider changed the list, and never show another channel? */
@RunWith(AndroidJUnit4::class)
class SavedPlacesTest {
    private val data = ChannelData()

    // The favorite. Listing 1 has provider ID 100.
    private val hill = sortedChannel(1, "Hill TV", rawName = "DE: Hill TV HD")

    @Before
    fun create() = runBlocking { data.createAccount() }

    @After
    fun close() = data.database.close()

    /** Sorts [channel] and marks it, as a favorite does. */
    private suspend fun save(channel: SortedChannel = hill, guideId: String? = null, vararg others: SortedChannel) {
        others.forEach { data.addListing(it, it.clean.raw.listing.value * 100) }
        data.addListing(channel, 100, guideId)
        data.sort(others.toList() + channel)
        assertEquals(FAVORITE, data.dao.insertSaved(data.dao.listingWithTitle(1, 100)!!.asSavedEntry()))
    }

    /** The provider replaces listing 1 by [listing] under [providerId]. */
    private suspend fun replaceBy(listing: SortedChannel, providerId: Long, guideId: String? = null) {
        data.removeListing(1)
        data.addListing(listing, providerId, guideId)
        data.sort(listing)
    }

    private suspend fun saved() = data.dao.savedEntry(FAVORITE)!!

    private suspend fun assertShownAt(listing: Long) {
        assertNotNull(data.titleOf(listing))
        assertEquals(data.titleOf(listing), saved().titleId)
    }

    private suspend fun assertWaits() = assertNull(saved().titleId)

    // Step 1: the same provider ID

    @Test
    fun theSameListingWithAnotherQualityIsFound() = runBlocking {
        save()
        val now = sortedChannel(2, "Hill TV", rawName = "DE: Hill TV 4K")
        replaceBy(now, 100, guideId = "hill.de")
        assertShownAt(2)
        assertNull(saved().standInId)
        assertEquals("The entry is as last seen", listOf("DE: Hill TV 4K", "hill.de"), listOf(saved().rawName, saved().guideId))
    }

    @Test
    fun newRulesForNamesLoseNoFavorite() = runBlocking {
        save()
        data.sort(sortedChannel(1, "Hill Television", rawName = "DE: Hill TV HD", country = "AT"))
        assertShownAt(1)
        assertEquals(listOf("Hill Television", "AT"), listOf(saved().name, saved().country))
    }

    @Test
    fun aRenamedListingWithTheSameGuideIdIsFound() = runBlocking {
        save(guideId = "hill.de")
        replaceBy(sortedChannel(2, "Mountain TV"), 100, guideId = "hill.de")
        assertShownAt(2)
        assertEquals("Mountain TV", saved().name)
    }

    @Test
    fun theSameGuideIdWithAnotherFeedIsAnotherChannel() = runBlocking {
        save(guideId = "hill.de")
        replaceBy(sortedChannel(2, "Hill TV +1", feed = Feed("+1", null)), 100, guideId = "hill.de")
        assertWaits()
    }

    @Test
    fun aProviderIdThatNowBelongsToAnotherChannelIsNotFollowed() = runBlocking {
        save(guideId = "")
        replaceBy(sortedChannel(2, "Lake TV"), 100, guideId = "")
        assertWaits()
        assertEquals("What was saved stays", "Hill TV", saved().name)
    }

    @Test
    fun theSameNameInAnotherCountryIsAnotherChannel() = runBlocking {
        save()
        replaceBy(sortedChannel(2, "Hill TV", country = "AT"), 100)
        assertWaits()
    }

    // Step 2: the same iptv-org channel

    @Test
    fun theSameIptvOrgChannelIsFoundAndGivesAStandIn() = runBlocking {
        save(hill.copy(iptvOrgChannel = "Hill.de"))
        replaceBy(sortedChannel(2, "Mountain TV", iptvOrg = "Hill.de"), 200)
        assertShownAt(2)
        val standIn = data.dao.savedEntry(saved().standInId!!)!!
        assertEquals(listOf(200L, "Mountain TV", data.titleOf(2)), listOf(standIn.providerId, standIn.name, standIn.titleId))
    }

    @Test
    fun aRenamedListingOfTheSameIptvOrgChannelNeedsNoStandIn() = runBlocking {
        save(hill.copy(iptvOrgChannel = "Hill.de"))
        replaceBy(sortedChannel(2, "Mountain TV", iptvOrg = "Hill.de"), 100)
        assertShownAt(2)
        assertEquals(listOf("Mountain TV", null), listOf(saved().name, saved().standInId))
    }

    @Test
    fun anotherFeedOfTheSameIptvOrgChannelIsNotFollowed() = runBlocking {
        save(hill.copy(iptvOrgChannel = "Hill.de"))
        replaceBy(sortedChannel(2, "Hill TV +1", feed = Feed("+1", null), iptvOrg = "Hill.de"), 200)
        assertWaits()
    }

    @Test
    fun aFavoriteOfAListingThatJoinedByNameIsFoundByTheChannelOfItsTitle() = runBlocking {
        save(others = arrayOf(sortedChannel(5, "Hill TV", iptvOrg = "Hill.de")))
        replaceBy(sortedChannel(2, "Mountain TV", iptvOrg = "Hill.de"), 200)
        assertShownAt(2)
    }

    // Step 3: the stand-in

    /** The favorite is gone, and listing 2 with provider ID 200 stands in for it, by its iptv-org channel. */
    private suspend fun saveWithStandIn() {
        save(hill.copy(iptvOrgChannel = "Hill.de"))
        replaceBy(sortedChannel(2, "Mountain TV", iptvOrg = "Hill.de"), 200)
    }

    @Test
    fun theStandInIsFoundWithoutAnIptvOrgChannel() = runBlocking {
        saveWithStandIn()
        val standIn = saved().standInId
        data.sort(sortedChannel(2, "Mountain TV"))
        assertShownAt(2)
        assertEquals(standIn, saved().standInId)
    }

    @Test
    fun aStandInThatIsAnotherIptvOrgChannelNowIsNotFollowed() = runBlocking {
        saveWithStandIn()
        data.sort(sortedChannel(2, "Mountain TV", iptvOrg = "Mountain.de"))
        assertWaits()
    }

    @Test
    fun theOwnListingReplacesTheStandIn() = runBlocking {
        saveWithStandIn()
        val back = hill.copy(iptvOrgChannel = "Hill.de")
        data.addListing(back, 100)
        data.sort(back)
        assertShownAt(1)
        assertNull(saved().standInId)
    }

    // Step 4: the same name

    @Test
    fun theOnlyTitleWithTheSameNameIsFoundAndGivesAStandIn() = runBlocking {
        save()
        replaceBy(sortedChannel(2, "Hill TV", rawName = "GERMANY - Hill TV"), 200)
        assertShownAt(2)
        assertEquals(200L, data.dao.savedEntry(saved().standInId!!)!!.providerId)
    }

    @Test
    fun theSameNameOfAnotherIptvOrgChannelIsNotFollowed() = runBlocking {
        save(hill.copy(iptvOrgChannel = "Hill.de"))
        replaceBy(sortedChannel(2, "Hill TV", iptvOrg = "Hill.at"), 200)
        assertWaits()
    }

    @Test
    fun twoTitlesWithTheNameAreNoFit() = runBlocking {
        save()
        data.removeListing(1)
        val two = listOf(sortedChannel(2, "Hill TV", iptvOrg = "A.de"), sortedChannel(3, "Hill TV", iptvOrg = "B.de"))
        two.forEach { data.addListing(it, it.clean.raw.listing.value * 100) }
        data.sort(two)
        assertWaits()
        data.sort(two.first())
        assertShownAt(2)
    }

    // Nothing is lost

    @Test
    fun aFavoriteWaitsAndIsFoundWhenItsChannelComesBack() = runBlocking {
        save()
        data.execute("INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)")
        data.execute("INSERT INTO favorite (profile_id, saved_entry_id, position) VALUES (1, 1, 0)")
        data.removeListing(1)
        data.sort()
        assertWaits()
        assertEquals(listOf(listOf("1")), data.rows("SELECT saved_entry_id FROM favorite"))
        data.addListing(hill, 100)
        data.sort(hill)
        assertShownAt(1)
    }

    @Test
    fun anExistingSavedEntryBecomesTheStandIn() = runBlocking {
        val lake = sortedChannel(2, "Mountain TV", iptvOrg = "Hill.de")
        save(hill.copy(iptvOrgChannel = "Hill.de"), others = arrayOf(lake))
        val other = data.dao.insertSaved(data.dao.listingWithTitle(1, 200)!!.asSavedEntry())
        data.removeListing(1)
        data.sort(lake)
        assertEquals(other, saved().standInId)
        assertEquals(listOf(listOf("2")), data.rows("SELECT count(*) FROM saved_entry"))
    }

    private companion object {
        const val FAVORITE = 1L
    }
}
