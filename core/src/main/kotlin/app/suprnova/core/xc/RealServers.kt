package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.VaultResult
import app.suprnova.core.connections.Permit
import java.io.IOException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("xc")

/**
 * Runs the login check and knows which server address of an account is in use (DEC-45).
 *
 * The parts that it needs come as functions, so that the graph does not create them before the first request.
 *
 * @param savedLogin `SecretReader.login`
 * @param client the client for the provider
 * @param allowTyped `HostList.allowTyped`, for an address that is not saved yet
 * @param now in UTC seconds
 */
class RealServers(
    private val savedLogin: suspend (AccountId) -> VaultResult<Login?>,
    private val client: () -> OkHttpClient,
    private val memory: ServerMemory,
    private val allowTyped: (String) -> AutoCloseable,
    private val now: () -> Long,
    private val network: CoroutineDispatcher,
) : Servers {

    /**
     * The addresses of an account and the one in use. [changed] puts a new, empty entry in place of the old one,
     * so that a check that still runs with the old addresses changes nothing.
     */
    private class Entry(val startAtFirst: Boolean) {
        var addresses: List<ServerAddress>? = null
        var inUse = 0
        var doubt = false
    }

    private val entries = HashMap<AccountId, Entry>()

    override suspend fun check(permit: Permit, account: AccountId, from: Servers.From): LoginCheck = withContext(network) {
        val login = login(account) ?: return@withContext LoginCheck.LoginUnreadable
        val entry = entry(account)
        val addresses = entry.addresses.orEmpty()
        val first = if (from == Servers.From.FIRST) 0 else synchronized(entries) { entry.inUse }
        val (index, result) = askInTurn(permit, addresses, first, login)
        when (result) {
            is LoginCheck.Right -> {
                synchronized(entries) {
                    entry.inUse = index
                    entry.doubt = false
                }
                // Not for addresses that were replaced while the check ran.
                if (isCurrent(account, entry)) memory.worked(account, addresses[index].number)
            }
            // The permit was taken back, so nothing was learned.
            LoginCheck.NotNow -> Unit
            // The server answered "no", or none answered: the address that worked before is in use again.
            else -> {
                val remembered = memory.lastWorked(account)
                synchronized(entries) {
                    entry.inUse = indexOf(addresses, remembered)
                    entry.doubt = false
                }
            }
        }
        result
    }

    override suspend fun checkNew(permit: Permit, address: String, with: LoginSource): LoginCheck = withContext(network) {
        val login = when (with) {
            is LoginSource.Typed -> with.login
            is LoginSource.Saved -> login(with.account) ?: return@withContext LoginCheck.LoginUnreadable
        }
        log.debug("Login check at a typed address")
        allowTyped(address).use { ask(permit, address, login, null) }
    }

    override suspend fun checkTyped(permit: Permit, account: AccountId, login: Login): LoginCheck = withContext(network) {
        val entry = entry(account)
        val first = synchronized(entries) { entry.inUse }
        askInTurn(permit, entry.addresses.orEmpty(), first, login).second
    }

    override suspend fun ready(permit: Permit, account: AccountId, address: ServerAddress?): Ready {
        val entry = entry(account)
        val (current, doubt) = synchronized(entries) { entry.addresses.orEmpty().getOrNull(entry.inUse) to entry.doubt }
        if (current == null) return Ready.Stop(LoginCheck.NoAnswer)
        // A channel change passes no address and checks nothing first.
        if (address == null) return Ready.Go(current)
        if (!doubt) return goOrOther(current, address)
        val result = check(permit, account, Servers.From.IN_USE)
        return if (result is LoginCheck.Right) goOrOther(inUse(account), address) else Ready.Stop(result)
    }

    override fun noAnswer(account: AccountId, address: ServerAddress, connected: Boolean) {
        synchronized(entries) {
            val entry = entries[account] ?: return
            val addresses = entry.addresses ?: return
            val current = addresses.getOrNull(entry.inUse) ?: return
            // A late failure of an address that is no longer in use says nothing.
            if (current.number != address.number) return
            entry.doubt = true
            if (!connected) entry.inUse = (entry.inUse + 1) % addresses.size
            log.debug(
                "Account {}: server {} gave no answer, server {} is in doubt",
                account, address.number, addresses[entry.inUse].number,
            )
        }
    }

    /** The account must have an address, which every saved account has. */
    override suspend fun inUse(account: AccountId): ServerAddress {
        val entry = entry(account)
        return synchronized(entries) { entry.addresses.orEmpty()[entry.inUse] }
    }

    override fun changed(account: AccountId) {
        synchronized(entries) { entries[account] = Entry(startAtFirst = true) }
    }

    private fun goOrOther(current: ServerAddress, asked: ServerAddress): Ready =
        if (current.number == asked.number && current.url == asked.url) Ready.Go(current) else Ready.Other(current)

    /** The entry of the account with its addresses read. */
    private suspend fun entry(account: AccountId): Entry {
        while (true) {
            val entry = synchronized(entries) { entries.getOrPut(account) { Entry(startAtFirst = false) } }
            if (synchronized(entries) { entry.addresses } != null) return entry
            val addresses = memory.servers(account)
            val remembered = if (entry.startAtFirst) null else memory.lastWorked(account)
            synchronized(entries) {
                // Otherwise the addresses changed during the read, and they are read again.
                if (entries[account] === entry) {
                    if (entry.addresses == null) {
                        entry.addresses = addresses
                        entry.inUse = indexOf(addresses, remembered)
                    }
                    return entry
                }
            }
        }
    }

    private fun isCurrent(account: AccountId, entry: Entry) = synchronized(entries) { entries[account] === entry }

    /** The place of server [number] in the list, or the first place if it is not there. */
    private fun indexOf(addresses: List<ServerAddress>, number: ServerNumber?) =
        addresses.indexOfFirst { it.number == number }.coerceAtLeast(0)

    private suspend fun login(account: AccountId): Login? {
        val login = (savedLogin(account) as? VaultResult.Ok)?.value
        if (login == null) log.info("The saved login of account {} can't be read", account)
        return login
    }

    /**
     * Asks the addresses one after another, beginning at [first], until one gives a usable answer. Returns its place
     * with its result. Without one, a server that answered with another code says more than one that was not reached.
     *
     * A request blocks, so a cancel is looked for between them. Otherwise a check of the channel that the user has
     * left would ask the next address through the permit, which ends the stream of the new channel.
     */
    private suspend fun askInTurn(permit: Permit, addresses: List<ServerAddress>, first: Int, login: Login): Pair<Int, LoginCheck> {
        currentCoroutineContext().ensureActive()
        var otherCode: LoginCheck.OtherCode? = null
        for (step in addresses.indices) {
            val index = (first + step) % addresses.size
            val address = addresses[index]
            log.debug("Login check at server {}", address.number.value)
            val result = ask(permit, address.url, login, address.number)
            currentCoroutineContext().ensureActive()
            when (result) {
                LoginCheck.NoAnswer -> Unit
                is LoginCheck.OtherCode -> otherCode = otherCode ?: result
                else -> return index to result
            }
        }
        log.info("No server gave a usable answer to the login check")
        return first to (otherCode ?: LoginCheck.NoAnswer)
    }

    /** One login check at one address. */
    private fun ask(permit: Permit, address: String, login: Login, server: ServerNumber?): LoginCheck {
        val url = "$address/player_api.php".toHttpUrlOrNull()?.newBuilder()
            ?.addQueryParameter("username", login.username)
            ?.addQueryParameter("password", login.password)
            ?.build() ?: return LoginCheck.NoAnswer
        val number = server?.value ?: 0 // 0 is a typed address.
        val result = try {
            permit.requests(client()).newCall(Request.Builder().url(url).build()).execute().use { response ->
                readLoginAnswer(response.code, if (response.code == 200) response.body.string() else "", server, now())
            }
        } catch (e: IOException) {
            // A closed permit fails the request in several ways, so ask the permit and not the error.
            if (!permit.isOpen) return LoginCheck.NotNow
            log.info("Login check at server {} failed: {}", number, kindOf(e))
            log.debug("Login check failed", e)
            return LoginCheck.NoAnswer
        }
        when (result) {
            is LoginCheck.Right -> log.debug("The login is right at server {}", number)
            is LoginCheck.Expired -> log.info("The account has ended, says server {}", number)
            LoginCheck.WrongLogin -> log.info("Server {} refused the login", number)
            LoginCheck.TooManyRequests -> log.info("Server {} reports too many requests", number)
            is LoginCheck.OtherCode -> log.info("Server {} answered the login check with code {}", number, result.code)
            else -> log.info("Server {} answered the login check with something else than a login answer", number)
        }
        return result
    }

    /** The kind of a failure for the log. The message of the error is left out, because it can name the host. */
    private fun kindOf(e: IOException) = when (e) {
        is UnknownHostException -> Failure.HOST_NAME_NOT_FOUND
        is ConnectException, is NoRouteToHostException -> Failure.NO_CONNECTION
        is SocketTimeoutException -> Failure.TIMEOUT
        is SSLException -> Failure.TLS
        is HostRefusedException -> Failure.HOST_REFUSED_BY_APP
        else -> Failure.BROKEN_OFF
    }

    private enum class Failure { HOST_NAME_NOT_FOUND, NO_CONNECTION, TIMEOUT, TLS, HOST_REFUSED_BY_APP, BROKEN_OFF }
}
