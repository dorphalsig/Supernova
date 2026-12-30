package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.catalog.Genre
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
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/**
 * The rows of Movies: the newest movies of one language or of all, then of each genre. It shows the language chosen last, if it
 * has a movie, otherwise the first of the user's own that has one, otherwise all.
 *
 * While the list is still being read for the first time, all rows are read again whenever the load moves on, until
 * [userMoved]. Afterwards they only change at the next [open], so no card moves under the user. "Continue watching" always
 * follows the places.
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
        MoviesState(Content.READING, emptyList(), language = null, languages = emptyList(), own = emptyList(), problem = null),
    )
    override val state: StateFlow<MoviesState> get() = shown

    /** [choice] is the stored form of the language chosen last, null if never. */
    private class Session(val profile: ProfileId, val filter: Filter, val account: AccountId, val own: List<String>, var choice: String?)

    private var session: Session? = null
    private var following: Job? = null

    /** Rows were read since the last [restart]. Until then the user sees none of them, and [userMoved] does not count. */
    private var hasRows = false
    private var moved = false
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
        val choice = language ?: ALL_LANGUAGES
        session.choice = choice
        log.debug("A language of the movies was chosen")
        viewModelScope.launch { users.saveMovieLanguage(session.profile, choice) }
        restart { follow(session) }
    }

    override fun userMoved() {
        if (hasRows) moved = true
    }

    /** Ends all reads, also one that is on its way, and starts again. */
    private fun restart(read: suspend () -> Unit) {
        following?.cancel()
        hasRows = false
        moved = false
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
        readRows(session)
        val load = sync.status.map { it.parts[CatalogPart.MOVIES] }
        val job = jobs.jobs(session.account).map { rows -> rows.firstOrNull { it.step.step == SyncStep.MOVIES } }
        // A refused login ends the round before the movies, so their line alone does not tell.
        val problem = sync.status.map { loginProblem(it, CatalogPart.MOVIES) }
        combine(load, job, problem, ::Triple).distinctUntilChanged().conflate().collect { (_, _, login) ->
            shown.update { it.copy(problem = login) }
            val empty = shown.value.content.let { it == Content.LOADING || it == Content.FAILED }
            // With nothing on the page, nothing can move under the user.
            if (empty || !listWasRead && !moved) readRows(session)
        }
    }

    private suspend fun readRows(session: Session) {
        // Asked before the movies: a list that ends in between is then read once more.
        val complete = catalog.listState(session.account, ListType.MOVIE).lastComplete != null
        // The own language may arrive late during the first load, so this is decided at each read.
        val there = movies.languages(session.filter, session.account)
        val language = languageToShow(session.choice, session.own, there)
        val rows = (listOf(null) + Genre.entries).mapNotNull { row(session, language, it) }
        val problem = loginProblem(sync.status.value, CatalogPart.MOVIES)
        val content = when {
            rows.isNotEmpty() -> Content.MOVIES
            complete -> Content.NONE
            problem != null || lastTryFailed(session.account) -> Content.FAILED
            else -> Content.LOADING
        }
        // The user may have moved during the read.
        if (moved) return
        hasRows = rows.isNotEmpty()
        listWasRead = complete
        shown.update {
            it.copy(
                content = content, rows = rows, language = language, languages = there,
                own = session.own.filter { code -> code in there }, problem = problem,
            )
        }
    }

    /** The row of [genre], or "Recently added" for null. No row without a movie. */
    private suspend fun row(session: Session, language: String?, genre: Genre?): MovieRow? {
        val rows = if (genre == null) {
            movies.newest(session.filter, session.account, language, after = null, Tunables.MOVIE_ROW_MAX)
        } else {
            movies.newestOf(session.filter, session.account, language, genre, after = null, Tunables.MOVIE_ROW_MAX)
        }
        return if (rows.movies.isEmpty()) null else MovieRow(genre, rows.movies, hasMore = rows.next != null)
    }

    private suspend fun lastTryFailed(account: AccountId): Boolean =
        jobs.jobs(account).first().any { it.step.step == SyncStep.MOVIES && it.lastProblem != null }
}
