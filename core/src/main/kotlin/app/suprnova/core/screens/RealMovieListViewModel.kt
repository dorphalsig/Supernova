package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.catalog.Genre
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Tunables
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Gate
import app.suprnova.core.storage.MovieKey
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.Settings
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("screens")

/** The movie list: pages of the movies of one row of Movies. Pages that were read stay until the next [open]. */
class RealMovieListViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val movies: MovieStore,
) : ViewModel(), MovieListViewModel {
    private val shown = MutableStateFlow(MovieListState(null, null, emptyList(), hasMore = false, reading = true))
    override val state: StateFlow<MovieListState> get() = shown

    private class Session(val filter: Filter, val account: AccountId)

    private var session: Session? = null
    private var read: Job? = null
    private var next: MovieKey? = null

    override fun open(genre: Genre?, language: String?) {
        read?.cancel()
        session = null
        next = null
        shown.value = MovieListState(genre, language, emptyList(), hasMore = false, reading = true)
        read = viewModelScope.launch {
            session = newSession()
            readPage(after = null)
        }
    }

    override fun showMore() {
        val after = next ?: return
        if (read?.isActive == true) return
        read = viewModelScope.launch { readPage(after) }
    }

    private suspend fun newSession(): Session? {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        val account = settings.get(SettingName.ACCOUNT_IN_USE)?.toLongOrNull()?.let(::AccountId)
        if (profile == null || account == null) {
            log.error("The movie list has no account or no profile")
            return null
        }
        return Session(gate.filter(profile), account)
    }

    private suspend fun readPage(after: MovieKey?) {
        val session = session ?: return shown.update { it.copy(reading = false) }
        val (genre, language) = shown.value.let { it.genre to it.language }
        val page = if (genre == null) {
            movies.newest(session.filter, session.account, language, after, Tunables.PAGE_MOVIES)
        } else {
            movies.newestOf(session.filter, session.account, language, genre, after, Tunables.PAGE_MOVIES)
        }
        next = page.next
        // A movie that got an older time since the page before would come twice.
        shown.update {
            it.copy(movies = (it.movies + page.movies).distinctBy { card -> card.movie }, hasMore = page.next != null, reading = false)
        }
    }
}
