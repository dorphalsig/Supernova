package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId

/** Is one page read in under 100 ms with 57,500 channels and 1 million programs? Runs on the emulator, with the app's SQLite. */
@RunWith(AndroidJUnit4::class)
class LiveStoreDeviceSpeedTest {
    @Test
    fun aPageIsReadInUnderAHundredMilliseconds() = runBlocking {
        val database = AppDatabase.open(ApplicationProvider.getApplicationContext<Context>())
        database.useWriterConnection { connection -> LargeCatalog.statements.forEach { sql -> connection.usePrepared(sql) { it.step() } } }
        val store = RealLiveStore(database, Dispatchers.Default) { ZoneId.of("UTC") }
        val account = AccountId(1)
        val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
        val scopes = listOf(Scope.Country("DE"), Scope.Country("GB"))
        val now = LargeCatalog.NOW
        val topic = ChannelList.InTopic(listOf(Scope.Everything), Topic.SPORTS)
        val all = ChannelList.All(scopes)
        fun request(list: ChannelList, after: PageKey? = null) =
            PageRequest(account, OpenList(list, false), after, now - 1800, now + 3 * 3600, now)
        suspend fun <T> timed(what: String, block: suspend () -> T): T {
            block()
            val start = System.nanoTime()
            val result = block()
            val milliseconds = (System.nanoTime() - start) / 1_000_000
            println("$what: $milliseconds ms")
            if (what.startsWith("page")) assertTrue("$what took $milliseconds ms", milliseconds < 100)
            return result
        }
        val page = timed("page of a topic") { store.page(filter, request(topic)) }
        assertEquals(30, page.rows.size)
        assertEquals(30, timed("page of all topics, second region") {
            store.page(filter, request(all, PageKey(1, 7, 20_000, 20_000)))
        }.rows.size)
        timed("page of favorites") { store.page(filter, request(ChannelList.Favorites(ProfileId(1)))) }
        timed("place of the last channel") { store.find(filter, request(all), TitleId(57_499)) }
        timed("neighbor") { store.neighbor(filter, account, OpenList(all, false), now, TitleId(57_499), 1) }
        timed("facts of all topics") { store.facts(filter, account, all, now) }
        timed("regions") { store.scopes(filter, account).first() }
        timed("topics") { store.topics(filter, account, scopes).first() }
        timed("sport chips") { store.chips(filter, account, scopes, Topic.SPORTS, now) }
        timed("channel to play") { store.channelToPlay(filter, TitleId(29_000), now) }
        timed("channel by number") { store.channelByNumber(filter, account, 29_000) }
        database.close()
    }
}
