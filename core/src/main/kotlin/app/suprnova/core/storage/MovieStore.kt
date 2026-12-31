package app.suprnova.core.storage

import app.suprnova.core.catalog.MovieName
import app.suprnova.core.catalog.MovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

private val EXTENSION = Regex("[a-z0-9]{1,5}")

/** Reads the movies for the screens. A movie that the [Filter] hides is never given. */
interface MovieStore {
    /**
     * One page, newest first. [language] is a code, "" for the movies without one, null for all. [after] is the key of the
     * page before it, null for the first page.
     */
    suspend fun newest(filter: Filter, account: AccountId, language: String?, after: MovieKey?, limit: Int): MovieRows

    /** One page, alphabetically by displayed title. [language] is a code, "" for movies without one, null for all. */
    suspend fun alphabetical(
        filter: Filter, account: AccountId, language: String?, after: MovieAlphaKey?, limit: Int,
    ): MovieAlphaRows

    /** The languages that have at least one visible movie, "" among them if a movie has none. In no order. */
    suspend fun languages(filter: Filter, account: AccountId): List<String>
    suspend fun movie(filter: Filter, movie: MovieId): MovieCard?             // null: not visible or gone

    /** The movie with what a request to the provider needs. null: not visible or gone. */
    suspend fun movieToPlay(filter: Filter, movie: MovieId): PlayableMovie?
}

/** The place of a movie in "newest first". */
data class MovieKey(val added: Long, val movie: Long)
data class MovieRows(val movies: List<MovieCard>, val next: MovieKey?)        // next null: the end of the list
data class MovieAlphaKey(val sortKey: String, val movie: Long)
data class MovieAlphaRows(val movies: List<MovieCard>, val next: MovieAlphaKey?)
data class MovieCard(val movie: MovieId, val name: MovieName, val year: Int?, val genre: String?, val rating: Double?, val poster: PosterSource)

/** [providerId] is the provider's number of the movie, [extension] the one of the list, null if it names no usable one. */
data class PlayableMovie(val card: MovieCard, val account: AccountId, val providerId: Long, val extension: String?) {
    /**
     * The provider can give the number of a movie to another one at any time, and then [MovieId] stays. This tells whether
     * [other], read earlier under the same number, is this movie. A name that only got another mark is the same movie.
     */
    fun isSame(other: PlayableMovie): Boolean = card.name.title == other.card.name.title
}

/**
 * The movies in the table `listing`, with their names cut.
 *
 * @param display the thread for reads of the screens
 */
class RealMovieStore(
    database: AppDatabase,
    private val titles: MovieTitles,
    private val display: CoroutineDispatcher,
) : MovieStore {
    private val dao = database.movieDao()

    override suspend fun newest(filter: Filter, account: AccountId, language: String?, after: MovieKey?, limit: Int): MovieRows = withContext(display) {
        val added = after?.added ?: Long.MAX_VALUE
        val last = after?.movie ?: Long.MAX_VALUE
        // One more than asked tells whether there is a next page.
        val rows = if (language == null) {
            dao.newest(account.value, added, last, filter.showsAdult, limit + 1)
        } else {
            dao.newestOfLanguage(account.value, language, added, last, filter.showsAdult, limit + 1)
        }
        val page = rows.take(limit)
        val next = page.lastOrNull()?.takeIf { rows.size > limit }?.let { MovieKey(it.added, it.id) }
        MovieRows(page.map { it.card(titles) }, next)
    }

    override suspend fun alphabetical(
        filter: Filter, account: AccountId, language: String?, after: MovieAlphaKey?, limit: Int,
    ): MovieAlphaRows = withContext(display) {
        val sortKey = after?.sortKey ?: ""
        val last = after?.movie ?: 0
        val rows = if (language == null) {
            dao.alphabetical(account.value, sortKey, last, filter.showsAdult, limit + 1)
        } else {
            dao.alphabeticalOfLanguage(account.value, language, sortKey, last, filter.showsAdult, limit + 1)
        }
        val page = rows.take(limit)
        val next = page.lastOrNull()?.takeIf { rows.size > limit }?.let { MovieAlphaKey(it.sortKey, it.id) }
        MovieAlphaRows(page.map { it.card(titles) }, next)
    }

    override suspend fun languages(filter: Filter, account: AccountId): List<String> = withContext(display) {
        dao.languages(account.value, filter.showsAdult)
    }

    override suspend fun movie(filter: Filter, movie: MovieId): MovieCard? = withContext(display) {
        dao.movie(movie.value, filter.showsAdult)?.card(titles)
    }

    override suspend fun movieToPlay(filter: Filter, movie: MovieId): PlayableMovie? = withContext(display) {
        dao.movie(movie.value, filter.showsAdult)?.let { row ->
            PlayableMovie(row.card(titles), AccountId(row.accountId), row.providerId, row.extension?.takeIf { EXTENSION.matches(it) })
        }
    }
}

/** The card with the name cut. */
internal fun StoredMovie.card(titles: MovieTitles): MovieCard {
    val name = titles.cut(rawName)
    return MovieCard(MovieId(id), name, year ?: name.year, genre, rating, PosterSource(AccountId(accountId), picture, name.title))
}
