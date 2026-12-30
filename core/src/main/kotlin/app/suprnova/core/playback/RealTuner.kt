package app.suprnova.core.playback

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.TitleId
import app.suprnova.core.connections.Permit
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.UserStore
import app.suprnova.core.xc.StreamAddress
import kotlin.math.sign
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/**
 * Takes the commands of the user, reads the channel, and holds the permit and the states. [Viewing] plays the channel.
 *
 * A command first reads the channel from the database. Until that is done, the channel in use goes on, and a newer
 * command replaces the older one. Creating it reads nothing and creates no player.
 *
 * @param decodable the qualities that the device decodes
 * @param scope runs on main and lives as long as the process
 */
internal class RealTuner(
    private val live: LiveStore,
    private val users: UserStore,
    private val settings: Settings,
    private val holder: PlayerHolder,
    private val parts: PlaybackParts,
    private val tracks: Tracks,
    private val programLock: ProgramLock,
    private val decodable: suspend () -> Set<Quality>,
    private val scope: CoroutineScope,
) : Tuner {
    /** What the user asked for. */
    private data class Wish(val filter: Filter, val title: TitleId, val list: OpenList, val listing: ListingId?)

    override val state = MutableStateFlow<PlayerState>(PlayerState.Idle)
    override val list = MutableStateFlow<OpenList?>(null)
    override val stream = MutableStateFlow<StreamFacts?>(null)

    /** The channel in use. null: Idle. */
    private var current: Wish? = null

    /** The channel that is being read. */
    private var next: Wish? = null

    /** Channel changes that were not applied yet: 2 is two channels up. */
    private var steps = 0

    /** The listings of the channel in use, in the order in which they are tried. */
    private var order: List<PlayableListing> = emptyList()
    private var permit: Permit? = null
    private var permitAccount: AccountId? = null

    private var reading: Job? = null
    private var viewing: Job? = null
    private var lockWatch: Job? = null

    override fun tune(filter: Filter, title: TitleId, list: OpenList, listing: ListingId?) {
        steps = 0
        next = Wish(filter, title, list, listing)
        read()
    }

    override fun step(up: Boolean) {
        if (current == null && next == null) return
        steps += if (up) 1 else -1
        read()
    }

    override fun useList(list: OpenList) {
        next = next?.copy(list = list)
        current = current?.copy(list = list) ?: return
        this.list.value = list
    }

    override fun retry() {
        steps = 0
        next = current ?: return
        read()
    }

    override fun stopTrying() {
        val channel = when (val now = state.value) {
            is PlayerState.Loading -> now.channel
            is PlayerState.Reconnecting -> now.channel
            else -> return
        }
        cancelReading()
        end(channel, StopCause.UserStopped)
    }

    override fun stop() {
        cancelReading()
        endViewing()
        closePermit()
        current = null
        order = emptyList()
        list.value = null
        show(PlayerState.Idle)
    }

    override fun selectAudio(id: String) = withPlayer { player, filter -> tracks.selectAudio(player, filter.profile, id) }

    override fun selectSubtitles(id: String?) = withPlayer { player, filter -> tracks.selectSubtitles(player, filter.profile, id) }

    private fun withPlayer(change: suspend (androidx.media3.common.Player, Filter) -> Unit) {
        val player = holder.player ?: return
        val filter = current?.filter ?: return
        scope.launch { change(player, filter) }
    }

    private fun cancelReading() {
        reading?.cancel()
        next = null
        steps = 0
    }

    /** Reads the channel that the user asked for last, and starts it. */
    private fun read() {
        reading?.cancel()
        reading = scope.launch {
            val asked = applySteps() ?: return@launch
            val channel = live.channelToPlay(asked.filter, asked.title, parts.now())
            // useList can have changed the list since then.
            val wish = next ?: asked
            next = null
            when {
                channel != null -> begin(wish, channel)
                isPlaying() -> log.info("Channel {} is gone, the current one goes on", wish.title.value)
                else -> showGone(wish)
            }
        }
    }

    /**
     * Goes from the wanted channel to its neighbor for each open step. Each step is saved when it is done, so a newer
     * command goes on from there. null: there is nothing to change.
     */
    private suspend fun applySteps(): Wish? {
        while (steps != 0) {
            val from = next ?: current ?: return null
            val account = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
            val title = account?.let { live.neighbor(from.filter, it, from.list, parts.now(), from.title, steps.sign) }
            if (title == null) {
                log.debug("The list has no other channel")
                steps = 0
            } else {
                steps -= steps.sign
                next = from.copy(title = title, listing = null)
            }
        }
        return next
    }

    private fun isPlaying() = state.value.let { it is PlayerState.Loading || it is PlayerState.Playing || it is PlayerState.Reconnecting }

    private fun showGone(wish: Wish) {
        log.info("Channel {} is gone", wish.title.value)
        endViewing()
        closePermit()
        use(wish)
        show(PlayerState.Stopped(null, StopCause.ChannelGone, null))
    }

    private fun use(wish: Wish) {
        current = wish
        list.value = wish.list
    }

    /** Replaces the channel in use. The permit stays, so that no other request takes the connection. */
    private fun begin(wish: Wish, channel: PlayableChannel) {
        endViewing()
        use(wish)
        order = channel.card.listings
        // First, because view() can already end the channel, and with it this watch.
        lockWatch = scope.launch { followLock(wish, channel) }
        if (channel.lockedNow) {
            log.info("Channel {} shows a locked program", wish.title.value)
            closePermit()
            show(PlayerState.Locked(channel))
        } else {
            log.info("Channel {} loads", wish.title.value)
            show(PlayerState.Loading(channel))
            viewing = scope.launch { view(wish, channel) }
        }
    }

    /** Stops the picture and forgets its stream. */
    private fun endViewing() {
        viewing?.cancel()
        lockWatch?.cancel()
        parts.streams.stop()
        stream.value = null
    }

    private suspend fun view(wish: Wish, channel: PlayableChannel) {
        val account = parts.accounts.account(channel.account).first()
        if (account == null) {
            showGone(wish)
            return
        }
        order = inOrder(channel.card.listings, wish.listing, decodable())
        tracks.prepare(parts.streams.player, wish.filter.profile)
        var saved = false
        val saveOnce = {
            if (!saved) scope.launch { users.watched(wish.filter.profile, wish.title, parts.now()) }
            saved = true
        }
        val cause = Viewing(parts, account, order.map { Shown(channel, it, saveOnce) }, permitFor(account)).run()
        end(channel, checkNotNull(cause) { "A channel has no end" })
    }

    /** The permit in use if it belongs to the account, otherwise a new one. */
    private fun permitFor(account: Account): Permit {
        permit?.let { if (it.isOpen && permitAccount == account.id) return it }
        return parts.openPermit(account).also {
            permit = it
            permitAccount = account.id
        }
    }

    private fun closePermit() {
        permit?.close()
        permit = null
        permitAccount = null
    }

    /** The channel stops by itself or by [stopTrying]. A closed permit lets a waiting load go on. */
    private fun end(channel: PlayableChannel, cause: StopCause) {
        log.info("Channel {} stopped", channel.card.title.value)
        val last = stream.value?.current
        endViewing()
        closePermit()
        show(PlayerState.Stopped(channel, cause, order.firstOrNull { it.listing != last }))
    }

    /** Asks again whether the channel may play, each time when [programLock] says so. */
    private suspend fun followLock(wish: Wish, channel: PlayableChannel) {
        var known = channel
        while (true) {
            programLock.waitForChange(known)
            val now = live.channelToPlay(wish.filter, wish.title, parts.now()) ?: return
            if (now.lockedNow != known.lockedNow) {
                // useList can have changed the list since then.
                begin(current ?: wish, now)
                return
            }
            known = now
        }
    }

    /** One listing of the channel. It turns what [Viewing] reports into the states. */
    private inner class Shown(
        private val channel: PlayableChannel, private val listing: PlayableListing, private val onPlays: () -> Unit,
    ) : StreamSource {
        override val number get() = listing.listing.value

        override suspend fun address(server: ServerAddress): StreamAddress? {
            log.debug("Listing {} has quality {} and comes as {}", number, listing.quality, channel.format)
            return parts.api.liveAddress(channel.account, listing.providerId, server, channel.format)
        }

        override fun opening(reconnect: Int?) {
            // The info bar shows the quality of the listing that is tried.
            if (stream.value?.current != listing.listing) stream.value = facts(TrackFacts(), hasVideo = false)
            show(if (reconnect == null) PlayerState.Loading(channel) else PlayerState.Reconnecting(channel, reconnect))
        }

        override fun plays(stream: OpenStream) {
            tracksChanged(stream)
            show(PlayerState.Playing(channel, listing))
            onPlays()
        }

        override fun tracksChanged(stream: OpenStream) {
            this@RealTuner.stream.value = facts(tracks.read(parts.streams.player), stream.hasVideo, stream.pictureNotSupported)
            updateScreen()
        }

        private fun facts(found: TrackFacts, hasVideo: Boolean, pictureNotSupported: Boolean = false) = StreamFacts(
            found.audio, found.subtitles, channel.card.listings, listing.listing, found.soundNotSupported, hasVideo, pictureNotSupported,
        )
    }

    private fun show(new: PlayerState) {
        state.value = new
        updateScreen()
    }

    private fun updateScreen() {
        holder.keepScreenOn = when (val now = state.value) {
            is PlayerState.Loading -> !now.channel.isRadio
            is PlayerState.Reconnecting -> !now.channel.isRadio
            is PlayerState.Playing -> stream.value?.hasVideo == true
            PlayerState.Idle, is PlayerState.Stopped, is PlayerState.Locked -> false
        }
    }
}
