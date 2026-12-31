package app.suprnova.core.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.sortedChannel
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Sport
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelData.Companion.NOW
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import java.time.ZonedDateTime

private const val HOUR = 3600L

/** Do the screens and the player get the right channels, programs, chips and neighbors, and does every query use an index? */
@RunWith(AndroidJUnit4::class)
class RealLiveStoreTest {
    private val driver = RecordingDriver()
    private val data = ChannelData(driver = driver)
    private var zone = ZoneId.of("UTC")
    private val store = RealLiveStore(data.database, Dispatchers.Default) { zone }
    private val account = data.account
    private val profile = ProfileId(1)
    private val filter = Filter(profile, showsAdult = false, kidsOnly = false, ageLimit = null)
    private val germany = Scope.Country("DE")
    private val austria = Scope.Country("AT")
    private val both = listOf(germany, Scope.Area("Alps"), austria)

    @Before
    fun create() = runBlocking {
        data.createAccount()
        data.execute("INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)")
    }

    @After
    fun close() = data.database.close()

    private fun news(listing: Long, country: String = "DE", area: String? = null) =
        sortedChannel(listing, "Channel $listing", country = country, area = area)

    private suspend fun load(vararg channels: SortedChannel, guideIds: Map<Long, String> = emptyMap()) {
        channels.forEach { data.addListing(it, guideId = guideIds[it.clean.raw.listing.value]) }
        data.sort(channels.toList())
    }

    private suspend fun id(listing: Long) = TitleId(data.titleOf(listing)!!)

    private fun request(list: ChannelList, onlyWithGuide: Boolean = false, after: PageKey? = null, backward: Boolean = false, now: Long = NOW) =
        PageRequest(account, OpenList(list, onlyWithGuide), after, now - HOUR, now + 2 * HOUR, now, backward)

    private suspend fun names(list: ChannelList, onlyWithGuide: Boolean = false) =
        store.page(filter, request(list, onlyWithGuide)).rows.map { it.channel.name }

    private suspend fun neighbor(list: ChannelList, from: TitleId, step: Int) =
        store.neighbor(filter, account, OpenList(list, false), NOW, from, step)

    private suspend fun guide(listing: Long, channel: Long, until: Long = NOW + 48 * HOUR) {
        data.execute("INSERT OR IGNORE INTO guide_file (id, key) VALUES (1, 'file')")
        data.execute("INSERT OR IGNORE INTO guide_channel (id, guide_file_id, xmltv_id, names, last_refresh) VALUES (?, 1, ?, 'g', 1)", channel, channel)
        data.execute("UPDATE live SET guide_channel_id = ?, guide_until = ? WHERE title_id = ?", channel, until, id(listing).value)
    }

    private var programs = 0L

    private suspend fun program(channel: Long, start: Long, stop: Long, sport: Sport? = null, adult: Boolean = false) {
        val number = ++programs
        data.execute("INSERT INTO program_title (id, name) VALUES (?, ?)", number, "Program $number")
        data.execute("INSERT INTO program_description (id, text) VALUES (?, 'About it')", number)
        data.execute(
            "INSERT INTO program (id, guide_channel_id, start, stop, title_id, description_id, refresh, adult) VALUES (?, ?, ?, ?, ?, ?, 1, ?)",
            number, channel, start, stop, number, number, if (adult) 1 else 0,
        )
        if (sport != null) {
            data.execute(
                "INSERT INTO sport_program (program_id, guide_channel_id, start, stop, sport) VALUES (?, ?, ?, ?, ?)",
                number, channel, start, stop, sport.number,
            )
        }
    }

    private suspend fun favorite(saved: Long, listing: Long?, position: Int, name: String = "Saved $saved") {
        data.execute(
            "INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name, title_id) VALUES (?, 1, 0, ?, ?, ?, ?)",
            saved, saved, name, name, listing?.let { id(it).value },
        )
        data.execute("INSERT INTO favorite (profile_id, saved_entry_id, position) VALUES (1, ?, ?)", saved, position)
    }

    private suspend fun watched(saved: Long, listing: Long, at: Long) {
        data.execute(
            "INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name, title_id) VALUES (?, 1, 0, ?, 'r', 'n', ?)",
            saved, saved, id(listing).value,
        )
        data.execute("INSERT INTO history (profile_id, saved_entry_id, watched_at) VALUES (1, ?, ?)", saved, at)
    }

    // Pages

    @Test
    fun aPageHasTheChannelCardAndItsPrograms() = runBlocking {
        data.execute("INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (1, 1, 0, '10', 'News DE', 0)")
        data.addListing(sortedChannel(1, "Hill News", number = 4))
        data.addListing(sortedChannel(2, "Hill News", number = 9, quality = Quality.UHD_4K))
        data.execute("INSERT INTO listing_category (listing_id, category_id) VALUES (1, 1)")
        data.sort(sortedChannel(1, "Hill News", number = 4), sortedChannel(2, "Hill News", number = 9, quality = Quality.UHD_4K))
        guide(1, channel = 7)
        program(7, NOW - HOUR / 2, NOW + HOUR / 2)
        program(7, NOW + 5 * HOUR, NOW + 6 * HOUR)
        val row = store.page(filter, request(ChannelList.InTopic(listOf(germany), Topic.NEWS))).rows.single()
        with(row.channel) {
            assertEquals(listOf("Hill News", 4, "News DE", Quality.UHD_4K, false), listOf(name, number, category, quality, isFavorite))
            assertEquals("HN", logo.letters)
            assertEquals(listOf(1L, 2L), listings.map { it.providerId })
        }
        assertEquals(listOf(GridProgram(NOW - HOUR / 2, NOW + HOUR / 2, "Program 1", "About it", null, false, false)), row.programs)
        assertTrue(row.hasGuide)
        assertTrue(row.timesChecked)
    }

    @Test
    fun aLockedProgramHasNoNameAndNoDescription() = runBlocking {
        load(news(1))
        guide(1, channel = 7)
        program(7, NOW, NOW + HOUR, adult = true)
        val program = store.page(filter, request(ChannelList.All(listOf(germany)))).rows.single().programs.single()
        assertEquals(listOf(null, null, true), listOf(program.name, program.description, program.locked))
    }

    @Test
    fun aWindowAfterTheGuideEndsUsesTheGuideThatFillsIt() = runBlocking {
        load(news(1))
        guide(1, channel = 7)
        guide(1, channel = 8)
        data.execute("UPDATE live SET guide_channel_id = 7, fill_guide_channel_id = 8, fill_from = ?", NOW - HOUR)
        program(7, NOW, NOW + HOUR)
        program(8, NOW, NOW + HOUR)
        val list = ChannelList.All(listOf(germany))
        assertEquals("Program 2", store.page(filter, request(list)).rows.single().programs.single().name)
    }

    @Test
    fun pagesGoForwardAndBackThroughTheRegions() = runBlocking {
        load(*(1L..40).map { news(it) }.toTypedArray(), *(41L..70).map { news(it, "AT") }.toTypedArray())
        val list = ChannelList.InTopic(listOf(germany, austria), Topic.NEWS)
        val first = store.page(filter, request(list))
        val second = store.page(filter, request(list, after = first.next))
        val third = store.page(filter, request(list, after = second.next))
        assertNull(first.previous)
        assertNull(third.next)
        val expected = (1L..40).map { "Channel $it" }.sorted() + (41L..70).map { "Channel $it" }.sorted()
        assertEquals(expected, (first.rows + second.rows + third.rows).map { it.channel.name })
        val back = store.page(filter, request(list, after = third.previous, backward = true))
        assertEquals(second.rows, back.rows)
        assertEquals(second.next, back.next)
    }

    @Test
    fun onlyWithGuideLeavesOutChannelsWithoutOne() = runBlocking {
        load(news(1), news(2))
        guide(2, channel = 7)
        assertEquals(listOf("Channel 2"), names(ChannelList.All(listOf(germany)), onlyWithGuide = true))
        assertEquals(listOf("Channel 1", "Channel 2"), names(ChannelList.All(listOf(germany))))
    }

    @Test
    fun channelsAreAlphabeticalWithinEachTopic() = runBlocking {
        load(
            sortedChannel(1, "Zulu", number = 1, topic = Topic.NEWS),
            sortedChannel(2, "Alpha", number = 2, topic = Topic.NEWS),
            sortedChannel(3, "Bravo", number = 3, topic = Topic.SPORTS),
        )

        assertEquals(listOf("Alpha", "Zulu"), names(ChannelList.InTopic(listOf(germany), Topic.NEWS)))
        assertEquals(listOf("Bravo"), names(ChannelList.InTopic(listOf(germany), Topic.SPORTS)))
    }

    // Lists that share channels

    @Test
    fun topicsFactsFindNeighborAndPageAgreeWhenRegionsShareChannels() = runBlocking {
        load(news(1), news(2, "AT"), news(3), news(4, "CH"), news(5, "AT"))
        guide(3, channel = 7)
        for (list in listOf(ChannelList.InTopic(both, Topic.NEWS), ChannelList.All(both))) {
            val rows = store.page(filter, request(list)).rows
            val titles = rows.map { it.channel.title }
            // Germany, then what the Alps add, then nothing that Austria adds.
            assertEquals(listOf("Channel 1", "Channel 3", "Channel 2", "Channel 4", "Channel 5"), rows.map { it.channel.name })
            assertEquals(5, store.topics(filter, account, both).first().single { it.list == list }.channels)
            val facts = store.facts(filter, account, list, NOW)
            assertEquals(listOf(5, 1), listOf(facts.channels, facts.withGuide))
            titles.forEachIndexed { row, title ->
                val place = store.find(filter, request(list), title)!!
                assertEquals(row, place.row)
                assertEquals(rows.drop(row).map { it.channel }, store.page(filter, request(list, after = place.before)).rows.map { it.channel })
                assertEquals(titles[(row + 1) % titles.size], neighbor(list, title, 1))
                assertEquals(titles[(row + titles.size - 1) % titles.size], neighbor(list, title, -1))
            }
        }
    }

    @Test
    fun allTopicsListsALocalNewsChannelOnceAndLocalNamesItsState() = runBlocking {
        data.execute("INSERT INTO state (code, name) VALUES ('DE-BY', 'Bavaria')")
        load(sortedChannel(1, "Town", states = listOf(CountryState("DE-BY", "Bavaria"))))
        assertEquals(listOf("Town"), names(ChannelList.All(listOf(germany))))
        val local = store.page(filter, request(ChannelList.InTopic(listOf(germany), Topic.LOCAL))).rows.single()
        assertEquals("Bavaria", local.state)
        assertNull(store.page(filter, request(ChannelList.InTopic(listOf(germany), Topic.NEWS))).rows.single().state)
    }

    // Neighbor

    @Test
    fun neighborFromOutsideTheListGivesTheFirstOrTheLastChannel() = runBlocking {
        load(news(1), news(2), news(3), news(4, "AT"))
        val list = ChannelList.InTopic(listOf(germany), Topic.NEWS)
        assertEquals(id(1), neighbor(list, id(4), 1))
        assertEquals(id(3), neighbor(list, id(4), -1))
        assertNull(store.find(filter, request(list), id(4)))
        assertNull(neighbor(ChannelList.InTopic(listOf(austria), Topic.NEWS), id(4), 1))
    }

    // Favorites and recently watched

    @Test
    fun favoritesKeepTheirOrderAndShowAChannelThatIsGone() = runBlocking {
        load(news(1), news(2))
        favorite(10, listing = 2, position = 0)
        favorite(11, listing = null, position = 1, name = "Old Station")
        favorite(12, listing = 1, position = 2)
        favorite(13, listing = 2, position = 3)
        val list = ChannelList.Favorites(profile)
        val rows = store.page(filter, request(list)).rows
        assertEquals(listOf("Channel 2", "Old Station", "Channel 1"), rows.map { it.channel.name })
        assertEquals(listOf(10L, 11L, 12L), rows.map { it.channel.savedEntry })
        assertEquals(listOf(TitleId(-11), true), listOf(rows[1].channel.title, rows[1].channel.isGone))
        assertEquals(1, store.find(filter, request(list), TitleId(-11))!!.row)
        assertEquals(3, store.facts(filter, account, list, NOW).channels)
        // A channel that is gone cannot play.
        assertEquals(id(1), neighbor(list, id(2), 1))
        assertEquals(id(1), neighbor(list, id(2), -1))
    }

    @Test
    fun recentlyWatchedHasTheLatestFirstAndEachChannelOnce() = runBlocking {
        load(news(1), news(2))
        watched(10, listing = 1, at = 100)
        watched(11, listing = 2, at = 200)
        watched(12, listing = 1, at = 300)
        val list = ChannelList.Recent(profile)
        assertEquals(listOf("Channel 1", "Channel 2"), names(list))
        assertEquals(1, store.find(filter, request(list), id(2))!!.row)
        assertEquals(id(2), neighbor(list, id(1), 1))
    }

    // Adult channels

    @Test
    fun anAdultChannelNeverAppears() = runBlocking {
        load(news(1), sortedChannel(2, "Night", number = 2, adult = true, topic = Topic.SPORTS, sport = Sport.BOXING))
        val night = id(2)
        guide(2, channel = 7)
        program(7, NOW, NOW + HOUR, sport = Sport.GOLF)
        favorite(10, listing = 2, position = 0)
        watched(11, listing = 2, at = 1)
        val scopes = listOf(germany)
        assertEquals(listOf(ScopeCount(Scope.Everything, 1), ScopeCount(germany, 1)), store.scopes(filter, account).first())
        assertEquals(
            listOf(ChannelList.All(scopes), ChannelList.InTopic(scopes, Topic.NEWS)),
            store.topics(filter, account, scopes).first().map { it.list },
        )
        val lists = listOf(
            ChannelList.All(scopes), ChannelList.InTopic(scopes, Topic.SPORTS), ChannelList.Favorites(profile), ChannelList.Recent(profile),
        )
        for (list in lists) {
            assertFalse(names(list).contains("Night"))
            assertNull(store.find(filter, request(list), night))
        }
        assertEquals(0, store.facts(filter, account, ChannelList.InTopic(scopes, Topic.SPORTS), NOW).channels)
        assertEquals(emptyList<Chip>(), store.chips(filter, account, scopes, Topic.SPORTS, NOW))
        assertNull(store.channelToPlay(filter, night, NOW))
        assertNull(store.channelByNumber(filter, account, 2))
        assertNull(neighbor(ChannelList.All(scopes), id(1), 1))
    }

    // Chips

    @Test
    fun aSportCountsUntilMidnightAlsoOnTheDayTheClockChanges() = runBlocking {
        zone = ZoneId.of("Europe/Berlin")
        // Summer time starts on 2027-03-28, so this day has 23 hours.
        val morning = ZonedDateTime.of(2027, 3, 28, 1, 0, 0, 0, zone).toEpochSecond()
        val midnight = ZonedDateTime.of(2027, 3, 29, 0, 0, 0, 0, zone).toEpochSecond()
        assertEquals(22 * HOUR, midnight - morning)
        load(sortedChannel(1, "Court", topic = Topic.SPORTS), sortedChannel(2, "Ring", topic = Topic.SPORTS))
        guide(1, channel = 7, until = midnight + 24 * HOUR)
        guide(2, channel = 8, until = midnight + 24 * HOUR)
        program(7, midnight - HOUR / 2, midnight, sport = Sport.TENNIS)
        program(8, midnight, midnight + HOUR, sport = Sport.GOLF)
        assertEquals(listOf(Chip.OfSport(Sport.TENNIS)), store.chips(filter, account, listOf(germany), Topic.SPORTS, morning))
        val tennis = ChannelList.InTopic(listOf(germany), Topic.SPORTS, Chip.OfSport(Sport.TENNIS))
        assertEquals(listOf("Court"), store.page(filter, request(tennis, now = morning)).rows.map { it.channel.name })
        val golf = tennis.copy(chip = Chip.OfSport(Sport.GOLF))
        assertEquals(0, store.facts(filter, account, golf, morning).channels)
    }

    @Test
    fun sportChipsCountNamesProgramsAndEventSlotsTheMostFirst() = runBlocking {
        load(
            sortedChannel(1, "Golf One", topic = Topic.SPORTS, sport = Sport.GOLF),
            sortedChannel(2, "Arena", topic = Topic.SPORTS),
            sortedChannel(3, "Event", topic = Topic.EVENT_SLOT, slot = Slot.EVENT, eventStart = NOW, sport = Sport.DARTS),
            sortedChannel(4, "Feed 4", topic = Topic.UNNAMED_SLOT, slot = Slot.UNNAMED, sport = Sport.GOLF),
        )
        guide(2, channel = 7)
        program(7, NOW, NOW + 60, sport = Sport.GOLF)
        val scopes = listOf(germany)
        assertEquals(
            listOf(Chip.OfSport(Sport.GOLF), Chip.OfSport(Sport.DARTS)),
            store.chips(filter, account, scopes, Topic.SPORTS, NOW),
        )
        val sports = ChannelList.InTopic(scopes, Topic.SPORTS)
        assertEquals(1, store.facts(filter, account, sports, NOW).unnamedSlots)
        assertEquals(0, store.facts(filter, account, sports.copy(chip = Chip.OfSport(Sport.DARTS)), NOW).unnamedSlots)
    }

    @Test
    fun eachTopicHasItsChips() = runBlocking {
        data.execute("INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES (1, 1, 0, '10', 'Mixed', 0)")
        val odd = sortedChannel(5, "Odd", topic = Topic.OTHER)
        data.addListing(odd)
        data.execute("INSERT INTO listing_category (listing_id, category_id) VALUES (5, 1)")
        val others = listOf(
            sortedChannel(1, "Films", topic = Topic.MOVIES),
            sortedChannel(2, "Crime all day", topic = Topic.ALWAYS_ON, theme = "Crime", alwaysOnTopic = Topic.MOVIES),
            sortedChannel(3, "Town News", isLocal = true),
            sortedChannel(4, "Films AT", topic = Topic.MOVIES, country = "AT"),
        )
        others.forEach { data.addListing(it) }
        data.sort(others + odd)
        val everywhere = listOf(Scope.Everything)
        suspend fun chips(topic: Topic?) = store.chips(filter, account, everywhere, topic, NOW)
        // The most channels first. As many: by code.
        val countries = listOf(Chip.OfCountry("DE"), Chip.OfCountry("AT"))
        assertEquals(listOf(Chip.AlwaysOn, Chip.OfCountry("AT"), Chip.OfCountry("DE")), chips(Topic.MOVIES))
        assertEquals(listOf(Chip.LocalNews), chips(Topic.NEWS))
        assertEquals(listOf(Chip.Theme("Crime")), chips(Topic.ALWAYS_ON))
        assertEquals(listOf(Chip.ProviderCategory("10", "Mixed")), chips(Topic.OTHER))
        assertEquals(countries, chips(null))
        val movies = ChannelList.InTopic(everywhere, Topic.MOVIES)
        assertEquals(listOf("Crime all day"), names(movies.copy(chip = Chip.AlwaysOn)))
        assertEquals(listOf("Films AT"), names(movies.copy(chip = Chip.OfCountry("AT"))))
        assertEquals(listOf("Films AT"), names(ChannelList.All(everywhere, Chip.OfCountry("AT"))))
        assertEquals(listOf("Town News"), names(ChannelList.InTopic(everywhere, Topic.NEWS, Chip.LocalNews)))
        assertEquals(listOf("Crime all day"), names(ChannelList.InTopic(everywhere, Topic.ALWAYS_ON, Chip.Theme("Crime"))))
        assertEquals(listOf("Odd"), names(ChannelList.InTopic(everywhere, Topic.OTHER, Chip.ProviderCategory("10", "Mixed"))))
    }

    @Test
    fun statesShowAsChipsOnlyWithEnoughLocalChannels() = runBlocking {
        data.execute("INSERT INTO state (code, name) VALUES ('DE-BY', 'Bavaria'), ('DE-BE', 'Berlin')")
        val bavaria = CountryState("DE-BY", "Bavaria")
        val berlin = CountryState("DE-BE", "Berlin")
        val channels = (1L..40).map { sortedChannel(it, "Town $it", states = listOf(if (it % 2 == 0L) berlin else bavaria)) }
        load(*channels.toTypedArray())
        assertEquals(listOf(Chip.State(bavaria), Chip.State(berlin)), store.chips(filter, account, listOf(germany), Topic.LOCAL, NOW))
        assertEquals(20, store.facts(filter, account, ChannelList.InTopic(listOf(germany), Topic.LOCAL, Chip.State(berlin)), NOW).channels)
        data.execute("DELETE FROM live WHERE title_id = ?", id(1).value)
        assertEquals(emptyList<Chip>(), store.chips(filter, account, listOf(germany), Topic.LOCAL, NOW))
    }

    // Player

    @Test
    fun theChannelToPlayTellsItsFormatAndWhenToAskAgain() = runBlocking {
        load(news(1))
        guide(1, channel = 7)
        program(7, NOW - HOUR, NOW + 60, adult = true)
        program(7, NOW + 60, NOW + HOUR)
        val locked = store.channelToPlay(filter, id(1), NOW)!!
        assertEquals(listOf(StreamFormat.TS, true, NOW + 60, false), listOf(locked.format, locked.lockedNow, locked.askAgainAt, locked.isRadio))
        data.execute("UPDATE account SET allows_ts = 0")
        val after = store.channelToPlay(filter, id(1), NOW + 60)!!
        assertEquals(listOf(StreamFormat.HLS, false, NOW + HOUR), listOf(after.format, after.lockedNow, after.askAgainAt))
        assertNull(store.channelToPlay(filter, TitleId(999), NOW))
    }

    @Test
    fun aNumberGivesTheFirstChannelInAllTopics() = runBlocking {
        load(sortedChannel(1, "Late", number = 5, topic = Topic.RADIO), sortedChannel(2, "Early", number = 5, topic = Topic.NEWS))
        assertEquals(id(2), store.channelByNumber(filter, account, 5))
        assertTrue(store.channelToPlay(filter, id(1), NOW)!!.isRadio)
        assertNull(store.channelByNumber(filter, account, 6))
    }

    // Speed

    @Test
    fun everyQueryUsesAnIndex() = runBlocking {
        data.execute("INSERT INTO state (code, name) VALUES ('DE-BY', 'Bavaria')")
        load(*(1L..45).map { sortedChannel(it, "Town $it", states = listOf(CountryState("DE-BY", "Bavaria"))) }.toTypedArray())
        favorite(100, listing = 1, position = 0)
        favorite(101, listing = null, position = 1)
        watched(102, listing = 2, at = 1)
        driver.statements.clear()
        askEverything()
        val asked = driver.statements.filter { it.trimStart().startsWith("SELECT") && "room_table_modification" !in it }
        assertTrue(asked.size > 20)
        // Android's driver cannot run EXPLAIN, so Android's own class reads the plans.
        val path = ApplicationProvider.getApplicationContext<Context>().getDatabasePath(AppDatabase.NAME).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { database ->
            for (sql in asked) {
                val plan = database.rawQuery("EXPLAIN QUERY PLAN $sql", null).use { rows ->
                    buildList { while (rows.moveToNext()) add(rows.getString(rows.columnCount - 1)) }
                }
                // A scan of a table without an index is what gets slow.
                val scans = plan.filter { it.startsWith("SCAN") && "USING" !in it && "SUBQUERY" !in it.uppercase() && "CONSTANT" !in it }
                assertEquals("$sql\n${plan.joinToString("\n")}", emptyList<String>(), scans)
            }
        }
    }

    /** Every function with every kind of list and chip. */
    private suspend fun askEverything() {
        val scopes = listOf(germany, austria)
        val chips = listOf(
            Chip.OfSport(Sport.GOLF), Chip.LocalNews, Chip.AlwaysOn, Chip.State(CountryState("DE-BY", "Bavaria")), Chip.Theme("Crime"),
            Chip.ProviderCategory("10", "Mixed"), Chip.OfCountry("DE"),
        )
        val lists = chips.map { ChannelList.InTopic(scopes, Topic.MOVIES, it) } + ChannelList.InTopic(scopes, Topic.LOCAL) +
            ChannelList.All(scopes) + ChannelList.All(scopes, Chip.OfCountry("DE")) + ChannelList.Favorites(profile) + ChannelList.Recent(profile)
        store.scopes(filter, account).first()
        store.topics(filter, account, scopes).first()
        store.channelByNumber(filter, account, 1)
        store.channelToPlay(filter, id(1), NOW)
        (listOf(null) + Topic.entries).forEach { store.chips(filter, account, scopes, it, NOW) }
        for (list in lists + ChannelList.InTopic(scopes, Topic.SPORTS)) {
            store.facts(filter, account, list, NOW)
            for (onlyWithGuide in listOf(false, true)) {
                val key = PageKey(0, Topic.LOCAL.number, 1, id(1).value)
                store.page(filter, request(list, onlyWithGuide))
                store.page(filter, request(list, onlyWithGuide, after = key))
                store.page(filter, request(list, onlyWithGuide, after = key, backward = true))
                store.find(filter, request(list, onlyWithGuide), id(1))
                store.neighbor(filter, account, OpenList(list, onlyWithGuide), NOW, id(1), 1)
            }
        }
    }
}
