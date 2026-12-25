package app.suprnova.core.storage

import androidx.room3.withReadTransaction
import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Stores the provider accounts and their server addresses. Logins are not here; whoever removes an account removes its
 * login from the vault first. A server's [ServerNumber] is its `position`, from 1.
 *
 * @param gate a function, because only [saveServers] needs the gate, which itself reads from the stores
 * @param display the thread for reads and for the user's changes
 * @param now the time in UTC seconds
 */
class RealAccountStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val gate: () -> Gate,
    private val display: CoroutineDispatcher,
    private val now: () -> Long,
) : AccountStore {
    private val dao = database.accountDao()

    override suspend fun create(name: String, addresses: List<String>, worked: ServerNumber, facts: AccountFacts): Written<AccountId> =
        withContext(display) {
            database.write(cleanup) {
                val time = now()
                val id = dao.insert(AccountRow(name = name, createdAt = time).with(facts, time))
                dao.insertServers(rows(id, addresses) { number, _ -> number == worked.value })
                log.info("Account {} created with {} servers", id, addresses.size)
                AccountId(id)
            }
        }

    override suspend fun delete(account: AccountId): Written<Unit> = withContext(display) { remove(account.value) }

    override suspend fun deleteUnfinished() = withContext(display) {
        if (dao.setting(SettingName.SETUP_FINISHED.name.lowercase()) == "1") return@withContext
        for (id in dao.accountIds()) {
            log.info("Removing account {} of an unfinished setup", id)
            // With a full storage the account stays, and the next start tries again.
            remove(id)
        }
    }

    // The large tables go in groups, one transaction each. The account goes last, so an interrupted removal can be repeated.
    private suspend fun remove(account: Long): Written<Unit> {
        val large = listOf(dao::deletePrograms, dao::deleteGuideChannels, dao::deleteListings, dao::deleteTitles)
        for (deleteSome in large) {
            do {
                val deleted = when (val written = database.write(cleanup) { deleteSome(account, Tunables.DELETE_GROUP) }) {
                    is Written.Ok -> written.value
                    Written.StorageFull -> return Written.StorageFull
                }
            } while (deleted > 0)
        }
        return database.write(cleanup) {
            dao.deleteJobs(account)
            dao.deleteIdRanges(account)
            dao.deleteHosts(account)
            dao.delete(account)
            log.info("Account {} removed", account)
        }
    }

    override fun account(id: AccountId): Flow<Account?> =
        database.invalidationTracker.createFlow("account", "server").conflate().map { read(id) }.flowOn(display)

    private suspend fun read(id: AccountId): Account? = database.withReadTransaction {
        dao.account(id.value)?.let { row ->
            Account(
                id = id, name = row.name, createdAt = row.createdAt,
                status = AccountStatus.entries.first { it.number == row.status },
                expiresAt = row.expiresAt, maxConnections = row.maxConnections, allowsTs = row.allowsTs, allowsHls = row.allowsHls,
                catalogCounts = row.catalogCounts, checkedAt = row.checkedAt,
                servers = dao.servers(id.value).map { ServerAddress(ServerNumber(it.position), it.address) },
            )
        }
    }

    override suspend fun saveFacts(account: AccountId, status: AccountStatus, facts: AccountFacts?): Written<Unit> =
        change(account) {
            val time = now()
            val checked = it.copy(status = status.number, checkedAt = time)
            if (facts == null) checked else checked.with(facts, time)
        }

    override suspend fun saveCatalogCounts(account: AccountId, on: Boolean): Written<Unit> =
        change(account) { it.copy(catalogCounts = on) }

    override suspend fun saveServers(pass: Pass, account: AccountId, addresses: List<String>): Written<Boolean> =
        withContext(display) {
            if (!gate().isValid(pass, Purpose.SETTINGS)) {
                log.info("Server addresses of account {} not saved: pass refused", account.value)
                return@withContext Written.Ok(false)
            }
            database.write(cleanup) {
                // The address that last worked keeps its mark if it is still there.
                val worked = dao.servers(account.value).find { it.lastWorked }?.address
                dao.deleteServers(account.value)
                dao.insertServers(rows(account.value, addresses) { _, address -> address == worked })
                log.info("Account {} has {} server addresses now", account.value, addresses.size)
                true
            }
        }

    override suspend fun lastWorked(account: AccountId): ServerNumber? = withContext(display) {
        dao.servers(account.value).find { it.lastWorked }?.let { ServerNumber(it.position) }
    }

    override suspend fun saveWorked(account: AccountId, server: ServerNumber): Written<Unit> = withContext(display) {
        database.write(cleanup) { dao.markWorked(account.value, server.value) }
    }

    /** An account that is gone stays gone. */
    private suspend fun change(account: AccountId, changed: (AccountRow) -> AccountRow): Written<Unit> = withContext(display) {
        database.write(cleanup) {
            dao.account(account.value)?.let { dao.update(changed(it)) }
            Unit
        }
    }

    private fun AccountRow.with(facts: AccountFacts, time: Long) = copy(
        expiresAt = facts.expiresAt, maxConnections = facts.maxConnections.coerceAtLeast(1),
        allowsTs = facts.allowsTs, allowsHls = facts.allowsHls, checkedAt = time,
    )

    /** At most one address gets the mark, also if [worked] fits several. */
    private fun rows(account: Long, addresses: List<String>, worked: (number: Int, address: String) -> Boolean): List<ServerRow> {
        val marked = addresses.indices.firstOrNull { worked(it + 1, addresses[it]) }
        return addresses.mapIndexed { index, address ->
            ServerRow(accountId = account, position = index + 1, address = address, lastWorked = index == marked)
        }
    }

    private companion object {
        val log = LoggerFactory.getLogger("storage")
    }
}
