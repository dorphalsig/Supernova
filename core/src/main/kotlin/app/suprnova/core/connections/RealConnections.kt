package app.suprnova.core.connections

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Tunables
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import org.slf4j.LoggerFactory

/** What a permit is for. A later entry may close the permits of an earlier one. */
internal enum class Use { PICTURE, BACKGROUND_SYNC, ON_SCREEN_SYNC, PLAYBACK }

private val Use.isSync get() = this == Use.BACKGROUND_SYNC || this == Use.ON_SCREEN_SYNC

/**
 * Hands out the permits of all accounts, by the rules table of interfaces.md.
 *
 * One lock guards everything here. A permit that has to go is closed, with its socket, before the lock is released, so its
 * place is really free when the next permit is given. Nothing under the lock waits for the network.
 */
class RealConnections : Connections {
    private val lock = Any()
    private val accounts = HashMap<AccountId, AccountPermits>()

    /** There is one player, so there is one playback permit for all accounts together. */
    private var playback: RealPermit? = null

    /** Counts the changes, so that [catalogFree] looks again. */
    private val changes = MutableStateFlow(0L)
    private val active = MutableStateFlow(false)

    // With room for events, tryEmit never fails and never waits for a slow collector.
    private val ended = MutableSharedFlow<AccountId>(extraBufferCapacity = 16, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    override val playbackActive: StateFlow<Boolean> = active.asStateFlow()
    override val playbackEnded: SharedFlow<AccountId> = ended.asSharedFlow()

    /** Also closes the permits that no longer fit, so that the new limit holds at once. */
    override fun setLimit(account: AccountId, maxConnections: Int, catalogCounts: Boolean) = synchronized(lock) {
        log.debug("Account {} allows {} connections, catalog requests count: {}", account.value, maxConnections, catalogCounts)
        val permits = permitsOf(account)
        permits.limit = maxConnections.coerceAtLeast(1)
        permits.catalogCounts = catalogCounts
        permits.aboveLimit().forEach(::end)
        publish()
    }

    override fun openForPlayback(account: AccountId): Permit = synchronized(lock) {
        // Replaced, not closed by its holder: playbackActive stays true and playbackEnded is not sent.
        playback?.let(::end)
        checkNotNull(open(account, Use.PLAYBACK)) { "Playback always gets a permit" }
    }

    override fun openForSync(account: AccountId, onScreen: Boolean): Permit? =
        synchronized(lock) { open(account, if (onScreen) Use.ON_SCREEN_SYNC else Use.BACKGROUND_SYNC) }

    override fun openForPicture(account: AccountId): Permit? = synchronized(lock) { open(account, Use.PICTURE) }

    override fun pauseCatalog(account: AccountId): Boolean = synchronized(lock) {
        val permits = permitsOf(account)
        permits.paused = true
        val closed = permits.open.filter { it.use != Use.PLAYBACK }
        closed.forEach(::end)
        publish()
        log.info("Catalog requests of account {} pause, {} were running", account.value, closed.size)
        closed.isNotEmpty()
    }

    override fun resumeCatalog(account: AccountId) = synchronized(lock) {
        permitsOf(account).paused = false
        publish()
        log.info("Catalog requests of account {} may go on", account.value)
    }

    override fun catalogFree(account: AccountId): Flow<Boolean> =
        changes.map { synchronized(lock) { permitsOf(account).toCloseFor(Use.BACKGROUND_SYNC) != null } }.distinctUntilChanged()

    private fun permitsOf(account: AccountId) = accounts.getOrPut(account) { AccountPermits() }

    private fun open(account: AccountId, use: Use): Permit? {
        val permits = permitsOf(account)
        val toClose = permits.toCloseFor(use)
        if (toClose == null) {
            log.debug("Account {} has no connection for {} now", account.value, use)
            return null
        }
        toClose.forEach(::end)
        val permit = RealPermit(account, use, ::release)
        permits.open += permit
        if (use == Use.PLAYBACK) playback = permit
        publish()
        log.debug("Account {} gives a connection for {}, {} are given now", account.value, use, permits.open.size)
        return permit
    }

    /** Takes a permit back that its holder still has. */
    private fun end(permit: RealPermit) {
        log.debug("Account {} takes the connection for {} back", permit.account.value, permit.use)
        permit.end()
        permitsOf(permit.account).open -= permit
        if (playback === permit) playback = null
    }

    /** The holder of [permit] closed it. Nothing is left to do if it was taken back before. */
    private fun release(permit: RealPermit) = synchronized(lock) {
        if (!permit.isOpen) return
        end(permit)
        publish()
        // Last, because the listener may open a permit at once.
        if (permit.use == Use.PLAYBACK) ended.tryEmit(permit.account)
        Unit
    }

    private fun publish() {
        for (permits in accounts.values) permits.open.forEach { it.isBesideOthers = permits.open.size > 1 }
        active.value = playback != null
        changes.value++
    }

    private companion object {
        val log = LoggerFactory.getLogger("connections")
    }
}

/** The limit and the open permits of one account. The lock of [RealConnections] guards it. */
private class AccountPermits {
    var limit = 1
    var catalogCounts = Tunables.CATALOG_COUNTS_DEFAULT
    var paused = false

    /** The oldest first. */
    val open = ArrayList<RealPermit>()

    /** The permits that must close before one for [use] fits. null: it does not fit now. */
    fun toCloseFor(use: Use): List<RealPermit>? {
        if (paused && use != Use.PLAYBACK) return null
        if (use == Use.PICTURE && open.any { it.use == Use.PICTURE }) return null
        val going = mutableListOf<RealPermit>()
        if (use.isSync) {
            val syncs = open.filter { it.use.isSync }
            if (syncs.size >= Tunables.CATALOG_PERMITS) going += syncs.lastOrNull { it.use < use } ?: return null
        }
        val tooMany = if (catalogCounts) open.size - going.size + 1 - limit else 0
        if (tooMany > 0) {
            val weaker = weakestFirst().filter { it.use < use && it !in going }
            if (weaker.size < tooMany) return null
            going += weaker.take(tooMany)
        }
        return going
    }

    /** The permits that a lower limit leaves no room for. Playback is never among them, because the limit is at least 1. */
    fun aboveLimit(): List<RealPermit> = if (catalogCounts) weakestFirst().take((open.size - limit).coerceAtLeast(0)) else emptyList()

    /** Among equals the newest first, because it has loaded the least. */
    private fun weakestFirst() = open.asReversed().sortedBy { it.use }
}
