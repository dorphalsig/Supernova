package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.catalog.Genre
import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import kotlinx.coroutines.flow.StateFlow
import java.text.Collator
import java.util.Locale

/** What `movie_language` stores for all languages. */
internal const val ALL_LANGUAGES = "*"

/**
 * The language that the movies show with, on Movies and on Home: the saved [choice] if it has a movie, otherwise the first of
 * [own] that has one, otherwise all (null). [there] are the languages that have a movie.
 */
internal fun languageToShow(choice: String?, own: List<String>, there: List<String>): String? = when (choice) {
    ALL_LANGUAGES -> null
    in there -> choice
    else -> own.firstOrNull { it in there }
}

/** The logic of Movies, for TV and tablet. */
interface MoviesViewModel {
    val state: StateFlow<MoviesState>

    /** Reads all rows again. Called when Movies is chosen in the menu, not on the way back from a movie. */
    fun open()

    /**
     * Saves the choice and reads all rows of it. null: all languages. The old rows stay until the new ones are there, and
     * then [MoviesState.language] changes with them, so the screen starts the page at its top.
     */
    fun chooseLanguage(language: String?)

    /** The focus left the first card, or the page or a row was scrolled. The rows then stand still until the next [open]. */
    fun userMoved()
}

/**
 * One row of Movies: the newest movies of [genre], or "Recently added" for null. [hasMore]: there are more, which the movie
 * list shows.
 */
data class MovieRow(val genre: Genre?, val movies: List<MovieCard>, val hasMore: Boolean)

/**
 * [continueWatching] is of all languages, last watched first, and follows each change. It is there before [rows].
 *
 * [rows] are those with a movie, from top to bottom: "Recently added", the genres in the order of their numbers, Sports last.
 *
 * [language] is the one of [rows]: a code, "" for the movies without one, null for all. [languages] are those that have a
 * movie, and [own] the user's own among them, best first. There is nothing to choose with fewer than two [languages].
 *
 * [problem] is the one of [loginProblem]. With [Content.FAILED], the screen shows its text and "Check login and address".
 */
data class MoviesState(
    val content: Content, val continueWatching: List<MovieInProgress>,
    val language: String?, val languages: List<String>, val own: List<String>,
    val problem: SyncProblem?,
    val rows: List<MovieRow> = emptyList(),
) {
    enum class Content { READING, MOVIES, LOADING, NONE, FAILED }   // READING: only the title of the page shows
}

/** One row of the language list. [language] is what [MoviesViewModel.chooseLanguage] takes. */
data class LanguageRow(val language: String?, val name: String, val isOwn: Boolean)

/**
 * The rows of the language list in their order, for TV and tablet: the user's own languages, "All languages", the others by
 * name, and "Not stated" last.
 */
@Composable
fun languageRows(state: MoviesState): List<LanguageRow> {
    val locale = LocalConfiguration.current.locales[0]
    val own = state.own.map { LanguageRow(it, languageName(it, locale), isOwn = true) }
    val all = LanguageRow(null, stringResource(R.string.movies_all_languages), isOwn = false)
    val others = (state.languages - state.own.toSet() - MovieLanguages.NOT_STATED)
        .map { LanguageRow(it, languageName(it, locale), isOwn = false) }
        .sortedWith(compareBy(Collator.getInstance(locale)) { it.name })
    val notStated = state.languages.filter { it == MovieLanguages.NOT_STATED }
        .map { LanguageRow(it, languageName(it, locale), isOwn = false) }
    return own + all + others + notStated
}

/** The name of the row of [genre] on Movies, for TV and tablet. null is "Recently added". */
@Composable
fun genreName(genre: Genre?): String = stringResource(
    when (genre) {
        null -> R.string.movies_recently_added
        Genre.ACTION -> R.string.common_theme_action
        Genre.COMEDY -> R.string.common_theme_comedy
        Genre.DRAMA -> R.string.common_theme_drama
        Genre.THRILLER -> R.string.common_theme_thriller
        Genre.CRIME -> R.string.common_theme_crime
        Genre.HORROR -> R.string.common_theme_horror
        Genre.SCIFI -> R.string.common_theme_scifi
        Genre.ROMANCE -> R.string.common_theme_romance
        Genre.FAMILY -> R.string.common_theme_family
        Genre.ANIMATION -> R.string.common_theme_animation
        Genre.ANIME -> R.string.common_theme_anime
        Genre.DOCUMENTARY -> R.string.common_topic_documentary
        Genre.WAR_HISTORY -> R.string.common_theme_war
        Genre.MUSIC -> R.string.common_topic_music
        Genre.WESTERN -> R.string.common_theme_western
        Genre.REALITY -> R.string.common_theme_reality
        Genre.SOAP -> R.string.common_theme_soap
        Genre.SPORTS -> R.string.common_topic_sports
    },
)

/** The name of a language or a group in the device's language. */
@Composable
internal fun languageName(code: String, locale: Locale): String = when (code) {
    MovieLanguages.NOT_STATED -> stringResource(R.string.movies_language_not_stated)
    "nordic" -> stringResource(R.string.movies_language_nordic)
    "exyu" -> stringResource(R.string.common_area_ex_yugoslavia)
    else -> Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}
