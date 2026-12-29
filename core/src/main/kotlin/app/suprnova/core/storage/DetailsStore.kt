package app.suprnova.core.storage

import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

/** Keeps what the provider told about the movies that were opened. [CatalogStore] drops them when a movie's entry changes. */
interface DetailsStore {
    /** null: never stored, or dropped. */
    suspend fun details(movie: MovieId): StoredDetails?

    /** Replaces what was stored. [at] is the time of the request in UTC seconds. A movie that is gone stores nothing. */
    suspend fun saveDetails(movie: MovieId, details: MovieDetails, at: Long): Written<Unit>
}

data class StoredDetails(val details: MovieDetails, val askedAt: Long)

/**
 * The details in the table `movie_details`.
 *
 * @param store the thread for writing
 * @param display the thread for reads of the screens
 */
class RealDetailsStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val store: CoroutineDispatcher,
    private val display: CoroutineDispatcher,
) : DetailsStore {
    private val dao = database.detailsDao()

    override suspend fun details(movie: MovieId): StoredDetails? = withContext(display) {
        dao.details(movie.value)?.let {
            val details = MovieDetails(
                it.plot, it.castNames, it.genre, it.year, it.rating, it.seconds, it.picture, it.backdrop, it.extension,
            )
            StoredDetails(details, it.askedAt)
        }
    }

    override suspend fun saveDetails(movie: MovieId, details: MovieDetails, at: Long): Written<Unit> = withContext(store) {
        database.write(cleanup) {
            // A read of the list may have deleted the movie while its details were on the way.
            if (dao.exists(movie.value)) {
                dao.save(
                    MovieDetailsRow(
                        movie.value, at, details.plot, details.cast, details.genre, details.year, details.rating, details.seconds,
                        details.picture, details.backdrop, details.extension,
                    ),
                )
            }
        }
    }
}
