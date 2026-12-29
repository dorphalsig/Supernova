package app.suprnova.core.parts

import app.suprnova.core.common.AccountId
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.Call
import okhttp3.OkHttpClient

class FakeConnections(val calls: Calls = Calls()) : Connections {
    override fun setLimit(account: AccountId, maxConnections: Int, catalogCounts: Boolean) =
        calls.done("setLimit", account, maxConnections, catalogCounts)
    override fun openForPlayback(account: AccountId): Permit = calls.answer("openForPlayback", account)
    override fun openForSync(account: AccountId, onScreen: Boolean): Permit? = calls.answer("openForSync", account, onScreen)
    override fun openForPicture(account: AccountId): Permit? = calls.answer("openForPicture", account)
    override fun pauseCatalog(account: AccountId): Boolean = calls.answer("pauseCatalog", account)
    override fun resumeCatalog(account: AccountId) = calls.done("resumeCatalog", account)
    override fun catalogFree(account: AccountId): Flow<Boolean> = calls.answer("catalogFree", account)
    override val playbackActive: StateFlow<Boolean> get() = calls.answer("playbackActive")
    override val playbackEnded: SharedFlow<AccountId> get() = calls.answer("playbackEnded")
}

class FakePermit(val calls: Calls = Calls()) : Permit {
    override val isOpen: Boolean get() = calls.answer("isOpen")
    override val wasBesideOthers = false
    override fun requests(client: OkHttpClient): Call.Factory = calls.answer("requests", client)
    override fun close() = calls.done("close")
}
