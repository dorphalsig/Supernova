package app.suprnova.core.hosts

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Written
import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.Pass
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.HostStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.StoredHost
import java.net.InetAddress
import java.net.UnknownHostException
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Dns
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("hosts")

/** The host of the channel reference. It is not a line of guide-sources.json. */
private const val REFERENCE_HOST = "raw.githubusercontent.com"

/**
 * The hosts that each purpose may reach. It holds a copy of the stored addresses, hosts and switches, which it reads at the
 * first use and again after each change.
 *
 * The stores come as functions, because the gate needs this class too, and nothing is read before the first use.
 *
 * @param publicHosts the hosts of all lines of guide-sources.json
 * @param scope where the changes of the stored data are followed and the hosts of redirects are saved
 * @param resolve finds the addresses of a server, to see whether it is in the home network
 */
class RealHostList(
    private val accounts: () -> AccountStore,
    private val hosts: () -> HostStore,
    private val settings: () -> Settings,
    private val gate: () -> Gate,
    publicHosts: Collection<String>,
    private val scope: CoroutineScope,
    private val resolve: (String) -> List<InetAddress> = Dns.SYSTEM::lookup,
) : HostList {
    override val publicHosts: List<String> = publicHosts.map { it.lowercase() }

    /** What was read from the stores. */
    private class Stored(
        val account: AccountId?, val servers: List<Pair<Int, HttpUrl>>, val met: List<StoredHost>,
        val privacySeen: Boolean, val pictureNoticeSeen: Boolean, val providerPictures: Boolean,
        val publicGuides: Boolean, val channelReference: Boolean,
    ) {
        val serverHosts = servers.map { it.second.host }.toSet()

        val pictures = met.filter { it.purpose == HostPurpose.PICTURE && it.name !in serverHosts }.map { it.name }.distinct()

        val providers: List<ProviderHost> = (
            servers.sortedBy { it.first }.map { (number, url) ->
                ProviderHost(url.host, if (number == 1) ProviderHost.Source.FIRST_ADDRESS else ProviderHost.Source.OTHER_ADDRESS)
            } + met.filter { it.purpose == HostPurpose.PROVIDER || it.purpose == HostPurpose.STREAM }
                .map { ProviderHost(it.name, ProviderHost.Source.REDIRECT) }
            ).distinctBy { it.host }
    }

    private val stored = MutableStateFlow<Stored?>(null)
    private val reading = Mutex()
    private val typed = CopyOnWriteArrayList<HttpUrl>()

    private val pictureHostsNow = MutableStateFlow(emptyList<String>())
    private val pictureNoticeNow = MutableStateFlow<Boolean?>(null)
    private val providerHostsNow = MutableStateFlow(emptyList<ProviderHost>())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val following by lazy {
        scope.launch {
            // A flag only says that something changed. refresh reads the values itself, so a flag that still holds its start value
            // never counts. The account has no flag: the setup sets it before setup_finished changes.
            val flags = listOf(
                SettingName.SETUP_FINISHED, SettingName.PRIVACY_NOTICE_SEEN, SettingName.PICTURE_NOTICE_SEEN,
                SettingName.PROVIDER_PICTURES, SettingName.PUBLIC_GUIDES, SettingName.CHANNEL_REFERENCE,
            ).map { settings().flag(it) }
            combine(flags) { }.flatMapLatest {
                val id = accountInUse()
                if (id == null) flowOf(Unit) else merge(accounts().account(id).map { }, hosts().hosts(id).map { })
            }.collect { refresh() }
        }
    }

    override val pictureHosts: StateFlow<List<String>> get() = pictureHostsNow.also { follow() }
    override val pictureNoticeNeeded: StateFlow<Boolean?> get() = pictureNoticeNow.also { follow() }
    override val providerHosts: StateFlow<List<ProviderHost>> get() = providerHostsNow.also { follow() }

    private fun follow() {
        following.start()
    }

    override fun allowTyped(address: String): AutoCloseable {
        val url = address.toHttpUrlOrNull() ?: return AutoCloseable { }
        typed.add(url)
        var open = true
        return AutoCloseable {
            if (open) typed.remove(url)
            open = false
        }
    }

    override fun allowed(host: String, purpose: ClientPurpose): Boolean {
        val name = host.lowercase()
        if (purpose == ClientPurpose.PROVIDER && typed.any { it.host == name }) return true
        return anyRead { it.allows(name, purpose) }
    }

    /** May a request of the provider use plain HTTP to [host]? Only if a server or typed address with this host does. */
    internal fun plainAllowed(host: String): Boolean =
        typed.any { it.host == host && !it.isHttps } || anyRead { data -> data.servers.any { it.second.host == host && !it.second.isHttps } }

    override fun allowedAddress(host: String, address: InetAddress, purpose: ClientPurpose): Boolean {
        if (!address.isHomeNetwork()) return true
        val own = if (purpose == ClientPurpose.PROVIDER) typed.map { it.host } else emptyList()
        val name = host.lowercase()
        return anyRead { data ->
            val servers = data.serverHosts + own
            // The asked host is a server itself, or a server is in such a network too.
            name in servers || servers.any { server -> addressesOf(server).any { it.isHomeNetwork() } }
        }
    }

    /**
     * Keeps the host that a redirect led to, for the account in use. Server addresses are known already. The save runs in
     * [scope], because it waits for the sync and the request must not.
     */
    internal fun met(host: String, purpose: HostPurpose) {
        val data = current()
        val account = data.account ?: return
        if (host in data.serverHosts || data.met.any { it.name == host && it.purpose == purpose }) return
        scope.launch {
            if (hosts().met(account, host, purpose) is Written.Ok) refresh() else log.info("A host of a redirect could not be saved")
        }
    }

    override suspend fun pictureNoticeSeen() {
        if (settings().set(SettingName.PICTURE_NOTICE_SEEN, "1") is Written.Ok) refresh()
    }

    override suspend fun setProviderPictures(pass: Pass, on: Boolean) = switch(pass, SettingName.PROVIDER_PICTURES, on)
    override suspend fun setPublicGuides(pass: Pass, on: Boolean) = switch(pass, SettingName.PUBLIC_GUIDES, on)
    override suspend fun setChannelReference(pass: Pass, on: Boolean) = switch(pass, SettingName.CHANNEL_REFERENCE, on)

    private suspend fun switch(pass: Pass, name: SettingName, on: Boolean): Boolean {
        if (!gate().isValid(pass, Purpose.SETTINGS)) {
            log.info("Switch {} not changed: pass refused", name)
            return false
        }
        if (settings().set(name, if (on) "1" else "0") !is Written.Ok) {
            log.info("Switch {} could not be saved", name)
            return false
        }
        // The next request must see the new value.
        refresh()
        log.info("Switch {} changed", name)
        return true
    }

    private fun Stored.allows(host: String, purpose: ClientPurpose): Boolean = when (purpose) {
        ClientPurpose.PROVIDER, ClientPurpose.STREAM -> host in serverHosts
        ClientPurpose.PUBLIC_FILE -> privacySeen &&
            (channelReference && host == REFERENCE_HOST || publicGuides && host in publicHosts)
        ClientPurpose.PICTURE -> host in serverHosts || pictureNoticeSeen && providerPictures
    }

    /** A "no" is checked against fresh data, because a change may not have arrived yet, such as the account of a setup. */
    private fun anyRead(question: (Stored) -> Boolean): Boolean = question(current()) || question(runBlocking { refresh() })

    /** The first call waits until the stored data is read. It runs on network threads. */
    private fun current(): Stored {
        follow()
        return stored.value ?: runBlocking { refresh() }
    }

    private suspend fun refresh(): Stored = reading.withLock {
        val id = accountInUse()
        val account: Account? = id?.let { accounts().account(it).first() }
        val data = Stored(
            account = id,
            servers = account?.servers.orEmpty().mapNotNull { server -> server.url.toHttpUrlOrNull()?.let { server.number.value to it } },
            met = id?.let { hosts().hosts(it).first() }.orEmpty(),
            privacySeen = flag(SettingName.PRIVACY_NOTICE_SEEN, default = false),
            pictureNoticeSeen = flag(SettingName.PICTURE_NOTICE_SEEN, default = false),
            providerPictures = flag(SettingName.PROVIDER_PICTURES, default = true),
            publicGuides = flag(SettingName.PUBLIC_GUIDES, default = true),
            channelReference = flag(SettingName.CHANNEL_REFERENCE, default = true),
        )
        stored.value = data
        pictureHostsNow.value = data.pictures
        providerHostsNow.value = data.providers
        pictureNoticeNow.value = data.pictures.isNotEmpty() && !data.pictureNoticeSeen
        data
    }

    private suspend fun accountInUse(): AccountId? = settings().get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)

    private suspend fun flag(name: SettingName, default: Boolean): Boolean = settings().get(name)?.let { it == "1" } ?: default

    private fun addressesOf(host: String): List<InetAddress> = try {
        resolve(host)
    } catch (e: UnknownHostException) {
        log.debug("A server address has no IP address", e)
        emptyList()
    }
}

/** Loopback, link-local, site-local and unique local IPv6 addresses, and the address "any", which means this device. */
internal fun InetAddress.isHomeNetwork(): Boolean =
    isLoopbackAddress || isLinkLocalAddress || isSiteLocalAddress || isAnyLocalAddress ||
        // Java knows no name for fc00::/7.
        address.size == 16 && address[0].toInt() and 0xfe == 0xfc
