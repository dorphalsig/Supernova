package app.suprnova.core.graph

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.ServerNumber
import app.suprnova.core.common.Written
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.xc.ServerMemory
import kotlinx.coroutines.flow.first
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("graph")

/** The server addresses of the accounts, kept by [AccountStore], which `xc` may not use itself. */
internal class RealServerMemory(private val store: () -> AccountStore) : ServerMemory {
    override suspend fun servers(account: AccountId): List<ServerAddress> = store().account(account).first()?.servers.orEmpty()

    override suspend fun lastWorked(account: AccountId): ServerNumber? = store().lastWorked(account)

    override suspend fun worked(account: AccountId, server: ServerNumber) {
        // With a full storage the address is only forgotten at the next start, so the check still counts.
        if (store().saveWorked(account, server) is Written.StorageFull) {
            log.info("Server {} of account {} was not remembered: the storage is full", server, account)
        }
    }
}
