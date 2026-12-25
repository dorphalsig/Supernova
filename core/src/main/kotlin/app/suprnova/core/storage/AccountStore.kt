package app.suprnova.core.storage

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.Written
import app.suprnova.core.profiles.Pass
import kotlinx.coroutines.flow.Flow

interface AccountStore {
    suspend fun create(name: String, addresses: List<String>, worked: ServerNumber, facts: AccountFacts): Written<AccountId>
    suspend fun delete(account: AccountId): Written<Unit>
    suspend fun deleteUnfinished()                                            // every account, if setup_finished is 0
    fun account(id: AccountId): Flow<Account?>
    suspend fun saveFacts(account: AccountId, status: AccountStatus, facts: AccountFacts?): Written<Unit>
    suspend fun saveCatalogCounts(account: AccountId, on: Boolean): Written<Unit>
    suspend fun saveServers(pass: Pass, account: AccountId, addresses: List<String>): Written<Boolean>   // false: pass refused
    suspend fun lastWorked(account: AccountId): ServerNumber?
    suspend fun saveWorked(account: AccountId, server: ServerNumber): Written<Unit>
}

data class Account(val id: AccountId, val name: String, val createdAt: Long, val status: AccountStatus, val expiresAt: Long?, val maxConnections: Int,
                   val allowsTs: Boolean, val allowsHls: Boolean, val catalogCounts: Boolean, val checkedAt: Long?, val servers: List<ServerAddress>)
