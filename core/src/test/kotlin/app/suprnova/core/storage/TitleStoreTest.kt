package app.suprnova.core.storage

import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.CleanChannel.Kind
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.sortedChannel
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.Quality
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Sport
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does Live TV get one entry for each channel, at the right places, and does the entry stay the same when the list changes? */
@RunWith(AndroidJUnit4::class)
class TitleStoreTest {
    private val data = ChannelData()
    private val basis = SortBasis(1, 0)

    @Before
    fun create() = runBlocking { data.createAccount() }

    @After
    fun close() = data.database.close()

    private fun sortingDue(basis: SortBasis = this.basis) = runBlocking { data.store.sortingDue(data.account, basis) }

    // What the rules get

    @Test
    fun aChannelInSeveralCategoriesGetsTheFirstOne() = runBlocking {
        data.addListing(sortedChannel(1, "Hill TV", number = 7), guideId = "hill.de")
        data.addListing(sortedChannel(2, "No Category", number = null))
        data.execute("INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (1, 1, 0, '10', 'Second', 1), (2, 1, 0, '20', 'First', 0)")
        data.execute("INSERT INTO listing_category (listing_id, category_id) VALUES (1, 1), (1, 2)")
        val (hill, other) = data.store.rawChannels(data.account)
        assertEquals(listOf("Hill TV", "First", 7, "hill.de"), listOf(hill.name, hill.category, hill.number, hill.guideId))
        assertEquals(listOf("No Category", "", null, null), listOf(other.name, other.category, other.number, other.guideId))
    }

    @Test
    fun seriesComeWithTheirGenre() = runBlocking {
        data.execute(
            """INSERT INTO listing (account_id, type, provider_id, fingerprint, raw_name, name, sort_key, genre)
               VALUES (1, 2, 1, 0, 'Harbor', 'x', 'x', 'Drama'), (1, 1, 2, 0, 'A Movie', 'x', 'x', 'Drama')""",
        )
        assertEquals(listOf(SeriesTitle("Harbor", "Drama")), data.store.seriesTitles(data.account))
    }

    // When to sort

    @Test
    fun aNewAccountIsSorted() = assertTrue(sortingDue())

    @Test
    fun nothingIsDueAfterASorting() = runBlocking {
        data.sort()
        assertFalse(sortingDue())
    }

    @Test
    fun changedChannelsAreSortedAgain() = runBlocking {
        data.sort()
        data.execute("UPDATE account SET channels_changed = 1")
        assertTrue(sortingDue())
    }

    @Test
    fun newRulesSortAgain() = runBlocking {
        data.sort()
        assertTrue(sortingDue(SortBasis(2, 0)))
    }

    @Test
    fun anotherReferenceSortsAgain() = runBlocking {
        data.sort()
        assertTrue(sortingDue(SortBasis(1, 5)))
    }

    @Test
    fun anAccountThatIsGoneIsNotSorted() = runBlocking {
        data.execute("DELETE FROM account")
        assertFalse(sortingDue())
    }

    // Titles

    @Test
    fun aTitleJoinsTheFactsOfItsListings() = runBlocking {
        val first = sortedChannel(1, "Hill TV", number = 5, quality = Quality.FHD, topic = Topic.KIDS, states = listOf(BAVARIA, BERLIN))
        val second = sortedChannel(
            2, "Hill TV", number = 9, quality = Quality.SD, topic = Topic.NEWS, adult = true, iptvOrg = "Hill.de", kids = true, logo = "https://logos.example/h.png",
        )
        data.addListing(first)
        data.addListing(second, picture = "http://pictures.example/h.png")
        data.sort(second, first)
        val title = data.title(1)
        assertEquals(data.titleOf(2), title.id)
        assertEquals(
            TitleRow(
                id = title.id, accountId = 1, type = 0, name = "Hill TV", sortKey = "hill tv", country = "DE", iptvOrgChannel = "Hill.de", number = 5,
                topic = Topic.KIDS.number, states = "DE-BY;DE-BE", qualities = (1 shl Quality.FHD.number) or (1 shl Quality.SD.number),
                adult = true, kids = true, logo = "http://pictures.example/h.png", fallbackLogo = "https://logos.example/h.png",
            ),
            title,
        )
    }

    @Test
    fun aSuggestionIsNotStoredAsTheChannel() = runBlocking {
        val channel = sortedChannel(1, "Hill TV", iptvOrg = "Hill.de", suggestion = true, kids = true)
        data.addListing(channel)
        data.sort(channel)
        assertNull(data.title(1).iptvOrgChannel)
        assertFalse(data.title(1).kids)
        assertEquals(listOf(listOf<String?>(null)), data.rows("SELECT iptv_org_channel FROM listing"))
    }

    @Test
    fun aListingGetsItsCleanedName() = runBlocking {
        val channel = sortedChannel(1, "Hill TV", rawName = "DE: Hill TV 4K", quality = Quality.UHD_4K, area = "Alps")
        data.addListing(channel)
        data.sort(channel)
        assertEquals(
            listOf(listOf<String?>("DE: Hill TV 4K", "Hill TV", "hill tv", "4", "DE", "Alps")),
            data.rows("SELECT raw_name, name, sort_key, quality, country, area FROM listing"),
        )
    }

    @Test
    fun aTitleKeepsItsIdWhenAListingJoinsOrLeaves() = runBlocking {
        val one = sortedChannel(5, "Hill TV", number = 5)
        val two = sortedChannel(3, "Hill TV", number = 3)
        data.addListing(one)
        data.sort(one)
        val id = data.titleOf(5)
        data.addListing(two)
        data.sort(one, two)
        assertEquals(listOf(id, id), listOf(data.titleOf(5), data.titleOf(3)))
        data.removeListing(5)
        data.sort(two)
        assertEquals(id, data.titleOf(3))
    }

    @Test
    fun ofTwoTitlesThatBecomeOneTheOlderIdStays() = runBlocking {
        val old = sortedChannel(9, "Hill TV")
        val new = sortedChannel(1, "Hill Television")
        listOf(old, new).forEach { data.addListing(it) }
        data.sort(old)
        val oldId = data.titleOf(9)
        data.sort(old, new)
        val newId = data.titleOf(1)!!
        data.sort(old.copy(iptvOrgChannel = "Hill.de"), new.copy(iptvOrgChannel = "Hill.de"))
        assertEquals(listOf(oldId, oldId), listOf(data.titleOf(9), data.titleOf(1)))
        assertNull("The other title is gone", data.dao.title(newId))
    }

    @Test
    fun ofATitleThatSplitsThePartWithTheLowestNumberKeepsTheId() = runBlocking {
        val one = sortedChannel(1, "Hill TV", iptvOrg = "Hill.de")
        val two = sortedChannel(2, "Hill Television", iptvOrg = "Hill.de")
        listOf(one, two).forEach { data.addListing(it) }
        data.sort(one, two)
        val id = data.titleOf(1)
        data.sort(one.copy(iptvOrgChannel = null), two.copy(iptvOrgChannel = null))
        assertEquals(id, data.titleOf(1))
        assertNotEquals(id, data.titleOf(2))
    }

    @Test
    fun theNumberOfADeletedTitleIsNotUsedAgain() = runBlocking {
        val one = sortedChannel(1, "Hill TV")
        data.addListing(one)
        data.sort(one)
        val id = data.titleOf(1)
        assertEquals((1L shl 44) + 1, id)
        data.removeListing(1)
        data.sort()
        assertEquals(emptyList<Long>(), data.dao.titleIds(1))
        val two = sortedChannel(2, "Lake TV")
        data.addListing(two)
        data.sort(two)
        assertEquals((1L shl 44) + 2, data.titleOf(2))
    }

    @Test
    fun aChannelThatBecomesASeparatorLeavesItsTitle() = runBlocking {
        val one = sortedChannel(1, "Hill TV")
        val two = sortedChannel(2, "Hill TV")
        listOf(one, two).forEach { data.addListing(it) }
        data.sort(one, two)
        data.sort(one, sortedChannel(2, "#####", kind = Kind.SEPARATOR))
        assertNull(data.titleOf(2))
        assertEquals(1 shl Quality.HD.number, data.title(1).qualities)
    }

    @Test
    fun moreChannelsThanOneTransactionHoldsAreAllStored() = runBlocking {
        val channels = (1L..1_100L).map { sortedChannel(it, "Channel $it", states = listOf(BERLIN)) }
        data.database.withWriteTransaction { channels.forEach { data.addListing(it) } }
        data.sort(channels)
        assertEquals(listOf(listOf("1100", "1100")), data.rows("SELECT count(*), count(DISTINCT id) FROM title"))
        assertEquals(listOf(listOf("4400")), data.rows("SELECT count(*) FROM live"))
        assertEquals("All leave again", Written.Ok(Unit), data.sort())
        assertEquals(listOf(listOf("0")), data.rows("SELECT count(*) FROM title"))
        assertEquals(listOf(listOf("0")), data.rows("SELECT count(title_id) FROM listing"))
    }

    @Test
    fun theSameSortingTwiceChangesNoRow() = runBlocking {
        val channels = listOf(sortedChannel(1, "Hill TV", states = listOf(BERLIN), logo = "https://logos.example/h.png"), sortedChannel(2, "Lake TV"))
        channels.forEach { data.addListing(it) }
        data.sort(channels)
        // Triggers see each write, also one that changes nothing.
        data.execute("CREATE TABLE written (name TEXT)")
        for (table in listOf("title", "listing", "live", "state", "host", "id_range")) for (change in listOf("INSERT", "UPDATE", "DELETE")) {
            data.execute("CREATE TRIGGER ${table}_$change AFTER $change ON $table BEGIN INSERT INTO written VALUES ('$table'); END")
        }
        data.sort(channels)
        assertEquals(emptyList<Any>(), data.rows("SELECT * FROM written"))
    }

    // Names of states and hosts of logos

    @Test
    fun statesKeepTheirNewestName() = runBlocking {
        data.sort(sortedChannel(1, "Hill TV", states = listOf(CountryState("DE-BY", "Bayern"), BERLIN)))
        data.sort(sortedChannel(1, "Hill TV", states = listOf(BAVARIA)))
        assertEquals(listOf(listOf("DE-BE", "Berlin"), listOf("DE-BY", "Bavaria")), data.rows("SELECT code, name FROM state ORDER BY code"))
    }

    @Test
    fun theHostOfALogoIsListedOnceWithItsFirstTime() = runBlocking {
        data.execute("INSERT INTO host (name, purpose, account_id, first_seen) VALUES ('old.example', 0, 1, 5)")
        val logos = listOf("https://old.example/1.png", "https://new.example/1.png", "https://new.example/2.png", "no address", null)
        data.sort(logos.mapIndexed { index, logo -> sortedChannel(index + 1L, "Channel $index", logo = logo) })
        assertEquals(
            listOf(listOf("new.example", "0", "1", "${ChannelData.NOW}"), listOf("old.example", "0", "1", "5")),
            data.rows("SELECT name, purpose, account_id, first_seen FROM host ORDER BY name"),
        )
    }

    // Rows of live

    /** Scope, topic, place, is_main and chip of each row, sorted. */
    private suspend fun places(listing: Long) =
        data.live(listing).map { listOf(it.scope, it.topic, it.place, it.isMain, it.chip) }.sortedBy { it.toString() }

    private suspend fun store(vararg channels: SortedChannel) {
        channels.forEach { data.addListing(it) }
        data.sort(*channels)
    }

    @Test
    fun aChannelIsInItsCountryAndItsAreas() = runBlocking {
        store(sortedChannel(1, "Hill TV", country = "AT", area = "Arabic", topic = Topic.MUSIC), sortedChannel(2, "Lake TV", number = null, country = null))
        assertEquals(listOf("*", "a:Alps", "a:Arabic", "c:AT").map { listOf(it, Topic.MUSIC.number, 1L, true, null) }, places(1))
        assertEquals(listOf(listOf("*", Topic.NEWS.number, 9_999_999L, true, null)), places(2))
    }

    @Test
    fun localChannelsAreOrderedByTheNameOfTheirState() = runBlocking {
        val upperAustria = CountryState("AT-4", "Österreich ob der Enns")
        store(
            sortedChannel(1, "A", topic = Topic.LOCAL, states = listOf(HESSE, BERLIN)), sortedChannel(2, "B", topic = Topic.LOCAL, states = listOf(BAVARIA)),
            sortedChannel(3, "C", topic = Topic.LOCAL, isLocal = true), sortedChannel(4, "D", topic = Topic.LOCAL, country = "AT", states = listOf(upperAustria)),
            sortedChannel(5, "E", topic = Topic.LOCAL, states = listOf(HESSE)),
        )
        val local = Topic.LOCAL.number
        // Everything: Bavaria, Berlin, Hesse, Österreich. The first of two states by name counts.
        assertEquals(listOf(listOf("*", local, 10_000_001L, true, "DE-BE"), listOf("c:DE", local, 10_000_001L, true, "DE-BE")), places(1))
        assertEquals(listOf(listOf("*", local, 2L, true, "DE-BY"), listOf("c:DE", local, 2L, true, "DE-BY")), places(2))
        assertEquals(listOf(listOf("*", local, 9_990_000_003L, true, null), listOf("c:DE", local, 9_990_000_003L, true, null)), places(3))
        assertEquals(listOf("*" to 30_000_004L, "a:Alps" to 4L, "c:AT" to 4L).map { (scope, place) -> listOf(scope, local, place, true, "AT-4") }, places(4))
        assertEquals(listOf(listOf("*", local, 20_000_005L, true, "DE-HE"), listOf("c:DE", local, 20_000_005L, true, "DE-HE")), places(5))
    }

    @Test
    fun aLocalNewsChannelIsAlsoInLocal() = runBlocking {
        store(sortedChannel(1, "Berlin News", country = null, states = listOf(BERLIN)))
        assertEquals(
            listOf(listOf("*", Topic.LOCAL.number, 1L, false, "DE-BE"), listOf("*", Topic.NEWS.number, 1L, true, "local")), places(1),
        )
    }

    @Test
    fun chipsComeFromThemeSportAndCategory() = runBlocking {
        data.execute("INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (1, 1, 0, '77', 'c', 0)")
        store(
            sortedChannel(1, "A", country = null, topic = Topic.ALWAYS_ON, theme = "Comedy"),
            sortedChannel(2, "B", country = null, topic = Topic.SPORTS, sport = Sport.TENNIS), sortedChannel(3, "C", country = null, topic = Topic.SPORTS),
        )
        assertEquals(listOf("Comedy", "7", null), listOf(1L, 2L, 3L).map { data.live(it).single().chip })
        val other = sortedChannel(4, "D", country = null, topic = Topic.OTHER)
        data.addListing(other)
        data.execute("INSERT INTO listing_category (listing_id, category_id) VALUES (4, 1)")
        data.sort(other)
        assertEquals("77", data.live(4).single().chip)
    }

    @Test
    fun eventSlotsAreNotInAllTopicsAndEmptyOnesNowhere() = runBlocking {
        fun slot(id: Long, slot: Slot, topic: Topic, start: Long? = null) =
            sortedChannel(id, "PPV $id", country = null, kind = Kind.EVENT_SLOT, slot = slot, topic = topic, eventStart = start)
        store(
            slot(1, Slot.EVENT, Topic.EVENT_SLOT, 500), slot(2, Slot.UNNAMED, Topic.UNNAMED_SLOT),
            slot(3, Slot.EMPTY, Topic.EVENT_SLOT), slot(4, Slot.OVER, Topic.EVENT_SLOT),
        )
        assertEquals(listOf(listOf("*", Topic.EVENT_SLOT.number, 1L, false, null)), places(1))
        assertEquals(500L, data.live(1).single().eventStart)
        assertEquals(listOf(listOf("*", Topic.UNNAMED_SLOT.number, 2L, false, null)), places(2))
        assertEquals(listOf(emptyList<Any>(), emptyList()), listOf(places(3), places(4)))
    }

    @Test
    fun aChannelKeepsItsGuideWhenItMoves() = runBlocking {
        val channel = sortedChannel(1, "Hill TV", country = null, adult = true)
        store(channel)
        data.execute("INSERT INTO guide_file (id, key) VALUES (1, 'f')")
        data.execute("INSERT INTO guide_channel (id, guide_file_id, xmltv_id, names, last_refresh) VALUES (1, 1, 'a', '', 1), (2, 1, 'b', '', 1)")
        data.execute("INSERT INTO program (guide_channel_id, start, stop, title_id, refresh) VALUES (1, 0, 100, 1, 1), (1, 100, 200, 1, 1), (2, 200, 300, 1, 1)")
        data.execute(
            "INSERT INTO channel_guide (title_id, guide_channel_id, fill_guide_channel_id, fill_from, compared_at) VALUES (?, 1, 2, 200, 0)", data.titleOf(1),
        )
        data.sort(channel.copy(topic = Topic.SPORTS))
        val row = data.live(1).single()
        assertEquals(listOf(Topic.SPORTS.number, 1L, 2L, 200L, 300L, true), listOf(row.topic, row.guideChannelId, row.fillGuideChannelId, row.fillFrom, row.guideUntil, row.adult))
    }

    // A full storage

    @Test
    fun aFullStorageIsReportedAndTheSortingStaysDue() = runBlocking {
        val channels = (1L..300L).map { sortedChannel(it, "Channel $it") }
        data.database.withWriteTransaction { channels.forEach { data.addListing(it) } }
        limitFileSize(5)
        assertEquals(Written.StorageFull, data.sort(channels))
        assertTrue(sortingDue())
        limitFileSize(1_000_000)
        assertEquals(Written.Ok(Unit), data.sort(channels))
        assertFalse(sortingDue())
        assertEquals(listOf(listOf("300", "300")), data.rows("SELECT count(title_id), count(DISTINCT title_id) FROM listing"))
    }

    // The limit belongs to a connection, so it is set in a transaction, which uses the one that writes.
    private suspend fun limitFileSize(more: Int) {
        val pages = data.rows("PRAGMA page_count").single().single()!!.toInt()
        data.database.withWriteTransaction { data.execute("PRAGMA max_page_count = ${pages + more}") }
    }

    private companion object {
        val BAVARIA = CountryState("DE-BY", "Bavaria")
        val BERLIN = CountryState("DE-BE", "Berlin")
        val HESSE = CountryState("DE-HE", "Hesse")
    }
}
