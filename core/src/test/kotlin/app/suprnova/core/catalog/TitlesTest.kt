package app.suprnova.core.catalog

import app.suprnova.core.catalog.CleanChannel.Kind
import app.suprnova.core.common.Quality
import org.junit.Assert.assertEquals
import org.junit.Test

/** Does the viewer see one entry for a channel with several qualities, and never two channels as one? */
class TitlesTest {
    private val plusOne = Feed("+1", null)

    /** The numbers of the listings of each title. */
    private fun titles(vararg channels: SortedChannel): List<List<Long>> =
        titleRules.titles(channels.toList()).map { title -> title.listings.map { it.value } }

    @Test
    fun theSameIptvOrgChannelIsOneTitleAlsoWithOtherNames() {
        assertEquals(
            listOf(listOf(1L, 2L)),
            titles(sortedChannel(1, "North One", iptvOrg = "North1.de"), sortedChannel(2, "First of the North", quality = Quality.UHD_4K, iptvOrg = "North1.de")),
        )
    }

    @Test
    fun anotherFeedOfTheSameChannelIsAnotherTitle() {
        assertEquals(
            listOf(listOf(1L), listOf(2L)),
            titles(sortedChannel(1, "North One", iptvOrg = "North1.de"), sortedChannel(2, "North One", feed = plusOne, iptvOrg = "North1.de")),
        )
    }

    @Test
    fun aSuggestionJoinsNothing() {
        assertEquals(
            listOf(listOf(1L), listOf(2L)),
            titles(sortedChannel(1, "North One", iptvOrg = "North1.de"), sortedChannel(2, "Northern", iptvOrg = "North1.de", suggestion = true)),
        )
    }

    @Test
    fun withoutAnIptvOrgChannelTheSameNameIsOneTitle() {
        assertEquals(listOf(listOf(1L, 2L)), titles(sortedChannel(1, "Hill TV"), sortedChannel(2, "Hill TV", quality = Quality.FHD)))
    }

    @Test
    fun theSameNameWithAnotherCountryAreaFeedOrKindIsAnotherTitle() {
        assertEquals(
            listOf(listOf(1L), listOf(2L), listOf(3L), listOf(4L), listOf(5L)),
            titles(
                sortedChannel(1, "Hill TV"), sortedChannel(2, "Hill TV", country = "AT"), sortedChannel(3, "Hill TV", area = "Arabic"),
                sortedChannel(4, "Hill TV", feed = plusOne), sortedChannel(5, "Hill TV", kind = Kind.RADIO),
            ),
        )
    }

    @Test
    fun aListingWithoutAChannelJoinsTheOnlyChannelOfItsName() {
        assertEquals(
            listOf(listOf(1L, 2L, 3L)),
            titles(sortedChannel(1, "Hill TV"), sortedChannel(2, "Hill TV", iptvOrg = "Hill.de"), sortedChannel(3, "Hill Television", iptvOrg = "Hill.de")),
        )
    }

    @Test
    fun aListingWithoutAChannelStaysAloneIfItsNameHasTwoChannels() {
        assertEquals(
            listOf(listOf(1L), listOf(2L), listOf(3L)),
            titles(sortedChannel(1, "Hill TV"), sortedChannel(2, "Hill TV", iptvOrg = "Hill.de"), sortedChannel(3, "Hill TV", iptvOrg = "Hill.at")),
        )
    }

    @Test
    fun everyEventSlotIsATitleOfItsOwn() {
        assertEquals(
            listOf(listOf(1L), listOf(2L)),
            titles(sortedChannel(1, "PPV 7", kind = Kind.EVENT_SLOT), sortedChannel(2, "PPV 7", kind = Kind.EVENT_SLOT)),
        )
    }

    @Test
    fun aSeparatorIsNoTitle() {
        assertEquals(listOf(listOf(2L)), titles(sortedChannel(1, "##### NORTH #####", kind = Kind.SEPARATOR), sortedChannel(2, "Hill TV")))
    }

    @Test
    fun theListingWithTheLowestNumberNamesTheTitle() {
        val lowest = sortedChannel(2, "Ärger & Spaß TV", number = 10, iptvOrg = "A.de")
        val title = titleRules.titles(
            listOf(sortedChannel(1, "No Number", number = null, iptvOrg = "A.de"), sortedChannel(3, "Higher", number = 20, iptvOrg = "A.de"), lowest),
        ).single()
        assertEquals(listOf(2L, 3L, 1L), title.listings.map { it.value })
        assertEquals("Ärger & Spaß TV", title.name)
        assertEquals("arger spass tv", title.sortKey)
        assertEquals(lowest, title.from)
    }

    @Test
    fun aNameOfSignsOnlyStillHasASortKey() = assertEquals("+++", sortKey("+++"))
}
