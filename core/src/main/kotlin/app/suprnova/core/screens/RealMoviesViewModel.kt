package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Gate
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.MovieKey
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.UserStore
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/** What `movie_language` stores for all languages. */
private const val ALL = "*"

/**
 * The movie wall: pages of the stored movies of one language or of all, newest first. It shows the language chosen last, if it
 * has a movie, otherwise the first of the user's own that has one, otherwise all.
 *
 * While the list is still being read for the first time, the first page is read again whenever the load moves on, until the
 * user asks for a further page. Afterwards the list only changes at the next [open], so it does not move under the user.
 * "Continue watching" always follows the places.
 */
class RealMoviesViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val movies: MovieStore,
    private val history: HistoryStore,
    private val catalog: CatalogStore,
    private val jobs: JobStore,
    private val sync: SyncQueue,
    private val users: UserStore,
    private val languages: MovieLanguages,
    private val device: DeviceFacts,
) : ViewModel(), MoviesViewModel {
    private val shown = MutableStateFlow(
        MoviesState(Content.READING, emptyList(), emptyList(), hasMore = false, language = null, languages = emptyList(), own = emptyList(), problem = null),
    )
    override val state: StateFlow<MoviesState> get() = shown

    /** [choice] is the stored form of the language chosen last, null if never. */
    private class Session(val profile: ProfileId, val filter: Filter, val account: AccountId, val own: List<String>, var choice: String?)

    private var session: Session? = null
    private var following: Job? = null
    private var more: Job? = null

    /** One read at a time, so that a first page never replaces a further one that came in between. */
    private val oneRead = Mutex()
    private var next: MovieKey? = null
    private var furtherPages = false
    private var listWasRead = false

    override fun open() {
        session = null
        restart {
            val opened = newSession() ?: return@restart
            session = opened
            follow(opened)
        }
    }

    override fun chooseLanguage(language: String?) {
        val session = session ?: return
        val choice = language ?: ALL
        session.choice = choice
        log.debug("A language of the movies was chosen")
        viewModelScope.launch { users.saveMovieLanguage(session.profile, choice) }
        restart { follow(session) }
    }

    /** Ends all reads, also one that is on its way, and starts again at the first page. */
    private fun restart(read: suspend () -> Unit) {
        following?.cancel()
        more?.cancel()
        next = null
        furtherPages = false
        following = viewModelScope.launch { read() }
    }

    private suspend fun newSession(): Session? {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        val account = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
        if (profile == null || account == null) {
            log.error("Movies has no account or no profile")
            return null
        }
        val choice = users.profile(profile).first().movieLanguage
        return Session(profile, gate.filter(profile), account, languages.own(device.languages), choice)
    }

    private suspend fun follow(session: Session) = coroutineScope {
        val inProgress = history.continueWatching(session.filter, session.account)
        // Before the movies, because the first focus of the TV depends on it.
        val first = inProgress.first()
        shown.update { it.copy(continueWatching = first) }
        launch { inProgress.collect { rows -> shown.update { it.copy(continueWatching = rows) } } }
        readFirst(session)
        val load = sync.status.map { it.parts[CatalogPart.MOVIES] }
        val job = jobs.jobs(session.account).map { rows -> rows.firstOrNull { it.step.step == SyncStep.MOVIES } }
        // A refused login ends the round before the movies, so their line alone does not tell.
        val problem = sync.status.map { loginProblem(it, CatalogPart.MOVIES) }
        combine(load, job, problem, ::Triple).distinctUntilChanged().conflate().collect { (_, _, login) ->
            shown.update { it.copy(problem = login) }
            val empty = shown.value.content.let { it == Content.LOADING || it == Content.FAILED }
            if (!furtherPages && (empty || !listWasRead)) readFirst(session)
        }
    }

    private suspend fun readFirst(session: Session) = oneRead.withLock {
        // Asked before the movies: a list that ends in between is then read once more.
        val complete = catalog.listState(session.account, ListType.MOVIE).lastComplete != null
        // The own language may arrive late during the first load, so this is decided at each read of the first page.
        val there = movies.languages(session.filter, session.account)
        val language = languageToShow(session, there)
        val rows = movies.newest(session.filter, session.account, language, after = null, Tunables.PAGE_MOVIES)
        val problem = loginProblem(sync.status.value, CatalogPart.MOVIES)
        val content = when {
            rows.movies.isNotEmpty() -> Content.MOVIES
            complete -> Content.NONE
            problem != null || lastTryFailed(session.account) -> Content.FAILED
            else -> Content.LOADING
        }
        // A further page may have been asked for during the read.
        if (furtherPages) return@withLock
        listWasRead = complete
        next = rows.next
        shown.update {
            it.copy(
                content = content, movies = rows.movies, hasMore = rows.next != null,
                language = language, languages = there, own = session.own.filter { code -> code in there }, problem = problem,
            )
        }
    }

    private fun languageToShow(session: Session, there: List<String>): String? = when (val choice = session.choice) {
        ALL -> null
        in there -> choice
        else -> session.own.firstOrNull { it in there }
    }

    private suspend fun lastTryFailed(account: AccountId): Boolean =
        jobs.jobs(account).first().any { it.step.step == SyncStep.MOVIES && it.lastProblem != null }

    override fun showMore() {
        val session = session ?: return
        if (next == null || more?.isActive == true) return
        furtherPages = true
        more = viewModelScope.launch {
            oneRead.withLock {
                val after = next ?: return@withLock
                val rows = movies.newest(session.filter, session.account, shown.value.language, after, Tunables.PAGE_MOVIES)
                next = rows.next
                // A movie that got an older time since the page before would come twice.
                shown.update { it.copy(movies = (it.movies + rows.movies).distinctBy { card -> card.movie }, hasMore = rows.next != null) }
            }
        }
    }
}
