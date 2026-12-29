package app.suprnova.core.xc

import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

/** A year in brackets, as providers write it behind a title. */
private val YEAR_IN_NAME = Regex("""[(\[]((?:19|20)\d\d)[)\]]""")

/** A date begins with its year. */
internal val YEAR_FIRST = Regex("""^\s*((?:19|20)\d\d)(?!\d)""")
private val YEARS = 1900..2099

/** A category, or null without an ID. Without a name the ID is the name. */
internal fun categoryOf(element: JsonElement): CategoryEntry? {
    val fields = element as? JsonObject ?: return null
    val id = fields["category_id"].text() ?: return null
    return CategoryEntry(id, fields["category_name"].text() ?: id)
}

/** The provider's number of a list entry, or null if it can't be read. */
internal fun idOf(element: JsonElement, type: ListType): Long? =
    (element as? JsonObject)?.get(if (type == ListType.SERIES) "series_id" else "stream_id").number()

/**
 * One entry of a list by the table "Lists" of xc-requests.md, or null without a name.
 * A field with the wrong type counts as missing.
 *
 * @param requested the category that was asked for, or "" for the whole list
 * @param picture turns a picture address into the form that is stored, `Addresses.withMarks`
 */
internal suspend fun entryOf(
    fields: JsonObject, id: Long, type: ListType, requested: String, picture: suspend (String) -> String?,
): ProviderEntry? {
    val name = fields["name"].text() ?: return null
    val live = type == ListType.LIVE
    val stored = fields[if (type == ListType.SERIES) "cover" else "stream_icon"].text()?.let { picture(it) }
    val added = fields[if (type == ListType.SERIES) "last_modified" else "added"]
    val catchUp = if (live && fields["tv_archive"].number() == 1L) {
        fields["tv_archive_duration"].number()?.toInt()?.coerceAtLeast(0) ?: 0
    } else {
        0
    }
    val year = if (live) null else yearOf(fields, name)
    val tmdb = if (live) null else tmdbOf(fields["tmdb"]) ?: tmdbOf(fields["tmdb_id"])
    val extension = if (type == ListType.MOVIE) fields["container_extension"].text() else null
    // The raw fields of database.md, "Fingerprint".
    val print = if (live) {
        fingerprint(name, fields["num"].raw(), stored, fields["epg_channel_id"].raw(), added.raw(), catchUp, fields["stream_type"].raw(), fields["is_adult"].raw())
    } else {
        fingerprint(name, stored, added.raw(), fields["rating"].raw(), fields["genre"].raw(), year, tmdb, extension, fields["is_adult"].raw())
    }
    return ProviderEntry(
        id = id,
        name = name,
        number = if (live) fields["num"].number()?.takeIf { it in 1..Int.MAX_VALUE }?.toInt() else null,
        picture = stored,
        added = added.number(),
        categories = categoriesOf(fields).ifEmpty { listOf(requested) },
        adult = adultOf(fields["is_adult"]),
        guideId = if (live) fields["epg_channel_id"].text() else null,
        isRadio = live && fields["stream_type"].text()?.contains("radio", ignoreCase = true) == true,
        catchUpDays = catchUp,
        year = year,
        tmdbId = tmdb,
        rating = if (live) null else fields["rating"].text()?.trim()?.toDoubleOrNull()?.takeIf { it.isFinite() },
        genre = if (live) null else fields["genre"].text(),
        extension = extension,
        fingerprint = print,
    )
}

/**
 * The programs of a short guide, or null if [root] is not one. All belong to the guide channel `stream:` and the number.
 * An entry without a readable title, start or stop is left out.
 */
internal fun shortGuideOf(root: JsonElement, channel: Long): List<GuideEntry>? {
    val listings = (root as? JsonObject)?.get("epg_listings") as? JsonArray ?: return null
    return listings.mapNotNull { element ->
        val fields = element as? JsonObject ?: return@mapNotNull null
        val title = decoded(fields["title"]) ?: return@mapNotNull null
        val start = fields["start_timestamp"].number() ?: return@mapNotNull null
        val stop = fields["stop_timestamp"].number() ?: return@mapNotNull null
        GuideEntry("stream:$channel", start, stop, title, decoded(fields["description"]).orEmpty(), emptyList(), emptyList(), null, null)
    }
}

/** A Base64 text of UTF-8, or null if it can't be read or says nothing. */
private fun decoded(element: JsonElement?): String? = try {
    element.text()?.let { String(Base64.getDecoder().decode(it.trim()), Charsets.UTF_8) }?.takeIf { it.isNotBlank() }
} catch (_: IllegalArgumentException) {
    null
}

private fun categoriesOf(fields: JsonObject): List<String> =
    (fields["category_ids"] as? JsonArray)?.mapNotNull { it.text() }?.distinct()?.takeIf { it.isNotEmpty() }
        ?: listOfNotNull(fields["category_id"].text())

/** Anything that is there and is not clearly 0 counts as adult. */
private fun adultOf(element: JsonElement?): AdultField = when {
    element == null || element is JsonNull -> AdultField.MISSING
    element.number() == 0L -> AdultField.NO
    else -> AdultField.YES
}

private fun yearOf(fields: JsonObject, name: String): Int? =
    fields["year"].number()?.takeIf { it in YEARS }?.toInt()
        ?: YEAR_IN_NAME.findAll(name).lastOrNull()?.groupValues?.get(1)?.toInt()
        ?: listOf("release_date", "releaseDate").firstNotNullOfOrNull { key ->
            fields[key].text()?.let { YEAR_FIRST.find(it) }?.groupValues?.get(1)?.toInt()
        }

/** A whole number above 0. In a text such as `123-movie` the digits before the dash count. */
private fun tmdbOf(element: JsonElement?): Long? = element.text()?.trim()?.substringBefore('-')?.toLongOrNull()?.takeIf { it > 0 }

/** A number or a text that says something. A boolean, a list or an object counts as missing. */
private fun JsonElement?.text(): String? = (this as? JsonPrimitive)
    ?.takeUnless { it is JsonNull || (!it.isString && (it.content == "true" || it.content == "false")) }
    ?.content?.takeIf { it.isNotBlank() }

private fun JsonElement?.number(): Long? = text()?.trim()?.toLongOrNull()

/** The field as the provider sent it, for the fingerprint. */
private fun JsonElement?.raw(): String? = when (this) {
    null, JsonNull -> null
    is JsonPrimitive -> content
    else -> toString()
}

/** The first 8 bytes of the SHA-256 of the fields, with U+0000 between them. */
private fun fingerprint(vararg fields: Any?): Long {
    val text = fields.joinToString("\u0000") { it?.toString().orEmpty() }
    return ByteBuffer.wrap(MessageDigest.getInstance("SHA-256").digest(text.toByteArray())).long
}
