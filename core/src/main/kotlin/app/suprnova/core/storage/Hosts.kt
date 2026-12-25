package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.Written
import kotlinx.coroutines.flow.Flow

interface HostStore {
    fun hosts(account: AccountId): Flow<List<StoredHost>>
    suspend fun met(account: AccountId, host: String, purpose: HostPurpose): Written<Unit>   // a known host changes nothing
}

data class StoredHost(val name: String, val purpose: HostPurpose, val firstSeen: Long)
