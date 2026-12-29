package app.suprnova.core.screens

import app.suprnova.core.common.AccountFacts
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Login
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.VaultResult
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.profiles.Pass
import app.suprnova.core.secrets.Vault
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.LoginSource
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.XcApi
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/** What the check of a changed login or address found. */
internal sealed interface Checked {
    data class Right(val facts: AccountFacts) : Checked

    /** [result] is never [LoginCheck.Right]. */
    data class Failed(val result: LoginCheck) : Checked

    /** A new address has none of the stored channel categories. */
    data object OtherProvider : Checked
}

/** How the saving ended. After every end but [SAVED] the login and the addresses are the old ones. */
internal enum class Stored { SAVED, STORAGE_FULL, NOT_STORABLE, PASS_ENDED }

/** The addresses of an account in their order. */
internal val Account.urls: List<String> get() = servers.sortedBy { it.number.value }.map { it.url }

/** The steps of `saveAccount` with the provider and the stores: first [check], which saves nothing, then [store]. */
internal class LoginSaver(
    private val servers: Servers,
    private val connections: Connections,
    private val xcApi: XcApi,
    private val catalog: CatalogStore,
    private val accounts: AccountStore,
    private val vault: Vault,
    private val sync: SyncQueue,
) {
    private var permit: Permit? = null

    /**
     * Checks [login] at each address of [urls] that the account does not have yet, or else at the address in use, and then
     * that each new address belongs to the same provider. All requests go over one connection, one after another.
     */
    suspend fun check(account: Account, urls: List<String>, login: LoginSource): Checked {
        val open = connections.openForSync(account.id, onScreen = true) ?: return Checked.Failed(LoginCheck.NotNow)
        permit = open
        return open.use { permit ->
            val added = urls - account.urls.toSet()
            val facts = added.ifEmpty { listOf(addressToCheck(account.id, urls)) }.map { url ->
                val result = servers.checkNew(permit, url, login)
                if (result !is LoginCheck.Right) return Checked.Failed(result)
                result.facts
            }
            sameProvider(permit, account.id, added, login) ?: Checked.Right(facts.first())
        }
    }

    /** Frees the connection of a running [check] at once, also while its request still waits for the answer. */
    fun stop() {
        permit?.close()
    }

    /** The address in use, or the first one if the user removed it. */
    private suspend fun addressToCheck(account: AccountId, urls: List<String>): String =
        servers.inUse(account).url.takeIf { it in urls } ?: urls.first()

    /** Null if each of the [added] addresses has a stored category, or if none is stored. */
    private suspend fun sameProvider(permit: Permit, account: AccountId, added: List<String>, login: LoginSource): Checked? {
        if (added.isEmpty()) return null
        val stored: Set<CategoryEntry> = catalog.categories(account, ListType.LIVE).toSet()
        if (stored.isEmpty()) return null
        for (url in added) {
            when (val read = xcApi.categoriesAt(permit, url, login, ListType.LIVE)) {
                is ListResult.Failed -> return Checked.Failed(read.problem.asLoginCheck())
                is ListResult.Complete -> if (read.value.none { it in stored }) return Checked.OtherProvider
            }
        }
        return null
    }

    /** What a failed request for the categories means for the form. */
    private fun SyncProblem.asLoginCheck(): LoginCheck = when (this) {
        SyncProblem.TOO_MANY_REQUESTS, SyncProblem.INTERRUPTED -> LoginCheck.TooManyRequests
        SyncProblem.LOGIN_UNREADABLE -> LoginCheck.LoginUnreadable
        else -> LoginCheck.NoAnswer
    }

    /**
     * Saves [urls] and [login], null if the login stays, and then lets everything that uses them begin again. It must not
     * be cancelled, because it would leave the addresses and the login of different times.
     */
    suspend fun store(pass: Pass, account: Account, urls: List<String>, login: Login?, facts: AccountFacts): Stored {
        val old = account.urls
        if (urls != old) {
            when (val written = accounts.saveServers(pass, account.id, urls)) {
                is Written.Ok -> if (!written.value) return Stored.PASS_ENDED
                Written.StorageFull -> return Stored.STORAGE_FULL
            }
        }
        if (login != null) {
            val saved = vault.saveLogin(pass, account.id, login)
            if (saved !is VaultResult.Ok) {
                if (urls != old) restore(pass, account.id, old)
                return if (saved == VaultResult.PassRefused) Stored.PASS_ENDED else Stored.NOT_STORABLE
            }
        }
        // With a full storage the next login check of a sync round writes the facts.
        if (accounts.saveFacts(account.id, AccountStatus.ACTIVE, facts) != Written.Ok(Unit)) {
            log.warn("The facts of the account could not be saved")
        }
        connections.setLimit(account.id, facts.maxConnections, account.catalogCounts)
        servers.changed(account.id)
        log.info("The login and the addresses of the account are saved")
        sync.start(account.id, SyncQueue.Reason.MANUAL)
        return Stored.SAVED
    }

    private suspend fun restore(pass: Pass, account: AccountId, addresses: List<String>) {
        if (accounts.saveServers(pass, account, addresses) != Written.Ok(true)) {
            log.error("The old server addresses could not be written back")
        }
        servers.changed(account)
    }
}
