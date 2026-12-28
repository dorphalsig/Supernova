package app.suprnova.core.screens

import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import kotlinx.coroutines.flow.StateFlow

/** The logic of Movies, for TV and tablet. */
interface MoviesViewModel {
    val state: StateFlow<MoviesState>

    /** Reads the first page again. Called when Movies is chosen in the menu, not on the way back from a movie. */
    fun open()

    /** The next page, when the end of the list comes near. */
    fun showMore()
}

/** [continueWatching] stays empty until the story of the places. [hasMore]: [showMore] brings more movies. */
data class MoviesState(val content: Content, val continueWatching: List<MovieInProgress>, val movies: List<MovieCard>, val hasMore: Boolean) {
    enum class Content { READING, MOVIES, LOADING, NONE, FAILED }   // READING: only the title of the page shows
}
