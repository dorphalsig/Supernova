package app.suprnova.fakeprovider

import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Base64
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

internal fun json(value: Any?): JsonElement = when (value) {
    null -> JsonNull
    is JsonElement -> value
    is Number -> JsonPrimitive(value)
    is Boolean -> JsonPrimitive(value)
    is Map<*, *> -> JsonObject(value.entries.associate { it.key as String to json(it.value) })
    is Iterable<*> -> JsonArray(value.map(::json))
    else -> JsonPrimitive(value.toString())
}

/** The invented lists and guide. Every name here is made up. */
internal object Catalog {
    const val CHANNELS = 40
    const val RADIO_CHANNEL = 40

    /** The last channels have no guide, as with real providers. */
    private const val GUIDED = 30

    private val channelNames = listOf("Sample News", "Sample Sport", "Sample Kids", "Sample Movies", "Sample Music", "Sample Nature")
    private val words = listOf("River", "Mountain", "Silver", "Winter", "Harbor", "Lantern", "Forest", "Signal")

    fun categories(action: String): List<Map<String, Any>> {
        val names = when (action) {
            "get_live_categories" -> listOf("DE | General", "DE | Sport", "EN | General", "For adults")
            "get_vod_categories" -> listOf("DE | Films", "EN | Films")
            else -> listOf("Series EN")
        }
        return names.mapIndexed { i, name -> mapOf("category_id" to "${i + 1}", "category_name" to name, "parent_id" to 0) }
    }

    /** Channels 1 and 2 are the same station in two qualities, so there is another listing to switch to. */
    fun channelName(id: Int): String {
        if (id == RADIO_CHANNEL) return "DE - Sample Radio"
        val station = if (id <= 2) 0 else id - 2
        val name = "${channelNames[station % channelNames.size]} ${station / channelNames.size + 1}"
        return "${if (id % 4 == 3) "EN" else "DE"} - $name ${if (id == 1) "FHD" else "HD"}"
    }

    private fun guideId(id: Int): String = if (id <= GUIDED) "sample${maxOf(id, 2)}.de" else ""

    fun channels(base: String): List<Map<String, Any>> = (1..CHANNELS).map { id ->
        val adult = id == 39
        val category = if (adult) "4" else "${id % 3 + 1}"
        mapOf(
            "num" to id, "name" to channelName(id), "stream_type" to if (id == RADIO_CHANNEL) "radio_streams" else "live",
            "stream_id" to id, "stream_icon" to "$base/logo/$id.png", "epg_channel_id" to guideId(id),
            "added" to "1735884153", "category_id" to category, "category_ids" to listOf(category.toInt()),
            "tv_archive" to if (id % 5 == 0) 1 else 0, "tv_archive_duration" to if (id % 5 == 0) 3 else 0,
            "is_adult" to if (adult) "1" else "0",
        )
    }

    fun movies(base: String): List<Map<String, Any>> = (0 until 16).map { i ->
        val year = 1990 + i
        val title = "The ${words[i % 8]} ${words[(i / 8 + i + 1) % 8]}"
        mapOf(
            "num" to i + 1, "name" to "$title ($year)", "year" to "$year", "stream_id" to 1000 + i,
            "stream_icon" to "$base/logo/m$i.png", "rating" to 5 + i % 5, "added" to "1740562532", "genre" to "Drama",
            "category_id" to "${i % 2 + 1}", "container_extension" to "mp4", "tmdb" to "${900000 + i}",
        )
    }

    fun series(base: String): List<Map<String, Any>> = (0 until 8).map { i ->
        mapOf(
            "num" to i + 1, "name" to "Sample Series ${i + 1}", "series_id" to 2000 + i, "cover" to "$base/logo/s$i.png",
            "genre" to "Drama", "last_modified" to "1740596715", "category_id" to "1",
        )
    }

    /** Entries that are wrong or odd in every way the list rules name. They are added to a list on demand. */
    fun broken(action: String): List<Any?> {
        val idField = if (action == "get_series") "series_id" else "stream_id"
        fun entry(id: Any?, name: Any?, vararg more: Pair<String, Any?>): Map<String, Any?> =
            mapOf(idField to id, "name" to name, "category_id" to "1") + more
        return listOf(
            entry(null, "Broken without ID"),
            entry("abc", "Broken unreadable ID"),
            entry("9001", "Broken number as text", "num" to "7", "added" to 1735884153),
            entry(9002, null),
            entry(9003, "Broken wrong types", "num" to "many", "rating" to listOf(1), "year" to mapOf("a" to 1), "tmdb" to "tt12"),
            entry(9004, "Broken unreadable adult mark", "is_adult" to "maybe"),
            entry(9005, "Broken first of a double ID"),
            entry(9005, "Broken second of a double ID"),
            entry(9006, "Broken unknown category", "category_id" to "99"),
            entry(9007, "Broken number below one", "num" to 0, "url" to "http://example.invalid/live/a/b/1.ts"),
            "not an object",
        )
    }

    fun brokenCategories(): List<Any?> = listOf(mapOf("category_name" to "No ID"), mapOf("category_id" to "98"))

    private fun base64(text: String) = Base64.getEncoder().encodeToString(text.toByteArray())

    private fun hour(now: Instant) = now.epochSecond / 3600 * 3600

    private fun title(channel: Int, hourOfDay: Long) =
        listOf("Morning Report", "The Long Match", "Harbor Stories", "Quiz Night", "Wild Coast")[((channel + hourOfDay) % 5).toInt()]

    fun shortGuide(channel: Int, limit: Int, now: Instant, broken: Boolean): Map<String, Any> {
        val guided = channel in 1..GUIDED
        val good = if (guided) (0 until limit).map { h ->
            val start = hour(now) + h * 3600
            mapOf(
                "id" to "${channel * 100 + h}", "title" to base64(title(maxOf(channel, 2), start / 3600)),
                "description" to base64("An invented program."), "start_timestamp" to "$start",
                "stop_timestamp" to "${start + 3600}", "channel_id" to guideId(channel),
            )
        } else emptyList()
        val bad = if (!broken) emptyList() else listOf(
            mapOf("title" to "%%%", "start_timestamp" to "${hour(now)}", "stop_timestamp" to "${hour(now) + 60}"),
            mapOf("title" to base64("No start"), "stop_timestamp" to "${hour(now) + 60}"),
            mapOf("title" to base64("No stop"), "start_timestamp" to "${hour(now)}"),
        )
        return mapOf("epg_listings" to good + bad)
    }

    private val xmltvTime = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z").withZone(ZoneOffset.UTC)

    /** From 3 hours ago to 48 hours ahead, one program each hour. */
    fun xmltv(now: Instant, broken: Boolean): String = buildString {
        fun time(second: Long) = xmltvTime.format(Instant.ofEpochSecond(second))
        append("""<?xml version="1.0" encoding="UTF-8"?><tv>""")
        for (c in 2..GUIDED) append("""<channel id="${guideId(c)}"><display-name>${channelName(c).substringAfter(" - ")}</display-name></channel>""")
        if (broken) {
            val start = time(hour(now))
            val stop = time(hour(now) + 3600)
            val channel = guideId(2)
            append("""<channel><display-name>No ID</display-name></channel>""")
            append("""<programme channel="$channel" stop="$stop"><title>No start</title></programme>""")
            append("""<programme channel="$channel" start="$start"><title>No stop</title></programme>""")
            append("""<programme channel="$channel" start="$stop" stop="$start"><title>Stop before start</title></programme>""")
            append("""<programme channel="$channel" start="$start" stop="$stop"><desc>No title</desc></programme>""")
            append("""<programme channel="$channel" start="${start.substringBefore(' ')}" stop="${stop.substringBefore(' ')}"><title>No offset</title></programme>""")
        }
        for (c in 2..GUIDED) for (h in -3..47) {
            val start = hour(now) + h * 3600
            append("""<programme channel="${guideId(c)}" start="${time(start)}" stop="${time(start + 3600)}">""")
            append("""<title>${title(c, start / 3600)}</title><desc>An invented program.</desc><category>News</category></programme>""")
        }
        append("</tv>")
    }
}
