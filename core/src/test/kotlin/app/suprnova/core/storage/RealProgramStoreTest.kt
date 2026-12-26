package app.suprnova.core.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.sortedChannel
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Slot
import app.suprnova.core.common.Sport
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelData.Companion.NOW
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val HOUR = 3600L

/** Do the schedule, now and next and the events come out right, and does every query use an index? */
@RunWith(AndroidJUnit4::class)
class RealProgramStoreTest {
    private val driver = RecordingDriver()
    private val data = ChannelData(driver = driver)
    private val zone = { ZoneId.of("UTC") }
    private val store = RealProgramStore(data.database, RealLiveStore(data.database, Dispatchers.Default, zone), Dispatchers.Default, zone)
    private val account = data.account
    private val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = 12)
    private val scopes = listOf(Scope.Everything, Scope.Country("DE"))

    // NOW is 08:00 in UTC.
    private val midnight = NOW + 16 * HOUR

    @Before
    fun create() = runBlocking {
        data.createAccount()
        data.execute("INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)")
        data.execute("INSERT INTO guide_file (id, key) VALUES (1, 'file')")
        for (channel in 7..9) {
            data.execute("INSERT INTO guide_channel (id, guide_file_id, xmltv_id, names, last_refresh) VALUES (?, 1, ?, 'g', 1)", channel, channel)
        }
    }

    @After
    fun close() = data.database.close()

    private suspend fun load(vararg channels: SortedChannel) {
        channels.forEach { data.addListing(it) }
        data.sort(channels.toList())
    }

    private suspend fun id(listing: Long) = TitleId(data.titleOf(listing)!!)

    private suspend fun guide(listing: Long, main: Long, fill: Long? = null, fillFrom: Long? = null) =
        data.execute(
            "UPDATE live SET guide_channel_id = ?, fill_guide_channel_id = ?, fill_from = ?, guide_until = ? WHERE title_id = ?",
            main, fill, fillFrom, NOW + 48 * HOUR, id(listing).value,
        )

    private var programs = 0L

    private suspend fun program(
        channel: Long, start: Long, stop: Long, name: String, match: Boolean = false, sport: Sport? = null,
        adult: Boolean = false, age: Int? = null,
    ) {
        val number = ++programs
        data.execute("INSERT INTO program_title (id, name) VALUES (?, ?)", number, name)
        data.execute("INSERT INTO program_description (id, text) VALUES (?, 'About it')", number)
        data.execute(
            """INSERT INTO program (id, guide_channel_id, start, stop, title_id, description_id, refresh, is_match, genre, adult, age)
               VALUES (?, ?, ?, ?, ?, ?, 1, ?, 'Genre', ?, ?)""",
            number, channel, start, stop, number, number, if (match) 1 else 0, if (adult) 1 else 0, age,
        )
        if (match || sport != null) {
            data.execute(
                "INSERT INTO sport_program (program_id, guide_channel_id, start, stop, sport, is_match) VALUES (?, ?, ?, ?, ?, ?)",
                number, channel, start, stop, sport?.number ?: 0, if (match) 1 else 0,
            )
        }
    }

    @Test
    fun theGuideChannelChangesAtFillFrom() = runBlocking {
        load(sortedChannel(1, "News"))
        guide(1, main = 7, fill = 8, fillFrom = NOW + 2 * HOUR)
        program(7, NOW - HOUR, NOW + HOUR, "Own now")
        program(7, NOW + HOUR, NOW + 2 * HOUR, "Own next")
        program(7, NOW + 2 * HOUR, NOW + 3 * HOUR, "Own late")
        program(8, NOW + HOUR, NOW + 2 * HOUR, "Fill early")
        program(8, NOW + 2 * HOUR, NOW + 3 * HOUR, "Fill late")
        program(8, NOW + 3 * HOUR, NOW + 4 * HOUR, "Fill later")

        suspend fun names(from: Long) = store.schedule(filter, id(1), from).programs.map { it.name }
        assertEquals(listOf("Own now", "Own next", "Fill late", "Fill later"), names(NOW))
        assertEquals(listOf("Fill late", "Fill later"), names(NOW + 2 * HOUR))
        val atChange = store.nowAndNext(filter, id(1), NOW + HOUR)
        assertEquals(listOf("Own next", "Fill late"), listOf(atChange.now?.name, atChange.next?.name))
    }

    @Test
    fun aLockedProgramHasNoName() = runBlocking {
        load(sortedChannel(1, "News"))
        guide(1, main = 7)
        program(7, NOW, NOW + HOUR, "Night", adult = true)
        program(7, NOW + HOUR, NOW + 2 * HOUR, "Grown", age = 16)
        program(7, NOW + 2 * HOUR, NOW + 3 * HOUR, "Family", age = 12)

        val schedule = store.schedule(filter, id(1), NOW).programs
        assertEquals(listOf(null, null, "Family"), schedule.map { it.name })
        assertEquals(listOf(true, true, false), schedule.map { it.locked })
        assertEquals(listOf(null, null), listOf(schedule[0].description, schedule[0].genre))
        val nowNext = store.nowAndNext(filter, id(1), NOW)
        assertEquals(listOf(null, null), listOf(nowNext.now?.name, nowNext.next?.name))
    }

    @Test
    fun aChannelWithoutAGuideOrWithAGapHasNoProgramNow() = runBlocking {
        load(sortedChannel(1, "News"), sortedChannel(2, "Quiet"))
        guide(1, main = 7)
        program(7, NOW + HOUR, NOW + 2 * HOUR, "Later")
        data.execute("INSERT INTO channel_guide (title_id, guide_channel_id, times_checked, compared_at) VALUES (?, 7, 0, 0)", id(1).value)

        val gap = store.nowAndNext(filter, id(1), NOW)
        assertEquals(listOf(null, "Later"), listOf(gap.now?.name, gap.next?.name))
        assertEquals(false, store.schedule(filter, id(1), NOW).timesChecked)
        assertEquals(NowNext(null, null), store.nowAndNext(filter, id(2), NOW))
        assertEquals(Schedule(emptyList(), true), store.schedule(filter, id(2), NOW))
    }

    @Test
    fun eventsAreTheMatchesAndSlotsUntilMidnightByStart() = runBlocking {
        load(
            sortedChannel(1, "Arena", topic = Topic.SPORTS),
            sortedChannel(2, "Fight 20:00", topic = Topic.EVENT_SLOT, slot = Slot.EVENT, eventStart = NOW + 12 * HOUR, sport = Sport.BOXING),
            sortedChannel(3, "Live A vs B", topic = Topic.EVENT_SLOT, slot = Slot.EVENT),
            sortedChannel(4, "Old", topic = Topic.EVENT_SLOT, slot = Slot.EVENT, eventStart = NOW - 24 * HOUR),
            sortedChannel(5, "News"),
        )
        guide(1, main = 7, fill = 8, fillFrom = NOW + 4 * HOUR)
        guide(5, main = 9)
        program(7, NOW - 2 * HOUR, NOW - HOUR, "Over", match = true, sport = Sport.GOLF)
        program(7, NOW - HOUR, NOW + HOUR, "Running", match = true, sport = Sport.GOLF)
        program(7, NOW + HOUR, NOW + 2 * HOUR, "Talk", sport = Sport.GOLF)
        program(7, NOW + 2 * HOUR, NOW + 3 * HOUR, "Grown", match = true, age = 18)
        program(7, NOW + 5 * HOUR, NOW + 6 * HOUR, "Replaced", match = true)
        program(8, NOW + 5 * HOUR, NOW + 6 * HOUR, "Filled", match = true)
        program(8, midnight, midnight + HOUR, "Tomorrow", match = true)
        program(9, NOW, NOW + HOUR, "Not sports", match = true)

        val events = store.events(filter, account, scopes, NOW, null)
        assertEquals(listOf("Running", "Filled", "Fight 20:00", "Live A vs B"), events.map { it.name })
        assertEquals(listOf("Arena", "Arena", "Fight 20:00", "Live A vs B"), events.map { it.channel.name })
        assertEquals(listOf(NOW - HOUR, NOW + 5 * HOUR, NOW + 12 * HOUR, null), events.map { it.start })
        assertEquals(listOf(NOW + HOUR, NOW + 6 * HOUR, null, null), events.map { it.stop })
        assertEquals(listOf(Sport.GOLF, null, Sport.BOXING, null), events.map { it.sport })
        assertEquals(listOf("Running"), store.events(filter, account, scopes, NOW, Sport.GOLF).map { it.name })
        assertEquals(listOf("Fight 20:00"), store.events(filter, account, scopes, NOW, Sport.BOXING).map { it.name })
    }

    @Test
    fun thereAreNoMoreEventsThanTheLimit() = runBlocking {
        load(sortedChannel(1, "Arena", topic = Topic.SPORTS))
        guide(1, main = 7)
        repeat(60) { program(7, NOW + it * 60, NOW + (it + 1) * 60, "Match $it", match = true) }
        assertEquals((0..49).map { "Match $it" }, store.events(filter, account, scopes, NOW, null).map { it.name })
    }

    @Test
    fun everyQueryUsesAnIndex() = runBlocking {
        load(sortedChannel(1, "Arena", topic = Topic.SPORTS))
        guide(1, main = 7, fill = 8, fillFrom = NOW + HOUR)
        driver.statements.clear()
        store.events(filter, account, scopes, NOW, Sport.GOLF)
        store.schedule(filter, id(1), NOW)
        store.nowAndNext(filter, id(1), NOW + 2 * HOUR)
        val asked = driver.statements.filter { it.trimStart().startsWith("SELECT") && "room_table_modification" !in it }
        assertTrue(asked.any { "sport_program" in it })
        assertTrue(asked.any { "program_description" in it })
        // Android's driver cannot run EXPLAIN, so Android's own class reads the plans.
        val path = ApplicationProvider.getApplicationContext<Context>().getDatabasePath(AppDatabase.NAME).path
        SQLiteDatabase.openDatabase(path, null, SQLiteDatabase.OPEN_READWRITE).use { database ->
            for (sql in asked) {
                val plan = database.rawQuery("EXPLAIN QUERY PLAN $sql", null).use { rows ->
                    buildList { while (rows.moveToNext()) add(rows.getString(rows.columnCount - 1)) }
                }
                // A scan of a table without an index is what gets slow. The last step of the events sorts its own result.
                val scans = plan.filter { it.startsWith("SCAN") && "USING" !in it && "SUBQUERY" !in it.uppercase() && "CONSTANT" !in it }
                assertEquals("$sql\n${plan.joinToString("\n")}", emptyList<String>(), scans)
            }
        }
    }
}
