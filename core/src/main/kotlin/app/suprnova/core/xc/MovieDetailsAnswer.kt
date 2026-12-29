package app.suprnova.core.xc

import app.suprnova.core.common.MovieDetails
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

private val DURATION = Regex("""(\d{1,3}):([0-5]\d):([0-5]\d)""")
private val EXTENSION = Regex("[a-z0-9]{1,5}")

/** A `duration_secs` below this holds minutes: some providers put them there. */
private const val SHORTEST_IN_SECONDS = 600

/**
 * The details of a movie by the table "Details of a movie" of xc-requests.md. An `info` that is missing or no object, such
 * as an empty list, gives empty fields. Fields that the table does not name are ignored, also the addresses that can hold
 * the login.
 *
 * @param picture turns a picture address into the form that is stored, `Addresses.withMarks`
 */
internal suspend fun movieDetailsOf(root: JsonObject, picture: suspend (String) -> String?): MovieDetails {
    val info = root["info"] as? JsonObject ?: JsonObject(emptyMap())
    suspend fun address(element: JsonElement?): String? = said(element)?.let { picture(it) }
    val backdrop = info["backdrop_path"].let { if (it is JsonArray) it.firstOrNull { first -> said(first) != null } else it }
    return MovieDetails(
        plot = said(info["plot"]) ?: said(info["description"]),
        cast = said(info["cast"]) ?: said(info["actors"]),
        genre = said(info["genre"]),
        year = yearOf(info["releasedate"]) ?: yearOf(info["release_date"]),
        rating = numberIn(info["rating"])?.takeIf { it > 0 },
        seconds = secondsOf(info),
        picture = address(info["movie_image"]) ?: address(info["cover_big"]),
        backdrop = address(backdrop),
        extension = said((root["movie_data"] as? JsonObject)?.get("container_extension"))?.takeIf { EXTENSION.matches(it) },
    )
}

/** A text that says something. A number is not a text, and "0", "N/A" and white space say nothing. */
private fun said(element: JsonElement?): String? = (element as? JsonPrimitive)
    ?.takeIf { it.isString }?.content?.trim()
    ?.takeUnless { it.isEmpty() || it == "0" || it.equals("N/A", ignoreCase = true) }

/** A number, or a text that holds one. */
private fun numberIn(element: JsonElement?): Double? =
    (element as? JsonPrimitive)?.content?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() }

private fun yearOf(date: JsonElement?): Int? = said(date)?.let { YEAR_FIRST.find(it) }?.groupValues?.get(1)?.toInt()

/** By `duration`, because `duration_secs` is not reliable. */
private fun secondsOf(info: JsonObject): Int? {
    val clock = said(info["duration"])?.let { DURATION.matchEntire(it) }
    if (clock != null) {
        val (hours, minutes, seconds) = clock.destructured
        val total = hours.toInt() * 3600 + minutes.toInt() * 60 + seconds.toInt()
        if (total > 0) return total
    }
    val number = numberIn(info["duration_secs"])?.toInt()?.takeIf { it > 0 } ?: return null
    return if (number < SHORTEST_IN_SECONDS) number * 60 else number
}
