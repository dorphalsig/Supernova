package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.Tuner
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Gate
import app.suprnova.core.screens.HomeState.Content
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PageKey
import app.suprnova.core.storage.PageRequest
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.storage.UserStore
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * A region that no channel is in. An empty list of regions would not do: SQLite then walks through all channels to find none.
 */
private val NO_REGION = listOf(Scope.Country(""))

/** The lists that the first load reads, in the order in which the progress place names them. */
private val LISTS = listOf(CatalogPart.CHANNELS to ListType.LIVE, CatalogPart.MOVIES to ListType.MOVIE, CatalogPart.SERIES to ListType.SERIES)

/**
 * The rows of Home: the movies to go on with, the channels watched last, the favorites, the topics while both of these are
 * empty, and the newest movies.
 *
 * "Continue watching" follows the places. The channel rows follow the database. The movies are read at [open], and again with every step of their first load. Each row
 * reads no more than it shows, so that a large catalog does not slow Home down. Only the topics count the channels of the
 * region, and they are only read while there is no channel to show.
 */
class RealHomeViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val live: LiveStore,
    private val movies: MovieStore,
    private val history: HistoryStore,
    private val catalog: CatalogStore,
    private val sync: SyncQueue,
    private val users: UserStore,
    private val languages: MovieLanguages,
    private val device: DeviceFacts,
    private val tuner: Tuner,
    private val now: () -> Long,
) : ViewModel(), HomeViewModel {
    private class Session(val profile: ProfileId, val filter: Filter, val account: AccountId)

    private val shown = MutableStateFlow(
        HomeState(
            Content.READING, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), profile = null, progress = null,
        ),
    )
    private val opens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override val state: StateFlow<HomeState> get() = shown
    override val playerOpens: SharedFlow<Unit> get() = opens

    private var session: Session? = null
    private var following: Job? = null

    /** Opens the player as soon as the tuner has a channel. */
    private var opening: Job? = null

    /** Home shows its rows only when all three have been read once, so that no row jumps in above another. */
    private var placesRead = false
    private var channelsRead = false
    private var moviesRead = false

    override fun open() {
        opening?.cancel()
        following?.cancel()
        following = viewModelScope.launch {
            val opened = newSession() ?: return@launch
            session = opened
            shown.update { it.copy(profile = opened.profile) }
            launch { followProgress(opened) }
            launch { followPlaces(opened) }
            launch { followMovies(opened) }
            followChannels(opened)
        }
    }

    private suspend fun newSession(): Session? {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        val account = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
        if (profile == null || account == null) {
            log.error("Home has no account or no profile")
            return null
        }
        return Session(profile, gate.filter(profile), account)
    }

    // Continue watching

    private suspend fun followPlaces(session: Session) = history.continueWatching(session.filter, session.account).collect { rows ->
        placesRead = true
        show { it.copy(continueWatching = rows) }
    }

    // Channels

    private suspend fun followChannels(session: Session) {
        // Without channels of its own, this list of topics is only the favorites and the history. They are cheap to count,
        // and it is read again after each change of the channels, the favorites or the history.
        val stored = live.topics(session.filter, session.account, NO_REGION).map { }
        // The region and the saved language of the profile.
        val profile = users.profile(session.profile).map { }
        // After the load, a region without channels gives way to another one.
        val loaded = sync.status.map { it.parts[CatalogPart.CHANNELS] == PartState.Done }.distinctUntilChanged().map { }
        merge(stored, profile, loaded).conflate().collect { readChannels(session) }
    }

    private suspend fun readChannels(session: Session) {
        val recent = cards(session, ChannelList.Recent(session.profile))
        val favorites = cards(session, ChannelList.Favorites(session.profile))
        val topics = if (recent.isEmpty() && favorites.isEmpty()) topics(session) else emptyList()
        channelsRead = true
        show { it.copy(recent = recent, favorites = favorites, topics = topics) }
    }

    /** The first channels of [list] that a card can play. A favorite that is gone does not count. */
    private suspend fun cards(session: Session, list: ChannelList): List<ChannelCard> {
        val cards = mutableListOf<ChannelCard>()
        var after: PageKey? = null
        val time = now()
        do {
            // No card shows a program, so the window of the programs is empty.
            val page = live.page(session.filter, PageRequest(session.account, OpenList(list, onlyWithGuide = false), after, time, time, time))
            cards += page.rows.map { it.channel }.filterNot { it.isGone }
            after = page.next
        } while (cards.size < Tunables.HOME_ROW_MAX && after != null)
        return cards.take(Tunables.HOME_ROW_MAX)
    }

    /** The topics of the region that Live TV would open with. */
    private suspend fun topics(session: Session): List<TopicRow> {
        val profile = users.profile(session.profile).first()
        val offered = live.scopes(session.filter, session.account).first()
        var region = startRegion(profile, offered, device.country) ?: return emptyList()
        if (sync.status.value.parts[CatalogPart.CHANNELS] == PartState.Done) region = region.afterLoad(profile, offered, device.country)
        return live.topics(session.filter, session.account, region.scopes).first()
            .filter { it.list is ChannelList.InTopic && it.channels > 0 }
    }

    // Movies

    private suspend fun followMovies(session: Session) {
        var listWasRead = readMovies(session)
        sync.status.map { it.parts[CatalogPart.MOVIES] }.distinctUntilChanged().conflate().collect {
            if (!listWasRead) listWasRead = readMovies(session)
        }
    }

    /** The newest movies in the language that Movies would open with. Returns whether their list was read to its end. */
    private suspend fun readMovies(session: Session): Boolean {
        // Asked before the movies: a list that ends in between is then read once more.
        val complete = catalog.listState(session.account, ListType.MOVIE).lastComplete != null
        val choice = users.profile(session.profile).first().movieLanguage
        val there = movies.languages(session.filter, session.account)
        val language = languageToShow(choice, languages.own(device.languages), there)
        val newest = movies.newest(session.filter, session.account, language, after = null, Tunables.HOME_ROW_MAX).movies
        moviesRead = true
        show { it.copy(movies = newest) }
        return complete
    }

    // State

    /** Changes the rows and says what they add up to. */
    private fun show(change: (HomeState) -> HomeState) = shown.update {
        val next = change(it)
        val isEmpty = next.continueWatching.isEmpty() && next.recent.isEmpty() && next.favorites.isEmpty() &&
            next.topics.isEmpty() && next.movies.isEmpty()
        next.copy(
            content = when {
                !placesRead || !channelsRead || !moviesRead -> Content.READING
                isEmpty -> Content.NONE
                else -> Content.ROWS
            },
        )
    }

    private suspend fun followProgress(session: Session): Nothing = sync.status.collect { status ->
        val progress = progressOf(session, status)
        shown.update { it.copy(progress = progress) }
    }

    /** Of the lists that were never read to their end: the first that loads, else that failed, else that waits. */
    private suspend fun progressOf(session: Session, status: CatalogStatus): HomeProgress? {
        val unread = LISTS.filter { (_, type) -> catalog.listState(session.account, type).lastComplete == null }
            .mapNotNull { (part, _) -> status.parts[part]?.let { HomeProgress(part, it) } }
        return unread.firstOrNull { it.state is PartState.Loading }
            ?: unread.firstOrNull { it.state is PartState.Failed }
            ?: unread.firstOrNull { it.state is PartState.Waiting || it.state is PartState.WaitingForPlayback }
    }

    // Player

    override fun watch(title: TitleId, list: ChannelList) {
        val session = session ?: return
        tuner.tune(session.filter, title, OpenList(list, onlyWithGuide = false))
        opening?.cancel()
        opening = viewModelScope.launch {
            // Until the channel is read, the player has nothing to show.
            tuner.state.first { it != PlayerState.Idle }
            opens.emit(Unit)
        }
    }
}
