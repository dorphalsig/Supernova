package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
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

    /** Reads the first page again. Called when Movies is chosen in the menu, not on the way back from a movie. */
    fun open()

    /** The next page, when the end of the list comes near. */
    fun showMore()

    /**
     * Saves the choice and reads the first page of it. null: all languages. The old movies stay until the new ones are
     * there, and then [MoviesState.language] changes with them, so the screen starts the list at its top.
     */
    fun chooseLanguage(language: String?)
}

/**
 * [continueWatching] is of all languages, last watched first, and follows each change. It is there before [movies].
 * [hasMore]: [showMore] brings more movies.
 *
 * [language] is the one of [movies]: a code, "" for the movies without one, null for all. [languages] are those that have a
 * movie, and [own] the user's own among them, best first. There is nothing to choose with fewer than two [languages].
 *
 * [problem] is the one of [loginProblem]. With [Content.FAILED], the screen shows its text and "Check login and address".
 */
data class MoviesState(
    val content: Content, val continueWatching: List<MovieInProgress>, val movies: List<MovieCard>, val hasMore: Boolean,
    val language: String?, val languages: List<String>, val own: List<String>,
    val problem: SyncProblem?,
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
        .map { LanguageRow(it, stringResource(R.string.movies_language_not_stated), isOwn = false) }
    return own + all + others + notStated
}

/** The name of a language or a group in the device's language. */
@Composable
private fun languageName(code: String, locale: Locale): String = when (code) {
    "nordic" -> stringResource(R.string.movies_language_nordic)
    "exyu" -> stringResource(R.string.common_area_ex_yugoslavia)
    else -> Locale.forLanguageTag(code).getDisplayLanguage(locale).replaceFirstChar { it.titlecase(locale) }
}
