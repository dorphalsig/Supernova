package app.suprnova.core.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** The tables that hold something of an account. */
private val TABLES = listOf(
    "account", "server", "list_state", "job", "id_range", "host", "category", "title", "listing", "listing_category", "live",
    "guide_file", "guide_channel", "program", "sport_program", "guide_candidate", "channel_guide", "saved_entry", "favorite", "history",
)

/** Are accounts and their server addresses stored, and does a removed account leave nothing behind? */
@RunWith(AndroidJUnit4::class)
class AccountStoreTest {
    private val data = ChannelData()
    private val gate = Calls()
    private var time = ChannelData.NOW
    private val store = RealAccountStore(data.database, FakeCleanup(Calls().apply { set("freeSpace", false) }), { FakeGate(gate) }, Dispatchers.Default) { time }
    private val facts = AccountFacts(expiresAt = 5_000, maxConnections = 3, activeConnections = 1, allowsTs = false, allowsHls = true)

    @After
    fun close() = data.database.close()

    private fun <T> Written<T>.value() = (this as Written.Ok).value

    private suspend fun create(vararg addresses: String = arrayOf("http://a.example", "http://b.example"), worked: Int = 2) =
        store.create("Home", addresses.toList(), ServerNumber(worked), facts).value()

    private suspend fun account(id: AccountId) = withTimeout(5_000) { store.account(id).first() }

    private fun Account.addresses() = servers.map { "${it.number.value} ${it.url}" }

    @Test
    fun aNewAccountHasItsFactsAndAddresses(): Unit = runBlocking {
        val id = create()
        val account = account(id)!!
        assertEquals(
            listOf("Home", ChannelData.NOW, AccountStatus.ACTIVE, 5_000L, 3, false, true, false, ChannelData.NOW),
            account.run { listOf(name, createdAt, status, expiresAt, maxConnections, allowsTs, allowsHls, catalogCounts, checkedAt) },
        )
        assertEquals(listOf("1 http://a.example", "2 http://b.example"), account.addresses())
        assertEquals(ServerNumber(2), store.lastWorked(id))
    }

    @Test
    fun anAccountAlwaysHasOneConnection(): Unit = runBlocking {
        val id = store.create("Home", listOf("http://a.example"), ServerNumber(1), facts.copy(maxConnections = 0)).value()
        assertEquals(1, account(id)!!.maxConnections)
    }

    @Test
    fun theAccountSendsEveryChange(): Unit = runBlocking {
        val id = create()
        val seen = Channel<Account?>(Channel.UNLIMITED)
        val job = launch { store.account(id).onEach { seen.send(it) }.collect() }
        suspend fun until(wanted: (Account?) -> Boolean) = withTimeout(5_000) {
            var next = seen.receive()
            while (!wanted(next)) next = seen.receive()
        }
        until { it?.catalogCounts == false }
        store.saveCatalogCounts(id, true)
        until { it?.catalogCounts == true }
        // The addresses are in another table.
        gate.set("isValid", true)
        store.saveServers(Pass(Purpose.SETTINGS), id, listOf("http://c.example"))
        until { it?.addresses() == listOf("1 http://c.example") }
        store.delete(id)
        until { it == null }
        job.cancel()
    }

    @Test
    fun factsAreSavedWithTheTimeOfTheCheck(): Unit = runBlocking {
        val id = create()
        time += 60
        store.saveFacts(id, AccountStatus.EXPIRED, AccountFacts(9_000, 2, 0, allowsTs = true, allowsHls = false))
        val checked = listOf<Any?>(AccountStatus.EXPIRED, 9_000L, 2, true, false, ChannelData.NOW + 60)
        fun Account.facts() = listOf(status, expiresAt, maxConnections, allowsTs, allowsHls, checkedAt)
        assertEquals(checked, account(id)!!.facts())
        time += 60
        // A refused login brings no facts, so the old ones stay.
        store.saveFacts(id, AccountStatus.LOGIN_REFUSED, null)
        assertEquals(listOf<Any?>(AccountStatus.LOGIN_REFUSED, 9_000L, 2, true, false, ChannelData.NOW + 120), account(id)!!.facts())
    }

    @Test
    fun savingForAnAccountThatIsGoneCreatesNothing(): Unit = runBlocking {
        store.saveFacts(AccountId(9), AccountStatus.ACTIVE, facts)
        store.saveCatalogCounts(AccountId(9), true)
        assertNull(account(AccountId(9)))
    }

    @Test
    fun serverAddressesNeedAValidSettingsPass(): Unit = runBlocking {
        val id = create()
        gate.set("isValid", false)
        val pass = Pass(Purpose.SETTINGS)
        assertEquals(false, store.saveServers(pass, id, listOf("http://c.example")).value())
        assertEquals("isValid" to listOf(pass, Purpose.SETTINGS), gate.made.single())
        assertEquals(listOf("1 http://a.example", "2 http://b.example"), account(id)!!.addresses())
    }

    @Test
    fun theAddressThatWorkedStaysMarkedWhereItMovesTo(): Unit = runBlocking {
        val id = create()
        gate.set("isValid", true)
        assertEquals(true, store.saveServers(Pass(Purpose.SETTINGS), id, listOf("http://b.example", "http://c.example")).value())
        assertEquals(listOf("1 http://b.example", "2 http://c.example"), account(id)!!.addresses())
        assertEquals(ServerNumber(1), store.lastWorked(id))
        store.saveServers(Pass(Purpose.SETTINGS), id, listOf("http://d.example"))
        assertNull(store.lastWorked(id))
    }

    @Test
    fun onlyTheServerThatWorkedLastIsMarked(): Unit = runBlocking {
        val id = create()
        val other = create(worked = 1)
        store.saveWorked(id, ServerNumber(1))
        assertEquals(ServerNumber(1), store.lastWorked(id))
        store.saveWorked(id, ServerNumber(2))
        assertEquals(ServerNumber(2), store.lastWorked(id))
        assertEquals("1", data.rows("SELECT count(*) FROM server WHERE account_id = ${id.value} AND last_worked").single().single())
        assertEquals(ServerNumber(1), store.lastWorked(other))
    }

    /** One row and more in every table that an account reaches. All IDs derive from [n]. */
    private suspend fun fill(n: Int) {
        listOf(
            "INSERT INTO account (id, name, created_at) VALUES ($n, 'a', 0)",
            "INSERT INTO server (account_id, position, address) VALUES ($n, 1, 'http://a.example')",
            "INSERT INTO list_state (account_id, type) VALUES ($n, 0)",
            "INSERT INTO job (account_id, step) VALUES ($n, 0)",
            "INSERT INTO id_range (account_id, type, next) VALUES ($n, 0, 1)",
            "INSERT INTO host (name, purpose, account_id, first_seen) VALUES ('a.example', 1, $n, 0)",
            "INSERT INTO category (id, account_id, type, provider_id, name, position) VALUES ($n, $n, 0, '1', 'c', 0)",
            "INSERT INTO title (id, account_id, type, name, sort_key) VALUES ($n, $n, 0, 't', 't')",
            """INSERT INTO listing (id, account_id, type, provider_id, fingerprint, title_id, raw_name, name, sort_key)
               VALUES ($n, $n, 0, 0, 0, $n, 't', 't', 't')""",
            "INSERT INTO listing_category (listing_id, category_id) VALUES ($n, $n)",
            "INSERT INTO live (account_id, title_id, scope, topic, place, is_main, adult) VALUES ($n, $n, '*', 4, 0, 1, 0)",
            "INSERT INTO guide_file (id, key, account_id) VALUES ($n, 'provider:$n', $n)",
            "INSERT INTO guide_channel (id, guide_file_id, xmltv_id, names, last_refresh) VALUES ($n, $n, 'x', 'x', 1)",
            "INSERT INTO program (id, guide_channel_id, start, stop, title_id, refresh) VALUES ($n, $n, 0, 1, 1, 1)",
            "INSERT INTO sport_program (program_id, guide_channel_id, start, stop) VALUES ($n, $n, 0, 1)",
            "INSERT INTO guide_candidate (title_id, guide_channel_id) VALUES ($n, $n)",
            "INSERT INTO channel_guide (title_id, guide_channel_id, compared_at) VALUES ($n, $n, 0)",
            "INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name, title_id) VALUES ($n, $n, 0, 0, 't', 't', $n)",
            "INSERT INTO favorite (profile_id, saved_entry_id, position) VALUES (1, $n, $n)",
            "INSERT INTO history (profile_id, saved_entry_id, watched_at) VALUES (1, $n, 0)",
        ).forEach { data.execute(it) }
    }

    /** More rows than one group of a removal in the large tables. */
    private suspend fun fillMany(account: Int) {
        val numbers = "WITH RECURSIVE n(i) AS (SELECT 1 UNION ALL SELECT i + 1 FROM n WHERE i < ${Tunables.DELETE_GROUP + 5})"
        data.execute(
            """INSERT INTO listing (account_id, type, provider_id, fingerprint, raw_name, name, sort_key)
               $numbers SELECT $account, 0, i, 0, 't', 't', 't' FROM n""",
        )
        data.execute(
            "INSERT INTO program (guide_channel_id, start, stop, title_id, refresh) $numbers SELECT $account, i, i + 1, 1, 1 FROM n",
        )
    }

    private suspend fun counts() = TABLES.associateWith { data.rows("SELECT count(*) FROM $it").single().single()!!.toInt() }

    @Test
    fun aRemovedAccountLeavesNoRowAndTheOtherOneKeepsAll(): Unit = runBlocking {
        data.execute("INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)")
        fill(2)
        val other = counts()
        fill(3)
        fillMany(3)
        assertEquals(Written.Ok(Unit), store.delete(AccountId(3)))
        assertEquals(other, counts())
        assertEquals(TABLES.associateWith { 1 }, other)
    }

    @Test
    fun anUnfinishedSetupLeavesNoAccount(): Unit = runBlocking {
        create()
        create()
        data.execute("INSERT INTO setting (name, value) VALUES ('setup_finished', '0')")
        store.deleteUnfinished()
        assertEquals(0, counts().values.sum())
    }

    @Test
    fun withoutTheSettingTheSetupIsUnfinished(): Unit = runBlocking {
        create()
        store.deleteUnfinished()
        assertEquals(0, counts().getValue("account"))
    }

    @Test
    fun aFinishedSetupKeepsItsAccount(): Unit = runBlocking {
        create()
        data.execute("INSERT INTO setting (name, value) VALUES ('setup_finished', '1')")
        store.deleteUnfinished()
        assertEquals(1, counts().getValue("account"))
    }
}
