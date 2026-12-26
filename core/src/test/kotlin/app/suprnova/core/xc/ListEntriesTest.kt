package app.suprnova.core.xc

import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Each field of the table "Lists" as missing, as text, as number and as nonsense. The values are JSON as sent.
 * null stands for a field that is left out.
 */
class ListEntriesTest {
    private val nonsense = listOf("\"nonsense\"", "{\"a\":1}", "[{}]", "true", "null", "\"\"")

    private fun entry(type: ListType, vararg fields: Pair<String, String?>): ProviderEntry? = runBlocking {
        val all = linkedMapOf<String, String?>("name" to "\"Sample\"") + fields
        val json = all.filterValues { it != null }.entries.joinToString(",", "{", "}") { "\"${it.key}\":${it.value}" }
        entryOf(Json.parseToJsonElement(json) as JsonObject, 1, type, "asked") { "marked:$it" }
    }

    /** [field] missing, as text, as number and as each kind of nonsense gives [missing], [value], [value] and [missing]. */
    private fun <T> check(type: ListType, field: String, sent: Int, value: T, missing: T, read: (ProviderEntry) -> T) {
        assertEquals("$field missing", missing, read(entry(type)!!))
        assertEquals("$field as text", value, read(entry(type, field to "\"$sent\"")!!))
        assertEquals("$field as number", value, read(entry(type, field to "$sent")!!))
        for (wrong in nonsense) assertEquals("$field as $wrong", missing, read(entry(type, field to wrong)!!))
    }

    /** The same for a field that holds any text: a word counts as it is. */
    private fun text(type: ListType, field: String, read: (ProviderEntry) -> String?, stored: (String) -> String = { it }) {
        assertNull(read(entry(type)!!))
        assertEquals(stored("word"), read(entry(type, field to "\"word\"")!!))
        assertEquals(stored("7"), read(entry(type, field to "7")!!))
        for (wrong in nonsense.drop(1)) assertNull("$field as $wrong", read(entry(type, field to wrong)!!))
    }

    @Test
    fun numbers() {
        check(ListType.LIVE, "num", 7, 7, null) { it.number }
        assertNull(entry(ListType.LIVE, "num" to "0")!!.number)
        check(ListType.LIVE, "added", 5, 5L, null) { it.added }
        check(ListType.MOVIE, "added", 5, 5L, null) { it.added }
        check(ListType.SERIES, "last_modified", 5, 5L, null) { it.added }
        check(ListType.MOVIE, "year", 1999, 1999, null) { it.year }
        check(ListType.SERIES, "tmdb", 12, 12L, null) { it.tmdbId }
        check(ListType.MOVIE, "tmdb_id", 12, 12L, null) { it.tmdbId }
        check(ListType.MOVIE, "rating", 8, 8.0, null) { it.rating }
    }

    @Test
    fun texts() {
        text(ListType.LIVE, "stream_icon", { it.picture }, { "marked:$it" })
        text(ListType.MOVIE, "stream_icon", { it.picture }, { "marked:$it" })
        text(ListType.SERIES, "cover", { it.picture }, { "marked:$it" })
        text(ListType.LIVE, "epg_channel_id", { it.guideId })
        text(ListType.MOVIE, "genre", { it.genre })
        text(ListType.MOVIE, "container_extension", { it.extension })
    }

    @Test
    fun theName() {
        assertNull(entry(ListType.LIVE, "name" to null))
        assertEquals("Word", entry(ListType.LIVE, "name" to "\"Word\"")!!.name)
        assertEquals("7", entry(ListType.LIVE, "name" to "7")!!.name)
        for (wrong in nonsense.drop(1)) assertNull(wrong, entry(ListType.LIVE, "name" to wrong))
    }

    @Test
    fun theIds() {
        for ((type, field) in listOf(ListType.LIVE to "stream_id", ListType.MOVIE to "stream_id", ListType.SERIES to "series_id")) {
            fun id(sent: String) = idOf(Json.parseToJsonElement(sent), type)
            assertNull(id("{}"))
            assertEquals(3L, id("{\"$field\":\"3\"}"))
            assertEquals(3L, id("{\"$field\":3}"))
            for (wrong in nonsense) assertNull(wrong, id("{\"$field\":$wrong}"))
            assertNull(id("\"no object\""))
        }
    }

    @Test
    fun theCategories() {
        fun categories(vararg fields: Pair<String, String?>) = entry(ListType.LIVE, *fields)!!.categories
        assertEquals(listOf("asked"), categories())
        assertEquals(listOf("2"), categories("category_id" to "\"2\""))
        assertEquals(listOf("2"), categories("category_id" to "2"))
        assertEquals(listOf("3", "4"), categories("category_ids" to "[3,\"4\",3]", "category_id" to "2"))
        for (wrong in nonsense.drop(1)) {
            assertEquals(wrong, listOf("asked"), categories("category_id" to wrong))
            assertEquals(wrong, listOf("2"), categories("category_ids" to wrong, "category_id" to "2"))
        }
    }

    @Test
    fun theCategoryEntry() {
        fun category(sent: String) = categoryOf(Json.parseToJsonElement(sent))
        assertNull(category("{\"category_name\":\"a\"}"))
        assertNull(category("7"))
        assertEquals(CategoryEntry("1", "a"), category("{\"category_id\":1,\"category_name\":\"a\"}"))
        assertEquals(CategoryEntry("1", "5"), category("{\"category_id\":\"1\",\"category_name\":5}"))
        for (wrong in nonsense.drop(1)) {
            assertNull(wrong, category("{\"category_id\":$wrong}"))
            assertEquals(CategoryEntry("1", "1"), category("{\"category_id\":1,\"category_name\":$wrong}"))
        }
    }

    @Test
    fun theAdultMark() {
        fun adult(sent: String?) = entry(ListType.LIVE, "is_adult" to sent)!!.adult
        assertEquals(AdultField.MISSING, adult(null))
        assertEquals(AdultField.MISSING, adult("null"))
        for (no in listOf("0", "\"0\"")) assertEquals(AdultField.NO, adult(no))
        for (yes in listOf("1", "\"1\"", "2", "\"nonsense\"", "\"\"", "true", "false", "{}", "[]")) assertEquals(yes, AdultField.YES, adult(yes))
    }

    @Test
    fun radio() {
        fun radio(sent: String?) = entry(ListType.LIVE, "stream_type" to sent)!!.isRadio
        assertEquals(true, radio("\"radio_streams\""))
        for (other in listOf(null, "\"live\"", "7") + nonsense) assertEquals("$other", false, radio(other))
    }

    @Test
    fun catchUp() {
        fun days(archive: String?, duration: String?) =
            entry(ListType.LIVE, "tv_archive" to archive, "tv_archive_duration" to duration)!!.catchUpDays
        assertEquals(3, days("1", "3"))
        assertEquals(3, days("\"1\"", "\"3\""))
        assertEquals(0, days("0", "3"))
        for (wrong in listOf<String?>(null) + nonsense) {
            assertEquals("$wrong", 0, days(wrong, "3"))
            assertEquals("$wrong", 0, days("1", wrong))
        }
    }

    @Test
    fun theYearComesFromTheFieldThenTheNameThenTheDate() {
        fun year(vararg fields: Pair<String, String?>) = entry(ListType.MOVIE, *fields)!!.year
        assertEquals(2001, year("year" to "2001", "name" to "\"Film (1999)\""))
        assertEquals(1999, year("year" to "\"soon\"", "name" to "\"Film (1999)\"", "release_date" to "\"2002-01-01\""))
        assertEquals(1998, year("name" to "\"2001 Film [1998]\""))
        assertEquals(2002, year("release_date" to "\"2002-01-01\""))
        assertEquals(2003, year("releaseDate" to "\"2003\""))
        for (wrong in nonsense + "7" + "\"20021\"") assertNull(wrong, year("release_date" to wrong))
    }

    @Test
    fun theFilmNumber() {
        fun tmdb(vararg fields: Pair<String, String?>) = entry(ListType.MOVIE, *fields)!!.tmdbId
        assertEquals(12L, tmdb("tmdb" to "\"12-sample\""))
        assertEquals(13L, tmdb("tmdb" to "0", "tmdb_id" to "13"))
        assertNull(tmdb("tmdb" to "\"-12\""))
    }

    @Test
    fun theFingerprintChangesWithAStoredFieldOnly() {
        fun print(type: ListType, vararg fields: Pair<String, String?>) = entry(type, *fields)!!.fingerprint
        for ((type, names) in mapOf(
            ListType.LIVE to listOf("name", "num", "stream_icon", "epg_channel_id", "added", "stream_type", "is_adult"),
            ListType.MOVIE to listOf("name", "stream_icon", "added", "rating", "genre", "year", "tmdb", "container_extension", "is_adult"),
        )) {
            for (name in names) assertNotEquals(name, print(type), print(type, name to "1999"))
            assertEquals(print(type), print(type, "url" to "\"x\"", "category_id" to "5"))
        }
        assertNotEquals(print(ListType.LIVE), print(ListType.LIVE, "tv_archive" to "1", "tv_archive_duration" to "2"))
    }
}
