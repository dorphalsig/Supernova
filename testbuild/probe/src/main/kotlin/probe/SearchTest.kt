package probe

import androidx.sqlite.execSQL
import kotlin.random.Random

/** Optimal string alignment distance, or max+1 if it is larger than max. */
fun distance(a: String, b: String, max: Int): Int {
    if (kotlin.math.abs(a.length - b.length) > max) return max + 1
    var before = IntArray(b.length + 1)
    var previous = IntArray(b.length + 1) { it }
    var current = IntArray(b.length + 1)
    for (i in 1..a.length) {
        current[0] = i
        var best = i
        for (j in 1..b.length) {
            val cost = if (a[i - 1] == b[j - 1]) 0 else 1
            var d = minOf(previous[j] + 1, current[j - 1] + 1, previous[j - 1] + cost)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d = minOf(d, before[j - 2] + 1)
            current[j] = d
            best = minOf(best, d)
        }
        if (best > max) return max + 1
        val free = before
        before = previous; previous = current; current = free
    }
    return minOf(previous[b.length], max + 1)
}

/** The words of the search index, to correct typed words against (DEC-62). */
class Vocabulary(counts: Map<String, Int>) {
    private val byLength = counts.entries.groupBy({ it.key.length }, { it.key to it.value })
    val size = counts.size

    /**
     * The 8 closest words, the more common one first: 1 edit for words of 4 to 7 letters, 2 above.
     * Shorter words and words with a digit stay as typed.
     */
    fun close(word: String): List<String> {
        if (word.length < 4 || word.any { it.isDigit() }) return emptyList()
        val max = if (word.length <= 7) 1 else 2
        val found = ArrayList<Triple<String, Int, Int>>()
        for (length in word.length - max..word.length + max) {
            for ((candidate, count) in byLength[length].orEmpty()) {
                val d = distance(word, candidate, max)
                if (d in 1..max) found.add(Triple(candidate, d, count))
            }
        }
        return found.sortedWith(compareBy<Triple<String, Int, Int>> { it.second }.thenByDescending { it.third }).take(8).map { it.first }
    }

    companion object {
        /** Reads the words from fts5vocab, which is part of FTS5 and follows the index by itself. */
        fun of(db: CatalogDb, index: String = "words"): Vocabulary {
            db.db.execSQL("CREATE VIRTUAL TABLE IF NOT EXISTS ${index}_vocab USING fts5vocab($index, row)")
            return Vocabulary(db.db.query("SELECT term, doc FROM ${index}_vocab") { it.getText(0) to it.getLong(1).toInt() }.toMap())
        }
    }
}

/** The match expression in which each typed word may also be a close word. */
fun widened(text: String, vocabulary: Vocabulary): String = text.split(' ').joinToString(" AND ") { word ->
    (listOf(word) + vocabulary.close(word)).joinToString(" OR ", "(", ")") { "\"$it\"*" }
}

/** How far a result is from the typed text, for the order of the close results. */
fun closeness(text: String, result: String): Double =
    distance(text, result, 40).toDouble() / maxOf(text.length, result.length)

class Search(private val db: CatalogDb, private val vocabulary: Vocabulary) {
    /** Titles that begin with the text, then titles that contain all its words (DEC-24). */
    fun exact(kind: Kind, typed: String, limit: Int = 50): List<String> {
        val text = fold(typed)
        if (text.isEmpty()) return emptyList()
        val first = db.db.query(
            "SELECT sort FROM entry WHERE kind=? AND sort>=? AND sort<? ORDER BY sort LIMIT ?", kind.ordinal, text, text + "\uFFFF", limit,
        ) { it.getText(0) }
        val rest = match(kind, text.split(' ').joinToString(" AND ") { "\"$it\"*" }, limit)
        return (first + rest).distinct().take(limit)
    }

    private fun match(kind: Kind, expression: String, limit: Int): List<String> = db.db.query(
        "SELECT entry.sort FROM words JOIN entry ON entry.rowid=words.rowid WHERE words MATCH ? AND entry.kind=? LIMIT ?",
        expression, kind.ordinal, limit,
    ) { it.getText(0) }

    /**
     * Exact results of all types. Only if they are fewer than 5 together, results for close words
     * follow below them, the closest name first, from at most 400 per type (DEC-62).
     */
    fun all(typed: String, limit: Int = 50): Map<Kind, List<String>> {
        val exact = Kind.entries.associateWith { exact(it, typed, limit) }
        val text = fold(typed)
        if (text.isEmpty() || exact.values.sumOf { it.size } >= 5) return exact
        val expression = widened(text, vocabulary)
        return Kind.entries.associateWith { kind ->
            val known = exact.getValue(kind)
            val more = match(kind, expression, 400).distinct().filter { it !in known }.sortedBy { closeness(text, it) }
            known + more.take(limit - known.size)
        }
    }
}

/** One wrong, missing, extra or swapped letter in a word of at least 4 letters. */
fun typo(text: String, random: Random): String? {
    val spots = text.indices.filter { i ->
        text[i].isLetter() && (text.substring(0, i).takeLastWhile { it != ' ' }.length + text.substring(i).takeWhile { it != ' ' }.length) >= 4
    }
    if (spots.isEmpty()) return null
    val i = spots.random(random)
    val c = 'a' + random.nextInt(26)
    return when (random.nextInt(4)) {
        0 -> text.removeRange(i, i + 1)
        1 -> text.substring(0, i) + c + text.substring(i + 1)
        2 -> if (i + 1 < text.length && text[i + 1].isLetter()) {
            text.substring(0, i) + text[i + 1] + text[i] + text.substring(i + 2)
        } else {
            text.substring(0, i) + c + text.substring(i)
        }
        else -> text.substring(0, i) + c + text.substring(i)
    }
}

class SearchTest(private val db: CatalogDb, private val report: Report, private val progress: (String) -> Unit) {
    private val section = "Search"

    fun run() {
        report.start(section)
        val total = Kind.entries.sumOf { db.count(it) }
        if (total == 0L) {
            report.add(section, "No catalog is stored. Run the catalog test first.")
            return
        }
        val random = Random(11)
        val titles = db.db.query("SELECT kind, sort FROM entry WHERE adult=0 AND length(sort)>5 GROUP BY kind, sort") {
            Kind.entries[it.getLong(0).toInt()] to it.getText(1)
        }
        if (titles.isEmpty()) {
            report.add(section, "No titles are long enough for the test.")
            return
        }
        val sample = titles.shuffled(random).take(150)

        progress("First search after a start")
        db.reopen()
        var t = System.nanoTime()
        for (kind in Kind.entries) Search(db, Vocabulary(emptyMap())).exact(kind, sample.first().second.take(3))
        report.add(section, "catalog: $total entries; first search after opening the database: ${millisSince(t)} ms")

        db.reopen()
        t = System.nanoTime()
        val vocabulary = Vocabulary.of(db)
        report.add(section, "word list for typing errors: ${vocabulary.size} words, read in ${millisSince(t)} ms")
        val search = Search(db, vocabulary)
        // The first one is the slowest, because its code is not compiled yet (RSK-50).
        val (kind, title) = sample.first { typo(it.second, Random(1)) != null }
        t = System.nanoTime()
        val first = search.all(typo(title, Random(1))!!)
        report.add(section, "first search with a typing error: ${millisSince(t)} ms, right title in the first 10: ${title in first.getValue(kind).take(10)}")

        progress("Searching")
        time("3 letters", sample) { _, title -> title.take(3) }
        time("1 letter", sample.take(30)) { _, title -> title.take(1) }
        time("whole title", sample) { _, title -> title }
        for ((label, change) in listOf<Pair<String, (String) -> String?>>(
            "one typing error" to { s -> typo(s, random) },
            "two typing errors" to { s -> typo(typo(s, random) ?: s, random) },
        )) {
            progress("Searching with $label")
            val times = ArrayList<Long>()
            var found = 0
            var n = 0
            for ((kind, title) in sample) {
                val query = change(title) ?: continue
                t = System.nanoTime()
                val result = search.all(query).getValue(kind)
                times.add(millisSince(t))
                n++
                if (title in result.take(10)) found++
            }
            report.add(section, "$label: right title in the first 10 in $found of $n; ${stats(times)}")
        }
        duringWrites(search, sample)
    }

    private fun time(label: String, sample: List<Pair<Kind, String>>, query: (Kind, String) -> String) {
        val search = Search(db, Vocabulary(emptyMap()))
        val times = sample.map { (kind, title) ->
            val t = System.nanoTime()
            search.exact(kind, query(kind, title))
            millisSince(t)
        }
        report.add(section, "$label: ${stats(times)}")
    }

    /** The same search while another connection writes, as during a sync. */
    private fun duringWrites(search: Search, sample: List<Pair<Kind, String>>) {
        progress("Searching while the database is written")
        db.db.execSQL("CREATE TABLE IF NOT EXISTS load(name TEXT)")
        val stop = java.util.concurrent.atomic.AtomicBoolean()
        var written = 0L
        val writer = Thread {
            CatalogDb(db.file).use { other ->
                while (!stop.get() && written < 200_000) {
                    other.db.execSQL("BEGIN")
                    other.db.prepare("INSERT INTO load VALUES(?)").use { s ->
                        repeat(1000) { s.bindText(1, "row $written"); s.step(); s.reset(); written++ }
                    }
                    other.db.execSQL("COMMIT")
                }
            }
        }
        writer.start()
        val times = sample.map { (kind, title) ->
            val t = System.nanoTime()
            search.exact(kind, title.take(5))
            millisSince(t)
        }
        stop.set(true)
        writer.join()
        db.db.execSQL("DROP TABLE load")
        report.add(section, "while writing $written rows: ${stats(times)}")
    }
}
