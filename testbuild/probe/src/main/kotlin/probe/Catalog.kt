package probe

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.*
import java.io.File

enum class Kind(val key: String, val categories: String, val list: String, val id: String, val icon: String) {
    LIVE("live", "get_live_categories", "get_live_streams", "stream_id", "stream_icon"),
    MOVIE("movie", "get_vod_categories", "get_vod_streams", "stream_id", "stream_icon"),
    SERIES("series", "get_series_categories", "get_series", "series_id", "cover"),
}

data class Entry(
    val kind: Kind, val id: String, val name: String, val category: String?, val tmdb: String?,
    val icon: String?, val adult: Boolean, val epg: String?, val extension: String?,
)

fun entry(kind: Kind, o: JsonObject): Entry? {
    val id = o.text(kind.id) ?: return null
    val name = o.text("name") ?: o.text("title") ?: return null
    val tmdb = (o.text("tmdb") ?: o.text("tmdb_id"))?.substringBefore('-')?.toLongOrNull()?.takeIf { it > 0 }
    return Entry(
        kind, id, name, o.text("category_id"), tmdb?.toString(), o.text(kind.icon),
        o.text("is_adult") == "1", o.text("epg_channel_id"), o.text("container_extension"),
    )
}

/** Reads a list element by element. Returns the number of elements that could not be used. */
@OptIn(ExperimentalSerializationApi::class)
fun readList(file: File, kind: Kind, use: (Entry) -> Unit): Int {
    var bad = 0
    open(file).use { input ->
        val elements = Json.decodeToSequence(input, JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)
        for (element in elements) {
            val entry = (element as? JsonObject)?.let { entry(kind, it) }
            if (entry == null) bad++ else use(entry)
        }
    }
    return bad
}

fun <T> SQLiteConnection.query(sql: String, vararg args: Any?, row: (SQLiteStatement) -> T): List<T> {
    prepare(sql).use { statement ->
        statement.bind(args)
        val out = ArrayList<T>()
        while (statement.step()) out.add(row(statement))
        return out
    }
}

fun SQLiteStatement.bind(args: Array<out Any?>) {
    args.forEachIndexed { i, a ->
        when (a) {
            null -> bindNull(i + 1)
            is Long -> bindLong(i + 1, a)
            is Int -> bindLong(i + 1, a.toLong())
            else -> bindText(i + 1, a.toString())
        }
    }
}

fun SQLiteStatement.textOrNull(i: Int): String? = if (isNull(i)) null else getText(i)

/** Without accents and capitals, punctuation as spaces. Typed text is treated the same way (DEC-50). */
fun fold(s: String): String {
    val plain = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFKD)
    val out = StringBuilder(plain.length)
    for (c in plain) {
        if (Character.getType(c) == Character.NON_SPACING_MARK.toInt()) continue
        if (c.isLetterOrDigit()) out.append(c) else if (out.isNotEmpty() && out.last() != ' ') out.append(' ')
    }
    return out.toString().trim()
}

private val PREFIX = Regex("^\\s*[\\[(|]?\\s*([\\p{Lu}0-9+]{1,4})\\s*[])|:\\-–—]+\\s+")
private val TAIL_YEAR = Regex("\\s*\\((19|20)\\d\\d\\).*$")

/** The name without a leading tag such as "DE - " and without the year. Only a rough rule for this test. */
fun cleanName(name: String): String = name.replace(PREFIX, "").replace(TAIL_YEAR, "").trim().ifEmpty { name }

fun prefixTag(name: String): String? = PREFIX.find(name)?.groupValues?.get(1)

/** One database with the catalog and a full-text index, with the SQLite version that ships in the app. */
class CatalogDb(val file: String) : AutoCloseable {
    var db: SQLiteConnection = connect()
        private set

    private fun connect() = BundledSQLiteDriver().open(file).also {
        it.execSQL("PRAGMA journal_mode=WAL")
        it.execSQL("PRAGMA busy_timeout=10000")
        it.execSQL(
            "CREATE TABLE IF NOT EXISTS entry(kind INTEGER, sid TEXT, name TEXT, sort TEXT, cat TEXT, tmdb TEXT, " +
                "icon TEXT, adult INTEGER, epg TEXT, ext TEXT)",
        )
        it.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS words USING fts5(sort, content='', tokenize='unicode61 remove_diacritics 2')")
    }

    /** Closes and opens again, so that the next query starts with nothing in SQLite's memory. */
    fun reopen() {
        db.close()
        db = connect()
    }

    fun clear() {
        db.execSQL("DROP INDEX IF EXISTS entry_sort")
        db.execSQL("DROP INDEX IF EXISTS entry_epg")
        db.execSQL("DELETE FROM entry")
        db.execSQL("INSERT INTO words(words) VALUES('delete-all')")
    }

    /** Inserts in groups of 1,000, each in its own transaction, as the design does. */
    inner class Writer : AutoCloseable {
        private val row = db.prepare("INSERT INTO entry VALUES(?,?,?,?,?,?,?,?,?,?)")
        private val text = db.prepare("INSERT INTO words(rowid, sort) VALUES(?,?)")
        private var open = 0
        private var next = db.query("SELECT coalesce(max(rowid),0) FROM entry") { it.getLong(0) }.first()
        var count = 0
            private set

        /** Time spent so far in each part of storing, in nanoseconds. */
        var cleanNanos = 0L
            private set
        var rowNanos = 0L
            private set
        var wordNanos = 0L
            private set
        var commitNanos = 0L
            private set

        fun add(e: Entry) {
            if (open == 0) db.execSQL("BEGIN")
            val start = System.nanoTime()
            val sort = fold(cleanName(e.name))
            val cleaned = System.nanoTime()
            row.bind(arrayOf<Any?>(e.kind.ordinal, e.id, e.name, sort, e.category, e.tmdb, e.icon, if (e.adult) 1 else 0, e.epg, e.extension))
            row.step(); row.reset()
            val stored = System.nanoTime()
            text.bind(arrayOf<Any?>(++next, sort))
            text.step(); text.reset()
            cleanNanos += cleaned - start
            rowNanos += stored - cleaned
            wordNanos += System.nanoTime() - stored
            count++
            if (++open == 1000) commit()
        }

        private fun commit() {
            val start = System.nanoTime()
            if (open > 0) db.execSQL("COMMIT")
            commitNanos += System.nanoTime() - start
            open = 0
        }

        override fun close() {
            commit(); row.close(); text.close()
        }
    }

    fun index() {
        db.execSQL("CREATE INDEX IF NOT EXISTS entry_sort ON entry(kind, sort)")
        db.execSQL("CREATE INDEX IF NOT EXISTS entry_epg ON entry(epg) WHERE epg IS NOT NULL")
    }

    fun count(kind: Kind): Long = db.query("SELECT count(*) FROM entry WHERE kind=?", kind.ordinal) { it.getLong(0) }.first()

    /** Entries for tests: not adult, spread evenly over the categories and then over each category. */
    fun sample(kind: Kind, n: Int, where: String = "1"): List<Entry> {
        val rows = db.query(
            "SELECT rowid, cat FROM entry WHERE kind=? AND adult=0 AND $where ORDER BY cat, rowid", kind.ordinal,
        ) { it.getLong(0) to it.textOrNull(1) }
        return spread(rows.groupBy({ it.second }, { it.first }).values.toList(), n).map { row ->
            db.query("SELECT sid, name, cat, tmdb, icon, adult, epg, ext FROM entry WHERE rowid=?", row) {
                Entry(kind, it.getText(0), it.getText(1), it.textOrNull(2), it.textOrNull(3), it.textOrNull(4), it.getLong(5) == 1L, it.textOrNull(6), it.textOrNull(7))
            }.first()
        }
    }

    /** Size of the database and its log. */
    fun bytes(): Long = listOf(file, "$file-wal").sumOf { File(it).length() }

    override fun close() = db.close()
}

/** Up to n items: one of each group in turn, from evenly spaced groups if there are more than n. */
fun <T> spread(groups: List<List<T>>, n: Int): List<T> {
    val used = if (groups.size > n) List(n) { groups[it * groups.size / n] } else groups
    val picked = ArrayList<T>()
    var depth = 0
    while (picked.size < n && used.any { depth < it.size }) {
        for (g in used) if (depth < g.size && picked.size < n) picked.add(g[(depth + g.size / 2) % g.size])
        depth++
    }
    return picked
}
