package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.titleRules
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import kotlinx.coroutines.Dispatchers

/** A database with one account and an empty provider list, and what the tests of the titles do with it. */
class ChannelData(
    cleanup: Cleanup = FakeCleanup(Calls().apply { set("freeSpace", false) }),
    driver: SQLiteDriver = AndroidSQLiteDriver(),
) {
    val account = AccountId(1)
    val database = AppDatabase.open(ApplicationProvider.getApplicationContext<Context>(), driver)
    val dao = database.titleDao()
    val store = RealTitleStore(database, cleanup, Dispatchers.Default, { NOW }) { mapOf("Alps" to setOf("AT", "CH")) }

    suspend fun createAccount() = execute("INSERT INTO account (id, name, created_at) VALUES (1, 'a', 0)")

    suspend fun execute(sql: String, vararg values: Any?) = database.useWriterConnection { connection ->
        connection.usePrepared(sql) { statement ->
            statement.bind(values)
            statement.step()
            Unit
        }
    }

    suspend fun rows(sql: String): List<List<String?>> = database.useReaderConnection { connection ->
        connection.usePrepared(sql) { statement ->
            buildList { while (statement.step()) add(List(statement.getColumnCount()) { if (statement.isNull(it)) null else statement.getText(it) }) }
        }
    }

    private fun SQLiteStatement.bind(values: Array<out Any?>) = values.forEachIndexed { index, value ->
        when (value) {
            null -> bindNull(index + 1)
            is Number -> bindLong(index + 1, value.toLong())
            else -> bindText(index + 1, value.toString())
        }
    }

    /** Stores the listing of a channel as the provider sends it. Its provider ID is [providerId]. */
    suspend fun addListing(channel: SortedChannel, providerId: Long = channel.clean.raw.listing.value, guideId: String? = null, picture: String? = null) {
        val raw = channel.clean.raw
        execute(
            """INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key, number, guide_id, picture)
               VALUES (?, 1, 0, ?, 0, ?, ?, ?, ?, ?, ?)""",
            raw.listing.value, providerId, raw.name, raw.name, raw.name.lowercase(), raw.number, guideId, picture,
        )
    }

    suspend fun removeListing(id: Long) = execute("DELETE FROM listing WHERE id = ?", id)

    suspend fun sort(vararg channels: SortedChannel): Written<Unit> = sort(channels.toList())

    suspend fun sort(channels: List<SortedChannel>, basis: SortBasis = SortBasis(1, 0)): Written<Unit> =
        store.saveChannels(account, basis, channels, titleRules.titles(channels))

    suspend fun titleOf(listing: Long): Long? = rows("SELECT title_id FROM listing WHERE id = $listing").single().single()?.toLong()

    suspend fun title(listing: Long): TitleRow = dao.title(titleOf(listing)!!)!!

    suspend fun live(listing: Long): List<LiveRow> = dao.live(listOf(titleOf(listing)!!))

    companion object {
        const val NOW = 1_800_000_000L
    }
}
