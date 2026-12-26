package app.suprnova.core.hosts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.HostStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.StoredHost
import java.net.InetAddress
import java.net.UnknownHostException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Settings in memory. [get] waits for [ready], like a slow database. */
class MemorySettings : Settings {
    private val values = HashMap<SettingName, String>()
    private val flags = SettingName.entries.associateWith { MutableStateFlow(false) }
    var ready = CompletableDeferred(Unit)
    var full = false

    fun put(name: SettingName, value: String) {
        synchronized(values) { values[name] = value }
        flags.getValue(name).value = value == "1"
    }

    override fun flag(name: SettingName): StateFlow<Boolean> = flags.getValue(name)

    override suspend fun set(name: SettingName, value: String): Written<Unit> {
        if (full) return Written.StorageFull
        put(name, value)
        return Written.Ok(Unit)
    }

    override suspend fun get(name: SettingName): String? {
        ready.await()
        return synchronized(values) { values[name] }
    }
}

class MemoryHostStore : HostStore {
    val rows = MutableStateFlow(emptyList<StoredHost>())

    /** [met] never returns, like a store whose thread the sync holds. */
    var busy = false

    override fun hosts(account: AccountId) = rows

    override suspend fun met(account: AccountId, host: String, purpose: HostPurpose): Written<Unit> {
        if (busy) awaitCancellation()
        if (rows.value.none { it.name == host && it.purpose == purpose }) rows.value += StoredHost(host, purpose, 0)
        return Written.Ok(Unit)
    }
}

/**
 * A [RealHostList] with the given server addresses, after a finished setup with the privacy notice seen.
 *
 * @param addresses what a server name resolves to, for the home network rule
 */
class HostsSetup(
    vararg servers: String,
    public: List<String> = listOf("guide.example.test"),
    addresses: Map<String, String> = emptyMap(),
) {
    val settings = MemorySettings()
    val store = MemoryHostStore()
    val gate = FakeGate(Calls()).also { it.calls.set("isValid", true) }
    val account = MutableStateFlow<Account?>(account(*servers))
    private val accounts = FakeAccountStore(Calls()).also { it.calls.set("account", account) }
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val list = RealHostList(
        { accounts }, { store }, { settings }, { gate }, public, scope,
        resolve = { host ->
            // As the system does, an IP address stands for itself.
            val address = addresses[host] ?: when {
                host == "localhost" -> "127.0.0.1"
                host.all { it.isDigit() || it == '.' } -> host
                else -> throw UnknownHostException(host)
            }
            listOf(InetAddress.getByName(address))
        },
    )

    init {
        settings.put(SettingName.ACCOUNT_IN_USE, "1")
        settings.put(SettingName.SETUP_FINISHED, "1")
        settings.put(SettingName.PRIVACY_NOTICE_SEEN, "1")
    }

    companion object {
        fun account(vararg servers: String) = Account(
            AccountId(1), "name", 0, AccountStatus.ACTIVE, null, 1, allowsTs = true, allowsHls = true, catalogCounts = false,
            checkedAt = null, servers = servers.mapIndexed { place, url -> ServerAddress(ServerNumber(place + 1), url) },
        )
    }
}
