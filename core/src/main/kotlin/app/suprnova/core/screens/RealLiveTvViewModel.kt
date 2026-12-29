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
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.storage.UserStore
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import java.time.LocalDate
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.plus
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The logic of Live TV: region, menu, chips, pages, focus and typed numbers. It follows the player all the time, also while
 * the player covers it. Everything runs on main, the stores move their work to their own threads.
 *
 * The functions of the guide do nothing yet. [MoveFavorites] has those for the order of the favorites.
 *
 * @param now the time in UTC seconds
 */
class RealLiveTvViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val users: UserStore,
    private val live: LiveStore,
    private val sync: SyncQueue,
    private val device: DeviceFacts,
    private val tuner: Tuner,
    private val now: () -> Long,
) : ViewModel(), LiveTvViewModel {
    /** Who watches, and what. */
    private class Session(val filter: Filter, val account: AccountId, val profile: ProfileId, val windows: ListWindows)

    /** What the player shows: its list and its channel. */
    private data class Tuned(val list: OpenList?, val title: TitleId?)

    private val shown = MutableStateFlow(emptyState())
    private val opens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val state: StateFlow<LiveTvState> get() = shown
    override val playerOpens: SharedFlow<Unit> get() = opens

    private var session: Session? = null
    private var savedRegions: List<Scope> = emptyList()

    private var profile: Profile? = null
    private var offered: List<ScopeCount> = emptyList()

    /** The region that was saved or chosen last. [region] differs from it while it has no channels. */
    private var asked: Region? = null

    /** Null until the region is known. It changes in [enter] only. */
    private var region: Region? = null

    /** Reads the topics of [region]. */
    private var topicsWork: Job? = null

    /** Whether the topics of [region] are there. Before that no list opens, because it could be one of the old region. */
    private var isRegionRead = false

    /** The list that was asked for last. Its rows may still be loading. */
    private var wanted: OpenList? = null

    /** The rows of the open list. Null until the first list is read, and from the choice of a region until its list is read. */
    private var window: ListWindow? = null
    private var topicsKnown = false
    private var channelsDone = false

    /** Everything that changes [window] runs here, one after the other. Opening a list ends what was there before it. */
    private val listWork: CoroutineScope = viewModelScope + SupervisorJob(viewModelScope.coroutineContext.job)
    private val oneAtATime = Mutex()
    private val pagesOnTheWay = mutableSetOf<Boolean>()

    /** Several changes during one reading lead to one more reading. */
    private val changed = Channel<Unit>(Channel.CONFLATED)

    private var numberEntry: Job? = null

    /** Opens the player as soon as the tuner has a channel. */
    private var opening: Job? = null
    private var messageTime: Job? = null
    private val favorites = MoveFavorites()

    init {
        viewModelScope.launch { start() }
    }

    private suspend fun start() {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        val account = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
        if (profile == null || account == null) {
            log.error("Live TV has no account or no profile")
            return
        }
        val filter = gate.filter(profile)
        val session = Session(filter, account, profile, ListWindows(live, filter, account, now))
        this.session = session
        viewModelScope.launch { followPlayer() }
        viewModelScope.launch { sync.status.collect { status -> shown.update { it.copy(problem = loginProblem(status, CatalogPart.CHANNELS)) } } }
        viewModelScope.launch {
            sync.status.map { it.parts[CatalogPart.CHANNELS] == PartState.Done }.distinctUntilChanged().collect {
                channelsDone = it
                showRegion()
                showStatus()
            }
        }
        viewModelScope.launch { combine(users.profile(profile), live.scopes(filter, account), ::Pair).collect { (who, offered) -> showRegions(who, offered) } }
        viewModelScope.launch { live.changes.collect { changed.send(Unit) } }
        viewModelScope.launch { for (change in changed) listWork.launch { readAgain(session) }.join() }
        log.info("Live TV started")
    }

    // Region and menu

    private fun showRegions(who: Profile, counts: List<ScopeCount>) {
        profile = who
        offered = counts
        savedRegions = who.scopes
        asked = asked?.let { regionOf(it.choice, savedRegions) } ?: startRegion(who, counts, device.country)
        showRegion()
        // The saved regions come first in the picker.
        val (saved, others) = offered.partition { it.scope in savedRegions }
        shown.update { it.copy(scopes = saved.sortedBy { row -> savedRegions.indexOf(row.scope) } + others) }
        // Without a region there are no channels, so the topics are known to be empty.
        if (region == null) topicsKnown = true
        showStatus()
    }

    /** After a finished load, a region without channels gives way to the one for no saved region. The saved one stays. */
    private fun showRegion() {
        val who = profile ?: return
        val wanted = asked
        val next = if (wanted == null || !channelsDone || wanted.scopes.any(::hasChannels)) {
            wanted
        } else {
            startRegion(who.copy(lastScope = null), offered, device.country) ?: wanted
        }
        if (next != null) enter(next)
    }

    /**
     * Shows the name of [next] and takes the rows of the old region away in the same step, so nobody sees or taps them under the
     * new name. [showTopics] opens the list of the new region.
     */
    private fun enter(next: Region) {
        val session = session ?: return
        if (next == region) return
        region = next
        isRegionRead = false
        window = null
        listWork.coroutineContext.cancelChildren()
        shown.update { it.copy(scope = next.choice, rows = emptyList(), firstRow = 0, focused = null, chips = emptyList(), chip = null) }
        topicsWork?.cancel()
        topicsWork = viewModelScope.launch {
            live.topics(session.filter, session.account, next.scopes).collect { showTopics(next, it) }
        }
    }

    private fun hasChannels(scope: Scope) = scope == Scope.Everything || offered.any { it.scope == scope && it.channels > 0 }

    private fun showTopics(chosen: Region, rows: List<TopicRow>) {
        val topics = rows.filter { it.channels > 0 }
        topicsKnown = true
        shown.update { it.copy(topics = topics) }
        val last = wanted
        val isNewRegion = !isRegionRead
        if (topics.isNotEmpty()) isRegionRead = true
        when {
            topics.isEmpty() -> Unit
            last == null -> openList(tuner.list.value ?: OpenList(firstList(chosen, topics), onlyWithGuide = false))
            isNewRegion -> openList(OpenList(last.list.inRegion(chosen, topics), onlyWithGuide = false))
            // LiveStore.changes does not cover favorites and history. The topics follow them.
            last.list is ChannelList.Favorites || last.list is ChannelList.Recent -> changed.trySend(Unit)
        }
        showStatus()
    }

    /** Favorites if there is one, otherwise the first topic. A region that has only event slots has no topic. */
    private fun firstList(chosen: Region, topics: List<TopicRow>): ChannelList =
        (topics.firstOrNull { it.list is ChannelList.Favorites } ?: topics.firstOrNull { it.list is ChannelList.InTopic })?.list
            ?: ChannelList.All(chosen.scopes)

    override fun chooseScope(scope: ScopeChoice) {
        val session = session ?: return
        log.debug("Another region was chosen")
        val chosen = regionOf(scope, savedRegions)
        asked = chosen
        enter(chosen)
        viewModelScope.launch {
            if (users.saveLastScope(session.profile, scope.stored) == Written.StorageFull) say(Message(R.string.common_storage_full))
            sync.start(session.account, SyncQueue.Reason.OPENED)
        }
    }

    private fun showStatus() = shown.update {
        it.copy(
            status = when {
                !topicsKnown -> ScreenStatus.LOADING
                it.topics.isEmpty() -> when {
                    !channelsDone -> ScreenStatus.STILL_LOADING_CATALOG
                    // The topics of the region that has them are on the way.
                    offered.any { row -> row.channels > 0 } -> ScreenStatus.LOADING
                    else -> ScreenStatus.EMPTY
                }
                // Between two regions the screen stays without rows, so the TV keeps its focus.
                window == null && it.status != ScreenStatus.READY -> ScreenStatus.LOADING
                else -> ScreenStatus.READY
            },
        )
    }

    // Lists, pages and focus

    override fun open(list: ChannelList) = openList(OpenList(list, onlyWithGuide = false))

    override fun chooseChip(chip: Chip?) {
        when (val list = shown.value.list) {
            is ChannelList.InTopic -> open(list.copy(chip = chip))
            is ChannelList.All -> if (chip == null || chip is Chip.OfCountry) open(list.copy(chip = chip))
            is ChannelList.Favorites, is ChannelList.Recent -> Unit
        }
    }

    /**
     * The old list stays in [state] until the first page of [list] is there, so list and rows always belong together. While a new
     * region is read, [list] is only noted, and [showTopics] opens the one of the new region in its place.
     */
    private fun openList(list: OpenList) {
        val session = session ?: return
        wanted = list
        if (!isRegionRead) return
        listWork.coroutineContext.cancelChildren()
        listWork.launch {
            oneAtATime.withLock {
                val layout = layoutOf(session, list.list)
                val playing = shown.value.playing
                val opened = session.windows.open(list, playing)
                val focused = playing?.takeIf { it in opened } ?: opened.rows.firstOrNull()?.channel?.title
                shown.update {
                    val chips = if (it.list.withoutChip() == list.list.withoutChip()) it.chips else emptyList()
                    it.copy(list = list.list, chip = list.list.chosenChip, chips = chips, layout = layout, onlyWithGuide = list.onlyWithGuide)
                }
                show(opened, focused)
            }
            readChips(session, list.list)
        }
    }

    private suspend fun layoutOf(session: Session, list: ChannelList): LiveTvState.Layout {
        // The other lists are always a grid, and counting all channels takes time.
        val isPlain = list is ChannelList.InTopic && isPlainList(list, live.facts(session.filter, session.account, list, now()))
        return if (isPlain) LiveTvState.Layout.PLAIN_LIST else LiveTvState.Layout.GRID
    }

    private suspend fun readChips(session: Session, list: ChannelList) {
        val chips = when (list) {
            is ChannelList.InTopic -> live.chips(session.filter, session.account, list.scopes, list.topic, now())
            is ChannelList.All -> live.chips(session.filter, session.account, list.scopes, null, now())
            is ChannelList.Favorites, is ChannelList.Recent -> emptyList()
        }
        shown.update { it.copy(chips = chips) }
    }

    private fun show(newer: ListWindow, focused: TitleId?) {
        window = newer
        shown.update {
            it.copy(rows = newer.rows, firstRow = newer.firstRow, focused = focused, windowStart = newer.request.from, now = newer.request.now)
        }
        showStatus()
    }

    override fun focus(title: TitleId, time: Long) = shown.update { it.copy(focused = title) }

    /** The screen asks again with every step near the end, so one page for each direction is on its way at most. */
    override fun showMore(forward: Boolean) {
        val session = session ?: return
        if (!pagesOnTheWay.add(forward)) return
        listWork.launch {
            oneAtATime.withLock {
                val more = window?.let { session.windows.more(it, forward) } ?: return@withLock
                show(more, shown.value.focused)
            }
        }.invokeOnCompletion { pagesOnTheWay -= forward }
    }

    private suspend fun readAgain(session: Session) {
        oneAtATime.withLock {
            val older = window ?: return
            val newer = session.windows.again(older, shown.value.focused)
            // The user may have moved the focus while the store was reading.
            show(newer, shown.value.focused?.let { older.closest(it, newer) } ?: newer.rows.firstOrNull()?.channel?.title)
        }
        readChips(session, shown.value.list)
    }

    // Player

    private suspend fun followPlayer() {
        var last = Tuned(null, null)
        combine(tuner.list, tuner.state) { list, state -> Tuned(list, state.title) }.distinctUntilChanged().collect { tuned ->
            shown.update { it.copy(playing = tuned.title) }
            val isNewList = tuned.list != null && tuned.list != last.list
            val isNewChannel = tuned.title != null && tuned.title != last.title
            last = tuned
            // The first list opens with the menu, and it asks the player itself.
            if (wanted == null || tuned.list == null) return@collect
            when {
                (isNewList || isNewChannel) && tuned.list != wanted -> openList(tuned.list)
                isNewChannel -> focusPlaying(tuned.title)
            }
        }
    }

    private fun focusPlaying(title: TitleId) {
        val session = session ?: return
        listWork.launch {
            oneAtATime.withLock {
                val current = window ?: return@withLock
                val moved = if (title in current) current else session.windows.around(current.request, title) ?: return@withLock
                show(moved, title)
            }
        }
    }

    override fun watch(title: TitleId, listing: ListingId?) {
        // The tap was on a row of the old region that the screen has not taken away yet.
        if (window == null) return
        val state = shown.value
        // A favorite that is gone has nothing to play.
        if (state.rows.any { it.channel.title == title && it.channel.isGone }) return
        tune(title, OpenList(state.list, state.onlyWithGuide), listing)
    }

    private fun tune(title: TitleId, list: OpenList, listing: ListingId?) {
        val session = session ?: return
        tuner.tune(session.filter, title, list, listing)
        opening?.cancel()
        opening = viewModelScope.launch {
            // Until the channel is read, the player has nothing to show. If the user leaves the app before, it stays closed.
            tuner.state.first { it != PlayerState.Idle }
            opens.emit(Unit)
        }
    }

    override fun digit(value: Int) {
        val typed = shown.value.typedNumber.orEmpty() + value
        shown.update { it.copy(typedNumber = typed) }
        numberEntry?.cancel()
        numberEntry = viewModelScope.launch {
            delay(Tunables.NUMBER_ENTRY_TIME)
            val session = session
            // A number that is too long for an Int is no channel either.
            val title = typed.toIntOrNull()?.let { number -> session?.let { live.channelByNumber(it.filter, it.account, number) } }
            shown.update { it.copy(typedNumber = null) }
            if (title == null) {
                say(Message(R.string.player_unknown_number))
            } else {
                tune(title, OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false), listing = null)
            }
        }
    }

    override fun leave() {
        // A number that is still being typed must not start a channel on the next screen.
        numberEntry?.cancel()
        opening?.cancel()
        shown.update { it.copy(typedNumber = null) }
        tuner.stop()
    }

    private fun say(message: Message) {
        shown.update { it.copy(message = message) }
        messageTime?.cancel()
        messageTime = viewModelScope.launch {
            delay(Tunables.MESSAGE_TIME)
            shown.update { it.copy(message = null) }
        }
    }

    // The order of the favorites

    override fun startMove(savedEntry: Long) = favorites.start(savedEntry)
    override fun moveTo(row: Int) = favorites.moveTo(row)
    override fun finishMove(save: Boolean) = favorites.finish(save)

    // The guide grid: these do nothing yet

    override fun jumpToNow() = Unit
    override fun jumpToEvening() = Unit
    override fun jumpToDay(day: LocalDate) = Unit
    override fun setOnlyWithGuide(on: Boolean) = Unit
    override fun moveTime(forward: Boolean) = Unit
    override fun toggleFavorite(title: TitleId) = Unit
    override fun removeGone(savedEntry: Long) = Unit
    override fun openUnnamedSlots(open: Boolean) = Unit
}

private fun emptyState() = LiveTvState(
    scope = ScopeChoice.One(Scope.Everything), scopes = emptyList(), topics = emptyList(), list = ChannelList.All(listOf(Scope.Everything)),
    layout = LiveTvState.Layout.GRID, chips = emptyList(), chip = null, moving = null, rows = emptyList(), firstRow = 0,
    events = emptyList(), unnamed = UnnamedSlots(0, isOpen = false, rows = emptyList()),
    windowStart = 0, now = 0, eveningLabel = Evening(0, isTomorrow = false), days = emptyList(), onlyWithGuide = false,
    details = null, focused = null, playing = null, guideAge = null, typedNumber = null, message = null, status = ScreenStatus.LOADING, problem = null,
)

private val ChannelList.chosenChip: Chip? get() = when (this) {
    is ChannelList.InTopic -> chip
    is ChannelList.All -> chip
    is ChannelList.Favorites, is ChannelList.Recent -> null
}

private fun ChannelList.withoutChip(): ChannelList = when (this) {
    is ChannelList.InTopic -> copy(chip = null)
    is ChannelList.All -> copy(chip = null)
    is ChannelList.Favorites, is ChannelList.Recent -> this
}

private val PlayerState.title: TitleId? get() = when (this) {
    PlayerState.Idle -> null
    is PlayerState.Loading -> channel
    is PlayerState.Playing -> channel
    is PlayerState.Reconnecting -> channel
    is PlayerState.Stopped -> channel
    is PlayerState.Locked -> channel
}?.card?.title
