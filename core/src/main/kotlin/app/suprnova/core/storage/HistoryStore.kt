package app.suprnova.core.storage

import app.suprnova.core.catalog.MovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Keeps where each profile left its movies. A place belongs to the movie, not to the provider's number of it. */
interface HistoryStore {
    /** Replaces the place of [movie]. [at] is the time in UTC seconds. A movie that is gone stores nothing. */
    suspend fun savePlace(profile: ProfileId, movie: MovieId, place: Place, at: Long): Written<Unit>

    /** null: never played, opened by mistake, or watched. */
    suspend fun place(profile: ProfileId, movie: MovieId): Place?

    /** The movies that have a [place], the last watched first, at most `CONTINUE_MAX`. It gives a new list after each change. */
    fun continueWatching(filter: Filter, account: AccountId): Flow<List<MovieInProgress>>
}

/** Where a movie was left. [durationMs] 0: not known. */
data class Place(val positionMs: Long, val durationMs: Long)

/** A movie of "Continue watching". [backdrop] is the wide picture of its details, null: none is known and the poster shows. */
data class MovieInProgress(val card: MovieCard, val place: Place, val backdrop: PosterSource? = null)

private val FROM = Tunables.PLACE_FROM.inWholeMilliseconds

/**
 * The places in the table `history`.
 *
 * @param display the thread for reads and for the user's changes
 */
class RealHistoryStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val titles: MovieTitles,
    private val display: CoroutineDispatcher,
) : HistoryStore {
    private val dao = database.historyDao()
    private val users = database.userDao()

    override suspend fun savePlace(profile: ProfileId, movie: MovieId, place: Place, at: Long): Written<Unit> = withContext(display) {
        database.write(cleanup) {
            val listing = dao.movie(movie.value) ?: return@write
            // The provider gave the number of a movie that is gone to this one. Its place must not become one of this movie.
            users.savedEntry(listing.accountId, listing.type, listing.providerId)
                ?.takeUnless { it.isSameMovie(listing) }?.let { users.deleteSaved(it.id) }
            val entry = users.save(listing)
            users.saveHistory(HistoryRow(profile.value, entry, positionMs = place.positionMs, durationMs = place.durationMs, watchedAt = at))
        }
    }

    private fun SavedEntryRow.isSameMovie(now: ListingRow) = rawName == now.rawName || (tmdbId != null && tmdbId == now.tmdbId)

    override suspend fun place(profile: ProfileId, movie: MovieId): Place? = withContext(display) {
        dao.place(profile.value, movie.value, FROM)?.let(::placeOf)
    }

    override fun continueWatching(filter: Filter, account: AccountId): Flow<List<MovieInProgress>> =
        database.invalidationTracker.createFlow("history", "saved_entry", "listing", "listing_category", "category", "movie_details").conflate()
            .map { dao.inProgress(filter.profile.value, account.value, FROM, filter.showsAdult, Tunables.CONTINUE_MAX) }
            .distinctUntilChanged()
            .map { rows -> rows.map { inProgress(it) } }
            .flowOn(display)

    private fun inProgress(row: StoredMovieInProgress): MovieInProgress {
        val card = row.movie.card(titles)
        return MovieInProgress(card, placeOf(row.place), row.backdrop?.let { card.poster.copy(address = it) })
    }

    private fun placeOf(row: StoredPlace) = Place(row.positionMs, row.durationMs)
}
