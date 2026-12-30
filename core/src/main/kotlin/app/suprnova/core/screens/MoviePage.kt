package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.Place
import kotlinx.coroutines.flow.StateFlow
import java.text.NumberFormat
import kotlin.math.roundToInt

/** The logic of the page of one movie, for TV and tablet. */
interface MoviePageViewModel {
    val state: StateFlow<MoviePageState>

    /**
     * Shows what the list knows about [movie], then the stored details, then the answer of the provider if there are no
     * details or they are too old. The request ends when the page is left.
     */
    fun open(movie: MovieId)

    /** Plays the movie of the page from [MoviePageState.place], without one from its start. The page has to show a movie. */
    fun play()

    /** As [play], but always from the start. */
    fun playFromStart()
}

/**
 * [card] null and not [reading]: the movie is gone. [reading]: it is being read from the database, or with a [card] its
 * details are being asked for. [problem] stands in the place of the plot. [place]: where to go on. null: there is nothing to
 * go on with.
 */
data class MoviePageState(
    val card: MovieCard?, val details: MovieDetails?, val reading: Boolean, val problem: Message?, val place: Place? = null,
)

/**
 * The facts of the line below the title, in their order. The details go before the list, and a fact that neither has is left
 * out.
 */
@Composable
fun movieFacts(card: MovieCard, details: MovieDetails?): List<String> {
    val locale = LocalConfiguration.current.locales[0]
    // A year has no separator between its thousands.
    val year = (details?.year ?: card.year)?.takeIf { it > 0 }
        ?.let { NumberFormat.getIntegerInstance(locale).apply { isGroupingUsed = false }.format(it) }
    val rating = (details?.rating ?: card.rating)?.takeIf { it > 0 }?.let {
        NumberFormat.getInstance(locale).apply { minimumFractionDigits = 1; maximumFractionDigits = 1 }.format(it)
    }
    val length = details?.seconds?.let { lengthText(it) }
    return listOfNotNull(year, details?.genre ?: card.genre, length, rating, card.name.mark, card.name.rest)
        .filter { it.isNotBlank() }
}

/** The time that is left of [place] in hours and minutes, such as "48 min". Null without a length or below half a minute. */
@Composable
fun lengthLeft(place: Place): String? =
    if (place.durationMs <= 0) null else lengthText(((place.durationMs - place.positionMs) / 1000).toInt())

/** The share of the movie before [place], from 0 to 1, for the bar. Null without a length. */
fun placeShare(place: Place): Float? =
    if (place.durationMs <= 0) null else (place.positionMs.toFloat() / place.durationMs).coerceIn(0f, 1f)

/** The length in hours and minutes, or null below half a minute. */
@Composable
private fun lengthText(seconds: Int): String? {
    val minutes = (seconds / 60.0).roundToInt()
    val hours = minutes / 60
    val rest = minutes % 60
    return when {
        minutes <= 0 -> null
        hours == 0 -> stringResource(R.string.common_minutes, numberText(rest))
        rest == 0 -> stringResource(R.string.common_hours, numberText(hours))
        else -> stringResource(R.string.common_hours_minutes, numberText(hours), numberText(rest))
    }
}

/** The picture of the list, otherwise the one of the details. */
fun moviePoster(card: MovieCard, details: MovieDetails?): PosterSource =
    if (card.poster.address != null) card.poster else card.poster.copy(address = details?.picture)

/** The wide picture behind the page. Without an address nothing shows. */
fun movieBackdrop(card: MovieCard, details: MovieDetails?): PosterSource = card.poster.copy(address = details?.backdrop)
