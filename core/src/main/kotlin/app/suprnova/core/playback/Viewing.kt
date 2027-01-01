package app.suprnova.core.playback

import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.Tunables
import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.Permit
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.AccountStore
import app.suprnova.core.xc.LoginCheck
import app.suprnova.core.xc.Ready
import app.suprnova.core.xc.Servers
import app.suprnova.core.xc.StreamAddress
import app.suprnova.core.xc.XcApi
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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

/** One stream that [Viewing] can play, and what it reports about it: a listing of a channel, or a movie. */
internal interface StreamSource {
    /** Names the stream in the log. */
    val number: Long

    /** The address of the stream at this server. It holds the login, so nobody logs or keeps it. null: the login can't be read */
    suspend fun address(server: ServerAddress): StreamAddress?

    /** Asked before each request: where it starts. null: a channel */
    fun startAtMs(): Long? = null

    /** @param reconnect number of the attempt to bring a picture back that was there before. null: the stream starts */
    fun opening(reconnect: Int?)

    /** The picture or the sound is there. */
    fun plays(stream: OpenStream)

    /** The tracks of the stream changed. It can come before [plays]. */
    fun tracksChanged(stream: OpenStream)

    /** Returns when the user wants to see the stream. While he has paused a movie, its end has to wait. */
    suspend fun whilePaused() = Unit

    /** The stream came to a clean end. Whether that is the end of the movie, otherwise it is a drop. */
    fun isOver(): Boolean = false
}

/**
 * Plays one channel or movie until nothing is left to try, by the failure tables of behavior.md. To stop it earlier,
 * cancel [run]. It neither stops the player nor closes [permit] at its end.
 *
 * @param sources in the order in which they are tried
 */
internal class Viewing(
    private val parts: PlaybackParts,
    private val account: Account,
    private val sources: List<StreamSource>,
    private val permit: Permit,
) {
    /** The address of the last try. null: none yet, so the one in use is taken. */
    private var address: ServerAddress? = null
    private var running: OpenStream? = null
    private var lastFailure = Failure.BROKEN_OFF

    /** Set as soon as no further try makes sense. */
    private var stopCause: StopCause? = null

    /** The streams whose format is in the log. One line for each is enough, not one for each try. */
    private val named = mutableSetOf<Long>()

    /** A movie came to its end. */
    private var over = false

    /** A running catalog request is tested as the cause of a refusal once for each channel or movie. */
    private var catalogRuleOpen = !account.catalogCounts

    /** Returns why the channel or the movie stopped. null: the movie came to its end, which a channel never does. */
    suspend fun run(): StopCause? {
        for (source in sources) {
            log.info("Tries stream {}", source.number)
            play(source)
            if (over) return null
            stopCause?.let { return it }
        }
        return when (lastFailure) {
            Failure.NOT_SUPPORTED, Failure.DECODER_FAILED -> StopCause.FormatNotSupported
            else -> causeOf(parts.servers.check(permit, account.id, Servers.From.IN_USE))
        }
    }

    /** Gives one stream its first try and its retries. It returns when the stream is given up. */
    private suspend fun play(source: StreamSource) {
        val failures = mutableListOf<Failure>()
        while (!over && mayTryAgain(failures, account.servers.size)) {
            if (failures.isNotEmpty()) delay(waitAfter(failures))
            val failure = start(source) ?: return watch(source)
            take(source, failure)
            failures += failure
        }
    }

    /** One try, with the rule about a running catalog request. null: the picture or the sound is there. */
    private suspend fun start(source: StreamSource, reconnect: Int? = null): Failure? {
        val failure = open(source, reconnect) ?: return null
        return if (catalogMayBeTheCause(failure)) openWithoutCatalog(source, failure, reconnect) else failure
    }

    /** Waits until the running stream ends, and brings it back. It returns when that did not work. */
    private suspend fun watch(source: StreamSource) {
        val breaks = Breaks()
        do {
            val since = parts.now()
            val failure = endOf(checkNotNull(running), source.number)
            val playedFor = (parts.now() - since).seconds
            source.whilePaused()
            log.info("Stream {} stopped after {} s: {}", source.number, playedFor.inWholeSeconds, failure)
            breaks.played(playedFor)
        } while (reconnect(source, failure, breaks))
    }

    /** Waits until [stream] ends, and writes meanwhile how smoothly it plays. */
    private suspend fun endOf(stream: OpenStream, number: Long): Failure = coroutineScope {
        val lines = launch { stream.smoothness.follow(number) }
        stream.end().also { lines.cancel() }
    }

    /** Tries a stream that stopped with [stopped] until it plays again. Returns false when no attempt is left. */
    private suspend fun reconnect(source: StreamSource, stopped: Failure, breaks: Breaks): Boolean {
        var failure = stopped
        if (catalogMayBeTheCause(failure)) failure = openWithoutCatalog(source, failure, reconnect = 1) ?: return true
        take(source, failure)
        while (!over && !failure.isFinal && failure != Failure.NOT_SUPPORTED) {
            val wait = breaks.next() ?: return false
            // The picture stands still already, so the user sees the attempt before its wait.
            source.opening(breaks.attempt)
            delay(wait)
            failure = start(source, breaks.attempt) ?: return true
            take(source, failure)
        }
        return false
    }

    /** Opens the stream once. null: the picture or the sound is there. */
    private suspend fun open(source: StreamSource, reconnect: Int?): Failure? {
        source.opening(reconnect)
        val server = when (val ready = parts.servers.ready(permit, account.id, address)) {
            is Ready.Go -> ready.address
            is Ready.Other -> ready.address
            is Ready.Stop -> {
                // Without a network, no server answers the check either. A short interruption has to heal itself.
                val unusable = ready.cause == LoginCheck.NoAnswer || ready.cause is LoginCheck.OtherCode
                if (reconnect != null && unusable) return Failure.NO_SERVER
                stopCause = causeOf(ready.cause)
                return Failure.LOGIN_CHECK_FAILED
            }
        }
        address = server
        val url = source.address(server) ?: return Failure.LOGIN_UNREADABLE
        log.debug("Opens stream {} at address {}", source.number, server.number)
        val stream = parts.streams.open(url, parts.client(), permit, source.startAtMs(), source.number)
        stream.onTracks = { source.tracksChanged(stream) }
        stream.onFormat = { if (named.add(source.number)) logFormat(source.number, it) }
        // A listing with a picture that plays is better than the sound of this one.
        val failure = stream.start() ?: Failure.NOT_SUPPORTED.takeIf { stream.pictureNotSupported && source != sources.last() }
        if (failure == null) {
            running = stream
            source.plays(stream)
        } else {
            log.info("Stream {} did not start: {}", source.number, failure)
        }
        return failure
    }

    /** What a failure means beyond the try that failed. */
    private fun take(source: StreamSource, failure: Failure) {
        lastFailure = failure
        when (failure) {
            Failure.NO_CONNECTION -> address?.let { parts.servers.noAnswer(account.id, it, connected = false) }
            Failure.NO_CONNECTION_AFTER_REDIRECT, Failure.SERVER_ERROR ->
                address?.let { parts.servers.noAnswer(account.id, it, connected = true) }
            Failure.HOST_REFUSED -> stopCause = StopCause.ChannelNotResponding
            Failure.LOGIN_UNREADABLE -> stopCause = StopCause.LoginUnreadable
            Failure.PAUSED -> stopCause = StopCause.UserStopped
            Failure.ENDED -> over = source.isOver()
            else -> Unit
        }
    }

    private fun catalogMayBeTheCause(failure: Failure) =
        catalogRuleOpen && (failure.isRefusal || failure == Failure.BROKEN_OFF)

    /**
     * Opens the stream again while no catalog request runs. If it plays then, the provider counts these requests as
     * connections, and from now on they wait. Returns [failure] if no request was running.
     */
    private suspend fun openWithoutCatalog(source: StreamSource, failure: Failure, reconnect: Int?): Failure? {
        try {
            if (!parts.connections.pauseCatalog(account.id)) return failure
            catalogRuleOpen = false
            log.info("A catalog request was running, tries the stream without it")
            val second = open(source, reconnect)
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
        LoginCheck.NoAnswer, is LoginCheck.OtherCode -> if (parts.device.hasNetwork) StopCause.ProviderUnreachable else StopCause.NoNetwork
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
