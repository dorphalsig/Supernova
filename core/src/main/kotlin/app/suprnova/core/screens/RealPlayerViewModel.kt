package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Message
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.Tuner
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Gate
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.ProgramStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.UserStore
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

private val NOTHING_ON = NowNext(null, null)

/** The value of player_hint_seen once the hint was used. */
private const val SEEN = "1"

/**
 * The logic of the player screen: info bar, channel list, other lists, options and typed numbers. The list in use is always
 * [Tuner.list], so another list lasts until playback stops. Everything runs on main, the stores move their work to their
 * own threads.
 *
 * @param now the time in UTC seconds
 */
class RealPlayerViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val users: UserStore,
    private val live: LiveStore,
    private val programs: ProgramStore,
    private val device: DeviceFacts,
    private val tuner: Tuner,
    private val now: () -> Long,
) : ViewModel(), PlayerViewModel {
    /** Who watches. */
    private class Session(val filter: Filter, val account: AccountId, val profile: ProfileId, val windows: ListWindows)

    /** Begins with the state of the tuner. The player page closes at Idle only if it has seen another state before. */
    private val shown = MutableStateFlow(emptyPlayerState().copy(player = tuner.state.value))
    override val state: StateFlow<PlayerScreenState> get() = shown

    private var session: Session? = null
    private var savedRegions: List<Scope> = emptyList()

    /** The region of the other lists. Null until they are opened. */
    private val region = MutableStateFlow<Region?>(null)

    private var player: PlayerState = PlayerState.Idle

    /** The channel in use. Null: none, or one that is gone. */
    private var title: TitleId? = null

    /** The tuner's channel is not read again after a change of the favorites, so the heart comes from here. */
    private var favorite: Pair<TitleId, Boolean>? = null

    /** The info bar is still owed for a channel that loads or has changed. */
    private var announce = true

    /** Whether the hint of the player was seen. Null until the setting is read. */
    private var hintSeen: Boolean? = null

    private var window: ListWindow? = null

    private var infoTime: Job? = null
    private var facts: Job? = null

    /** The one job that reads [window]. */
    private var channelRead: Job? = null

    /** What the panel that was asked for last still has to read. */
    private var panelWork: Job? = null
    private var numberEntry: Job? = null

    init {
        viewModelScope.launch { readHint() }
        viewModelScope.launch { start() }
    }

    private suspend fun readHint() {
        val seen = settings.get(SettingName.PLAYER_HINT_SEEN) == SEEN
        // A touch or a step that came first counts.
        if (hintSeen != null) return
        hintSeen = seen
        shown.update { it.copy(showHint = !seen) }
    }

    /** The first touch or step: the hint is gone for good. True if it was on the screen. */
    private fun useHint(): Boolean {
        if (hintSeen == true) return false
        hintSeen = true
        val wasShown = shown.value.showHint
        shown.update { it.copy(showHint = false) }
        // If it is not saved, the hint shows once more with the next view model.
        viewModelScope.launch { settings.set(SettingName.PLAYER_HINT_SEEN, SEEN) }
        return wasShown
    }

    private suspend fun start() {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        val account = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
        if (profile == null || account == null) {
            log.error("The player has no account or no profile")
            return
        }
        val filter = gate.filter(profile)
        val session = Session(filter, account, profile, ListWindows(live, filter, account, now))
        this.session = session
        viewModelScope.launch { tuner.state.collect(::follow) }
        viewModelScope.launch { tuner.stream.collect { stream -> shown.update { it.copy(stream = stream) } } }
        viewModelScope.launch {
            tuner.list.collect { list ->
                shown.update { it.copy(list = list) }
                if (list != null && shown.value.panel == PlayerScreenState.Panel.CHANNELS) readChannels()
            }
        }
        viewModelScope.launch {
            combine(users.profile(profile), live.scopes(filter, account), ::Pair).collect { (who, offered) ->
                savedRegions = who.scopes
                // The saved regions come first in the picker.
                val (saved, others) = offered.partition { it.scope in savedRegions }
                shown.update { it.copy(scopes = saved.sortedBy { row -> savedRegions.indexOf(row.scope) } + others) }
            }
        }
        viewModelScope.launch {
            region.filterNotNull().collectLatest { chosen ->
                live.topics(filter, account, chosen.scopes).collect { rows -> shown.update { it.copy(lists = rows.filter { row -> row.channels > 0 }) } }
            }
        }
        viewModelScope.launch {
            live.changes.conflate().collect {
                refresh()
                if (shown.value.panel == PlayerScreenState.Panel.CHANNELS) readChannels()?.join()
            }
        }
        log.info("Player started")
    }

    // The channel and the info bar

    private fun follow(state: PlayerState) {
        val wasIdle = player == PlayerState.Idle
        player = state
        val channel = state.channel?.card?.title
        // The options belong to one channel that loads or plays.
        val hasProblem = state is PlayerState.Reconnecting || state is PlayerState.Stopped || state is PlayerState.Locked
        if (channel != title || hasProblem) closeOptionsPanel()
        if (channel != title) {
            title = channel
            favorite = null
            announce = true
            facts?.cancel()
            shown.update { it.copy(nowNext = NOTHING_ON) }
            refresh()
        }
        showPlayer()
        when (state) {
            is PlayerState.Loading -> {
                announce = true
                infoTime?.cancel()
                setInfo(shown.value.panel == PlayerScreenState.Panel.NONE)
            }
            is PlayerState.Playing -> if (announce) {
                announce = false
                if (shown.value.panel == PlayerScreenState.Panel.NONE) showInfo()
            }
            PlayerState.Idle -> {
                hideInfo()
                if (!wasIdle) reset()
            }
            is PlayerState.Reconnecting, is PlayerState.Stopped, is PlayerState.Locked -> hideInfo()
        }
    }

    /** Playback has stopped: nothing of this viewing stays. */
    private fun reset() {
        closePanel()
        channelRead?.cancel()
        numberEntry?.cancel()
        window = null
        region.value = null
        shown.update { it.copy(channels = emptyList(), lists = emptyList(), typedNumber = null, message = null) }
    }

    private fun showPlayer() {
        val known = favorite?.takeIf { it.first == title }
        shown.update { it.copy(player = if (known == null) player else player.withFavorite(known.second)) }
    }

    /** Reads what is on now and next, and whether the channel is a favorite. */
    private fun refresh() {
        val session = session ?: return
        val channel = title ?: return
        facts?.cancel()
        facts = viewModelScope.launch {
            val nowNext = programs.nowAndNext(session.filter, channel, now())
            shown.update { it.copy(nowNext = nowNext) }
            val card = live.channelToPlay(session.filter, channel, now())?.card ?: return@launch
            favorite = channel to card.isFavorite
            showPlayer()
        }
    }

    private fun setInfo(visible: Boolean) = shown.update { it.copy(infoVisible = visible) }

    private fun showInfo() {
        setInfo(true)
        infoTime?.cancel()
        infoTime = viewModelScope.launch {
            delay(Tunables.INFO_BAR_TIME)
            setInfo(false)
        }
    }

    private fun hideInfo() {
        infoTime?.cancel()
        setInfo(false)
    }

    /**
     * Shows or hides the info bar of a playing channel. While it loads, the bar stays. The touch that removes the hint
     * only shows the bar.
     */
    override fun touch() {
        val removedHint = useHint()
        if (player !is PlayerState.Playing) return
        if (shown.value.infoVisible && !removedHint) {
            hideInfo()
        } else {
            refresh()
            showInfo()
        }
    }

    // Panels

    private fun openPanel(panel: PlayerScreenState.Panel) {
        panelWork?.cancel()
        if (panel != PlayerScreenState.Panel.NONE) hideInfo()
        shown.update { it.copy(panel = panel) }
    }

    override fun closePanel() = openPanel(PlayerScreenState.Panel.NONE)

    private fun closeOptionsPanel() {
        if (shown.value.panel == PlayerScreenState.Panel.OPTIONS) closePanel()
    }

    override fun showOptions() {
        openPanel(PlayerScreenState.Panel.OPTIONS)
        refresh()
    }

    // The channel list

    override fun showChannelList() {
        openPanel(PlayerScreenState.Panel.CHANNELS)
        // It opens at the playing channel each time.
        window = null
        readChannels()
    }

    /** Reads the channel list again where it stands, or opens the list in use at the playing channel. */
    private fun readChannels(): Job? {
        val session = session ?: return null
        val list = tuner.list.value ?: return null
        channelRead?.cancel()
        val older = window?.takeIf { it.request.list == list }
        if (older == null) {
            window = null
            shown.update { it.copy(channels = emptyList()) }
        }
        return viewModelScope.launch {
            show(if (older == null) session.windows.open(list, title) else session.windows.again(older, focused = null))
        }.also { channelRead = it }
    }

    private fun show(newer: ListWindow) {
        window = newer
        shown.update { it.copy(channels = newer.rows) }
    }

    /** The screen asks again with every step near the end, so one reading is on its way at most. */
    override fun showMore(forward: Boolean) {
        val session = session ?: return
        val current = window ?: return
        if (channelRead?.isActive == true) return
        channelRead = viewModelScope.launch { session.windows.more(current, forward)?.let(::show) }
    }

    override fun watch(title: TitleId) {
        // A favorite that is gone has nothing to play.
        if (shown.value.channels.any { it.channel.title == title && it.channel.isGone }) return
        val list = tuner.list.value ?: return
        tune(title, list, listing = null)
        closePanel()
    }

    // The other lists

    override fun showLists() {
        val session = session ?: return
        val list = tuner.list.value ?: return
        openPanel(PlayerScreenState.Panel.LISTS)
        panelWork = viewModelScope.launch { setRegion(regionOfList(session, list.list)) }
    }

    /** The region of [list]. Favorites and history have none, so they get the one that Live TV shows. */
    private suspend fun regionOfList(session: Session, list: ChannelList): Region {
        val scopes = when (list) {
            is ChannelList.InTopic -> list.scopes
            is ChannelList.All -> list.scopes
            is ChannelList.Favorites, is ChannelList.Recent -> {
                val who = users.profile(session.profile).first()
                val offered = live.scopes(session.filter, session.account).first()
                return startRegion(who, offered, device.country) ?: Region(ScopeChoice.One(Scope.Everything), listOf(Scope.Everything))
            }
        }
        val choice = scopes.singleOrNull()?.let { ScopeChoice.One(it) } ?: ScopeChoice.MyRegions
        return Region(choice, scopes)
    }

    private fun setRegion(chosen: Region) {
        shown.update { it.copy(scope = chosen.choice, lists = if (region.value == chosen) it.lists else emptyList()) }
        region.value = chosen
    }

    override fun chooseScope(scope: ScopeChoice) {
        panelWork?.cancel()
        setRegion(regionOf(scope, savedRegions))
    }

    override fun useList(list: ChannelList) {
        val session = session ?: return
        panelWork?.cancel()
        panelWork = viewModelScope.launch {
            val isPlain = isPlainList(list, live.facts(session.filter, session.account, list, now()))
            // "Only with guide" does not apply to plain lists.
            val onlyWithGuide = !isPlain && settings.get(SettingName.ONLY_WITH_GUIDE) == "1"
            log.debug("Another list was chosen")
            tuner.useList(OpenList(list, onlyWithGuide))
            showChannelList()
        }
    }

    // Commands to the tuner

    private fun tune(title: TitleId, list: OpenList, listing: ListingId?) {
        val session = session ?: return
        tuner.tune(session.filter, title, list, listing)
    }

    override fun step(up: Boolean) {
        useHint()
        closeOptionsPanel()
        tuner.step(up)
    }

    override fun retry() = tuner.retry()

    override fun stopTrying() = tuner.stopTrying()

    override fun chooseQuality(listing: ListingId) {
        val channel = title ?: return
        val list = tuner.list.value ?: return
        tune(channel, list, listing)
    }

    override fun otherListing() {
        val other = (player as? PlayerState.Stopped)?.otherListing ?: return
        chooseQuality(other.listing)
    }

    override fun chooseAudio(id: String) = tuner.selectAudio(id)

    override fun chooseSubtitles(id: String?) = tuner.selectSubtitles(id)

    override fun toggleFavorite() {
        val session = session ?: return
        val card = shown.value.player.channel?.card ?: return
        // A tap on the heart keeps the controls of the tablet open.
        if (shown.value.infoVisible && player is PlayerState.Playing) showInfo()
        viewModelScope.launch {
            val written = if (card.isFavorite) users.removeFavorite(session.profile, card.title) else users.addFavorite(session.profile, card.title)
            if (written !is Written.Ok) {
                // The player shows no short message.
                log.info("The favorite of channel {} was not saved", card.title.value)
                return@launch
            }
            favorite = card.title to !card.isFavorite
            showPlayer()
        }
    }

    // Typed numbers

    override fun digit(value: Int) {
        val typed = shown.value.typedNumber.orEmpty() + value
        shown.update { it.copy(typedNumber = typed, message = null) }
        numberEntry?.cancel()
        numberEntry = viewModelScope.launch {
            delay(Tunables.NUMBER_ENTRY_TIME)
            val session = session
            // A number that is too long for an Int is no channel either.
            val channel = typed.toIntOrNull()?.let { number -> session?.let { live.channelByNumber(it.filter, it.account, number) } }
            shown.update { it.copy(typedNumber = null) }
            if (channel != null) {
                tune(channel, OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false), listing = null)
                return@launch
            }
            // The text takes the place of the number.
            shown.update { it.copy(message = Message(R.string.player_unknown_number)) }
            delay(Tunables.NUMBER_ENTRY_TIME)
            shown.update { it.copy(message = null) }
        }
    }
}

private fun emptyPlayerState() = PlayerScreenState(
    player = PlayerState.Idle, nowNext = NOTHING_ON, stream = null, infoVisible = false, showHint = false, panel = PlayerScreenState.Panel.NONE,
    channels = emptyList(), scope = ScopeChoice.One(Scope.Everything), scopes = emptyList(), lists = emptyList(), list = null,
    typedNumber = null, message = null,
)

/** The channel of a state. Null when Idle, and for a channel that is gone. */
internal val PlayerState.channel: PlayableChannel? get() = when (this) {
    PlayerState.Idle -> null
    is PlayerState.Loading -> channel
    is PlayerState.Playing -> channel
    is PlayerState.Reconnecting -> channel
    is PlayerState.Stopped -> channel
    is PlayerState.Locked -> channel
}

private fun PlayerState.withFavorite(isFavorite: Boolean): PlayerState {
    fun PlayableChannel.marked() = copy(card = card.copy(isFavorite = isFavorite))
    return when (this) {
        PlayerState.Idle -> this
        is PlayerState.Loading -> copy(channel = channel.marked())
        is PlayerState.Playing -> copy(channel = channel.marked())
        is PlayerState.Reconnecting -> copy(channel = channel.marked())
        is PlayerState.Stopped -> copy(channel = channel?.marked())
        is PlayerState.Locked -> copy(channel = channel.marked())
    }
}
