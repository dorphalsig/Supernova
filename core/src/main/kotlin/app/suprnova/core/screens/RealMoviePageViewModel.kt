package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncStep
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Connections
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.profiles.Filter
import app.suprnova.core.profiles.Gate
import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.core.storage.Settings
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.SyncQueue
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.XcApi
import kotlinx.coroutines.Job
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

private val NOT_OPENED = MoviePageState(card = null, details = null, reading = true, problem = null)
private val GONE = MoviePageState(card = null, details = null, reading = false, problem = null)

/**
 * The page of a movie. The request for its details is an on-screen request and runs in [viewModelScope], so it ends with the
 * page. While the page stands, a change of the movie list is looked at, because the movie may have left the catalog.
 *
 * @param now the time in UTC seconds
 */
class RealMoviePageViewModel(
    private val gate: Gate,
    private val settings: Settings,
    private val movies: MovieStore,
    private val details: DetailsStore,
    private val history: HistoryStore,
    private val api: XcApi,
    private val connections: Connections,
    private val jobs: JobStore,
    private val sync: SyncQueue,
    private val player: TitlePlayer,
    private val now: () -> Long,
) : ViewModel(), MoviePageViewModel {
    private val shown = MutableStateFlow(NOT_OPENED)
    override val state: StateFlow<MoviePageState> get() = shown

    private var page: Job? = null

    /** Plays the movie that the page shows. Null while it shows none. */
    private var start: ((fromMs: Long) -> Unit)? = null

    override fun open(movie: MovieId) {
        page?.cancel()
        start = null
        shown.value = NOT_OPENED
        page = viewModelScope.launch {
            val filter = filter()
            val found = filter?.let { movies.movieToPlay(it, movie) }
            if (filter == null || found == null) {
                shown.value = GONE
                return@launch
            }
            val stored = details.details(movie)
            val due = stored == null || now() - stored.askedAt >= Tunables.DETAILS_KEPT.inWholeSeconds
            val place = history.place(filter.profile, movie)
            start = { fromMs -> player.play(filter, movie, fromMs) }
            shown.value = MoviePageState(found.card, stored?.details, reading = due, problem = null, place)
            // The last place of a movie that was just left can be saved after the page has read it.
            val following = launch {
                history.continueWatching(filter, found.account).collect {
                    val now = history.place(filter.profile, movie)
                    shown.update { it.copy(place = now) }
                }
            }
            val request = if (due) launch { ask(found, hasStored = stored != null) } else null
            val other = awaitChange(filter, found)
            request?.cancel()
            following.cancel()
            start = null
            shown.value = GONE
            // The number has another movie or a new name now, so everything is read again.
            if (other != null) open(movie)
        }
    }

    /** The page is left with this, so its request ends and leaves the connection to the movie. */
    private fun play(fromMs: Long) {
        val play = start ?: return
        page?.cancel()
        play(fromMs)
    }

    override fun play() = play(fromMs = shown.value.place?.positionMs ?: 0)

    override fun playFromStart() = play(fromMs = 0)

    private suspend fun filter(): Filter? {
        val profile = settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let(::ProfileId)
        if (profile == null) log.error("The movie page has no profile")
        return profile?.let { gate.filter(it) }
    }

    /** Asks the provider and keeps the answer. Without a connection or an answer, what is stored stays. */
    private suspend fun ask(movie: PlayableMovie, hasStored: Boolean) {
        log.info("Asking for the details of a movie")
        val answer: MovieDetails? = connections.openForSync(movie.account, onScreen = true)?.use { permit ->
            (api.movieDetails(permit, movie.account, movie.providerId) as? ListResult.Complete)?.value
        }
        if (answer == null) {
            log.info("The details of a movie were not read")
            val problem = if (hasStored) null else Message(R.string.movie_page_failed)
            shown.update { it.copy(reading = false, problem = problem) }
            return
        }
        if (details.saveDetails(movie.card.movie, answer, now()) !is Written.Ok) log.info("The details of a movie were not stored")
        shown.update { it.copy(details = answer, reading = false) }
        log.info("The details of a movie are read")
    }

    /** Returns when a read of the list has taken [movie] out of the catalog, or has given its number another name: with the new card. */
    private suspend fun awaitChange(filter: Filter, movie: PlayableMovie): MovieCard? {
        val load = sync.status.map { it.parts[CatalogPart.MOVIES] }
        val job = jobs.jobs(movie.account).map { rows -> rows.firstOrNull { it.step.step == SyncStep.MOVIES } }
        return combine(load, job, ::Pair).distinctUntilChanged().conflate()
            .map { movies.movie(filter, movie.card.movie) }
            .first { it?.name != movie.card.name }
    }
}
