package app.suprnova.core.storage

import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.sortedChannel
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import kotlin.random.Random
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Is Live TV after many small changes the same as after one sorting of the final list? */
@RunWith(AndroidJUnit4::class)
class LiveRowsRandomTest {
    private val data = ChannelData()
    private val random = Random(29)

    @After
    fun close() = data.database.close()

    // Few names, countries and channels, so that titles join and split often.
    private fun randomChannel(id: Long): SortedChannel {
        val country = listOf("DE", "AT", "FR", null).random(random)
        return sortedChannel(
            id, "Channel ${random.nextInt(60)}", number = random.nextInt(1, 200).takeIf { it > 10 }, country = country,
            topic = listOf(Topic.NEWS, Topic.LOCAL, Topic.SPORTS).random(random),
            states = List(random.nextInt(3)) { CountryState("$country-${random.nextInt(6)}", "State ${random.nextInt(6)}") }.distinctBy { it.code },
            adult = random.nextInt(10) == 0, iptvOrg = "C${random.nextInt(15)}".takeIf { random.nextInt(3) == 0 },
            suggestion = random.nextInt(5) == 0,
        )
    }

    private suspend fun change(channels: MutableMap<Long, SortedChannel>, newId: Long) {
        val some = channels.keys.randomOrNull(random)
        when {
            some == null || random.nextInt(3) == 0 -> randomChannel(newId).let { channels[newId] = it; data.addListing(it) }
            random.nextInt(3) == 0 -> { channels.remove(some); data.removeListing(some) }
            random.nextInt(4) == 0 -> data.titleOf(some)?.let { giveGuide(it) }
            else -> channels[some] = randomChannel(some)
        }
    }

    private suspend fun giveGuide(title: Long) {
        data.execute("DELETE FROM channel_guide WHERE title_id = ?", title)
        data.execute("INSERT INTO channel_guide (title_id, guide_channel_id, compared_at) VALUES (?, ?, 0)", title, random.nextInt(1, 4))
    }

    private suspend fun live() = data.rows(
        """SELECT title_id, scope, topic, place, is_main, adult, chip, event_start, guide_channel_id, guide_until, fill_guide_channel_id, fill_from
           FROM live ORDER BY title_id, scope, topic""",
    )

    @Test
    fun aThousandChangesGiveTheRowsOfACalculationFromTheStart() = runBlocking {
        data.createAccount()
        data.execute("INSERT INTO guide_file (id, key) VALUES (1, 'f')")
        for (id in 1..3) {
            data.execute("INSERT INTO guide_channel (id, guide_file_id, xmltv_id, names, last_refresh) VALUES (?, 1, ?, '', 1)", id, "g$id")
            data.execute("INSERT INTO program (guide_channel_id, start, stop, title_id, refresh) VALUES (?, 0, ?, 1, 1)", id, id * 100)
        }
        val channels = mutableMapOf<Long, SortedChannel>()
        var newId = 0L
        repeat(200) {
            repeat(5) { change(channels, ++newId) }
            assertEquals(Written.Ok(Unit), data.sort(channels.values.toList()))
        }
        val afterChanges = live()
        assertTrue("${afterChanges.size} rows are too few to say something", afterChanges.size > 200)
        data.database.withWriteTransaction { data.execute("DELETE FROM live") }
        data.sort(channels.values.toList())
        assertEquals(live(), afterChanges)
    }
}
