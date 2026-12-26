package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

interface HostStore {
    fun hosts(account: AccountId): Flow<List<StoredHost>>
    suspend fun met(account: AccountId, host: String, purpose: HostPurpose): Written<Unit>   // a known host changes nothing
}

data class StoredHost(val name: String, val purpose: HostPurpose, val firstSeen: Long)

/**
 * The outside hosts in the table `host`, in the order in which they were first met.
 *
 * @param store the thread for writing
 * @param now the time in UTC seconds
 */
class RealHostStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val store: CoroutineDispatcher,
    private val now: () -> Long,
) : HostStore {
    private val dao = database.hostDao()

    override fun hosts(account: AccountId): Flow<List<StoredHost>> = dao.watch(account.value)
        .map { rows -> rows.map { row -> StoredHost(row.name, HostPurpose.entries.first { it.number == row.purpose }, row.firstSeen) } }
        .distinctUntilChanged()

    override suspend fun met(account: AccountId, host: String, purpose: HostPurpose): Written<Unit> = withContext(store) {
        database.write(cleanup) { dao.insertNew(HostRow(host, purpose.number, account.value, now())) }
    }
}
