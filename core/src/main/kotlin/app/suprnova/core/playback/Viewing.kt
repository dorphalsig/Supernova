package app.suprnova.core.playback

import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.Tunables
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.XcApi
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/** The other parts that playing needs. The same for every channel and movie. */
internal class PlaybackParts(
    val accounts: AccountStore,
    val connections: Connections,
    val servers: Servers,
    val api: XcApi,
    val device: DeviceFacts,
    /** The client for streams. A function, because `playback` may not use `hosts`. */
    val client: () -> OkHttpClient,
    val streams: StreamPlayer,
    val now: () -> Long,
) {
    /** A new permit for playing. */
    fun openPermit(account: Account): Permit {
        // The user can start a channel or a movie before the start of the app has set the limit.
        connections.setLimit(account.id, account.maxConnections, account.catalogCounts)
        return connections.openForPlayback(account.id)
    }
}

/** What [Viewing] shows. [Tuner] turns it into its states. */
internal interface ViewingEvents {
    /** @param reconnect number of the attempt to bring a picture back that was there before. null: the listing starts */
    fun opening(listing: PlayableListing, reconnect: Int?)

    /** The picture or the sound is there. */
    fun plays(listing: PlayableListing, stream: OpenStream)

    /** The tracks of the stream changed. It can come before [plays]. */
    fun tracksChanged(listing: PlayableListing, stream: OpenStream)
}

/**
 * Plays one channel until nothing is left to try, by the failure tables of behavior.md. To stop it earlier, cancel [run].
 * It neither stops the player nor closes [permit] at its end.
 *
 * @param listings in the order in which they are tried
 */
internal class Viewing(
    private val parts: PlaybackParts,
    private val channel: PlayableChannel,
    private val account: Account,
    private val listings: List<PlayableListing>,
    private val permit: Permit,
    private val events: ViewingEvents,
) {
    /** The address of the last try. null: none yet, so the one in use is taken. */
    private var address: ServerAddress? = null
    private var running: OpenStream? = null
    private var lastFailure = Failure.BROKEN_OFF

    /** Set as soon as no further try makes sense. */
    private var stopCause: StopCause? = null

    /** A running catalog request is tested as the cause of a refusal once for each channel. */
    private var catalogRuleOpen = !account.catalogCounts

    /** Returns why the channel stopped. */
    suspend fun run(): StopCause {
        for (listing in listings) {
            log.info("Tries listing {} of quality {} as {}", listing.listing.value, listing.quality, channel.format)
            play(listing)
            stopCause?.let { return it }
        }
        return when (lastFailure) {
            Failure.NOT_SUPPORTED, Failure.DECODER_FAILED -> StopCause.FormatNotSupported
            else -> causeOf(parts.servers.check(permit, account.id, Servers.From.IN_USE))
        }
    }

    /** Gives one listing its first try and its retries. It returns when the listing is given up. */
    private suspend fun play(listing: PlayableListing) {
        val failures = mutableListOf<Failure>()
        while (mayTryAgain(failures, account.servers.size)) {
            if (failures.isNotEmpty()) delay(waitAfter(failures))
            val failure = start(listing) ?: return watch(listing)
            take(failure)
            failures += failure
        }
    }

    /** One try, with the rule about a running catalog request. null: the picture or the sound is there. */
    private suspend fun start(listing: PlayableListing, reconnect: Int? = null): Failure? {
        val failure = open(listing, reconnect) ?: return null
        return if (catalogMayBeTheCause(failure)) openWithoutCatalog(listing, failure, reconnect) else failure
    }

    /** Waits until the running stream ends, and brings it back. It returns when that did not work. */
    private suspend fun watch(listing: PlayableListing) {
        val breaks = Breaks()
        do {
            val since = parts.now()
            val failure = checkNotNull(running).end()
            val playedFor = (parts.now() - since).seconds
            log.info("Listing {} stopped after {} s: {}", listing.listing.value, playedFor.inWholeSeconds, failure)
            breaks.played(playedFor)
        } while (reconnect(listing, failure, breaks))
    }

    /** Tries a listing that stopped with [stopped] until it plays again. Returns false when no attempt is left. */
    private suspend fun reconnect(listing: PlayableListing, stopped: Failure, breaks: Breaks): Boolean {
        var failure = stopped
        if (catalogMayBeTheCause(failure)) failure = openWithoutCatalog(listing, failure, reconnect = 1) ?: return true
        take(failure)
        while (!failure.isFinal && failure != Failure.NOT_SUPPORTED) {
            val wait = breaks.next() ?: return false
            // The picture stands still already, so the user sees the attempt before its wait.
            events.opening(listing, breaks.attempt)
            delay(wait)
            failure = start(listing, breaks.attempt) ?: return true
            take(failure)
        }
        return false
    }

    /** Opens the stream once. null: the picture or the sound is there. */
    private suspend fun open(listing: PlayableListing, reconnect: Int?): Failure? {
        events.opening(listing, reconnect)
        val server = when (val ready = parts.servers.ready(permit, account.id, address)) {
            is Ready.Go -> ready.address
            is Ready.Other -> ready.address
            is Ready.Stop -> {
                // Without a network, no server answers the check either. A short interruption has to heal itself.
                if (reconnect != null && ready.cause == LoginCheck.NoAnswer) return Failure.NO_SERVER
                stopCause = causeOf(ready.cause)
                return Failure.LOGIN_CHECK_FAILED
            }
        }
        address = server
        val url = parts.api.liveAddress(account.id, listing.providerId, server, channel.format) ?: return Failure.LOGIN_UNREADABLE
        log.debug("Opens listing {} at address {}", listing.listing.value, server.number)
        val stream = parts.streams.open(url, parts.client(), permit)
        stream.onTracks = { events.tracksChanged(listing, stream) }
        // A listing with a picture that plays is better than the sound of this one.
        val failure = stream.start() ?: Failure.NOT_SUPPORTED.takeIf { stream.pictureNotSupported && listing != listings.last() }
        if (failure == null) {
            running = stream
            events.plays(listing, stream)
        } else {
            log.info("Listing {} did not start: {}", listing.listing.value, failure)
        }
        return failure
    }

    /** What a failure means beyond the try that failed. */
    private fun take(failure: Failure) {
        lastFailure = failure
        when (failure) {
            Failure.NO_CONNECTION -> address?.let { parts.servers.noAnswer(account.id, it, connected = false) }
            Failure.NO_CONNECTION_AFTER_REDIRECT, Failure.SERVER_ERROR ->
                address?.let { parts.servers.noAnswer(account.id, it, connected = true) }
            Failure.HOST_REFUSED -> stopCause = StopCause.ChannelNotResponding
            Failure.LOGIN_UNREADABLE -> stopCause = StopCause.LoginUnreadable
            Failure.PAUSED -> stopCause = StopCause.UserStopped
            else -> Unit
        }
    }

    private fun catalogMayBeTheCause(failure: Failure) =
        catalogRuleOpen && (failure.isRefusal || failure == Failure.BROKEN_OFF)

    /**
     * Opens the listing again while no catalog request runs. If it plays then, the provider counts these requests as
     * connections, and from now on they wait. Returns [failure] if no request was running.
     */
    private suspend fun openWithoutCatalog(listing: PlayableListing, failure: Failure, reconnect: Int?): Failure? {
        try {
            if (!parts.connections.pauseCatalog(account.id)) return failure
            catalogRuleOpen = false
            log.info("A catalog request was running, tries the stream without it")
            val second = open(listing, reconnect)
            if (second == null) {
                log.info("Catalog requests count towards the connections of this account")
                parts.connections.setLimit(account.id, account.maxConnections, catalogCounts = true)
                // Also if the user changes the channel meanwhile, or the next playback would have to find it out again.
                withContext(NonCancellable) { parts.accounts.saveCatalogCounts(account.id, true) }
            }
            return second
        } finally {
            // Also after false, because pauseCatalog refuses new requests in any case.
            parts.connections.resumeCatalog(account.id)
        }
    }

    private fun causeOf(check: LoginCheck): StopCause = when (check) {
        is LoginCheck.Right -> {
            val (_, limit, active) = check.facts
            log.info("The login is right, {} of {} connections are in use", active, limit)
            // A provider that sent data had a free connection. What it still counts then is the app's own stream.
            if (lastFailure.isRefusal && active >= limit) StopCause.AllConnectionsInUse(limit) else StopCause.ChannelNotResponding
        }
        LoginCheck.WrongLogin -> StopCause.LoginRefused
        is LoginCheck.Expired -> StopCause.AccountExpired(check.expiresAt)
        LoginCheck.NoAnswer -> if (parts.device.hasNetwork) StopCause.ProviderUnreachable else StopCause.NoNetwork
        LoginCheck.TooManyRequests, LoginCheck.NotNow -> StopCause.ChannelNotResponding
        LoginCheck.LoginUnreadable -> StopCause.LoginUnreadable
    }
}

/** Whether a listing gets another try after these failures. An address without a connection leaves its try to the next one. */
internal fun mayTryAgain(failures: List<Failure>, addresses: Int): Boolean {
    val last = failures.lastOrNull() ?: return true
    val retries = Tunables.START_RETRY_WAITS.size + if (last == Failure.NO_CONNECTION) addresses - 1 else 0
    val silentTwice = last == Failure.SILENT && failures.count { it == Failure.SILENT } > 1
    return !last.isFinal && last != Failure.NOT_SUPPORTED && !silentTwice && failures.size <= retries
}

private fun waitAfter(failures: List<Failure>) = Tunables.START_RETRY_WAITS.getOrElse(failures.size - 1) { Tunables.START_RETRY_WAITS.last() }
