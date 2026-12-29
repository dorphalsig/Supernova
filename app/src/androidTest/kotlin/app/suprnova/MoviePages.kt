package app.suprnova

import android.content.res.Resources
import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.graph.CoreGraph
import kotlinx.coroutines.runBlocking

private const val CAST = "Ada Sample, Ben Example, Cleo Placeholder"

/** The long plot of the fake provider begins and ends like this. */
internal const val LONG_PLOT_START = "In a harbor town"
internal const val LONG_PLOT_END = "lit one last time."

/** What the page of one movie of the fake provider must show. A null [plot] or [cast] must not be there. */
internal class MovieTexts(val title: String, private val facts: List<String>, val plot: String?, val cast: String?) {
    val line get() = facts.joinToString("  ·  ")

    /** Whether the texts of the screen are those of this page, and have no plot or cast that the movie does not have. */
    fun areShownBy(shown: List<String>, texts: Resources): Boolean {
        val plots = shown.filter { it.startsWith(LONG_PLOT_START) || it.startsWith("An invented story") }
        val casts = shown.filter { CAST in it }
        return title in shown && line in shown &&
            (if (plot == null) plots.isEmpty() else plots.singleOrNull()?.startsWith(plot) == true) &&
            casts == listOfNotNull(cast?.let { texts.getString(R.string.movie_page_cast, it) }) &&
            texts.getString(R.string.common_loading) !in shown && texts.getString(R.string.movie_page_failed) !in shown
    }
}

/** The movie with every field, the one without a plot and the one with an empty answer. */
internal fun moviePages(texts: Resources): List<MovieTexts> {
    fun length(hours: Int, minutes: Int) = texts.getString(R.string.common_hours_minutes, "$hours", "$minutes")
    return listOf(
        MovieTexts("The Signal Mountain", listOf("2005", "Drama, Adventure", length(1, 53), "7.4"), LONG_PLOT_START, CAST),
        MovieTexts("The Lantern Signal", listOf("2003", "Drama, Adventure", length(1, 53), "7.4"), plot = null, CAST),
        // Only what the list has.
        MovieTexts("The Winter Lantern", listOf("2001", "Drama", "6.0"), plot = null, cast = null),
    )
}

/** The titles of the English movies of the fake provider, in the order of the wall. */
internal fun CoreGraph.englishTitles(): List<String> = runBlocking {
    movieStore.newest(gate.filter(ProfileId(1)), AccountId(1), language = "en", after = null, 8).movies.map { it.name.title }
}
