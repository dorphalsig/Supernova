package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.catalog.Genre
import app.suprnova.core.storage.MovieCard
import kotlinx.coroutines.flow.StateFlow

/** The logic of the movie list, all movies of one row of Movies, for TV and tablet. */
interface MovieListViewModel {
    val state: StateFlow<MovieListState>

    /** Reads the first page of the row of [genre], null for "Recently added". [language] is the one of Movies. */
    fun open(genre: Genre?, language: String?)

    /** The next page, when fewer than two screens of cards are left. */
    fun showMore()
}

/**
 * [movies] are those of the row of [genre] in [language], newest first. [hasMore]: [MovieListViewModel.showMore] brings more.
 * [reading]: the first page is not there yet.
 */
data class MovieListState(val genre: Genre?, val language: String?, val movies: List<MovieCard>, val hasMore: Boolean, val reading: Boolean)

/** The title of the movie list, such as "Movies: Thriller  ·  German", for TV and tablet. */
@Composable
fun movieListTitle(state: MovieListState): String {
    val title = stringResource(R.string.movie_list_title, stringResource(R.string.common_movies), genreName(state.genre))
    val language = state.language ?: return title
    return stringResource(R.string.common_two_parts, title, languageName(language, LocalConfiguration.current.locales[0]))
}
