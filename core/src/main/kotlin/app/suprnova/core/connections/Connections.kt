package app.suprnova.core.connections

import app.suprnova.core.common.AccountId
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.Call
import okhttp3.OkHttpClient

interface Connections {
    fun setLimit(account: AccountId, maxConnections: Int, catalogCounts: Boolean)
    fun openForPlayback(account: AccountId): Permit
    fun openForSync(account: AccountId, onScreen: Boolean): Permit?     // null: not now
    fun openForPicture(account: AccountId): Permit?                     // null: not now
    fun pauseCatalog(account: AccountId): Boolean                       // true: at least one permit was closed
    fun resumeCatalog(account: AccountId)
    fun catalogFree(account: AccountId): Flow<Boolean>                  // true: openForSync(onScreen = false) would give a permit now
    val playbackActive: StateFlow<Boolean>
    val playbackEnded: SharedFlow<AccountId>
}

interface Permit : AutoCloseable {
    val isOpen: Boolean
    val wasBesideOthers: Boolean                                        // another permit of the account was open since the last requests()
    fun requests(client: OkHttpClient): Call.Factory                    // ends the previous sender of this permit
    override fun close()                                                // a second call does nothing
}

class PermitGoneException : IOException()
