package probe

import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors

/**
 * Do several catalog requests at once make the first load faster? Times the three lists one by one and all at
 * once, then a sample of movie categories with more and more requests at once. It stops raising the number at
 * the first refused or incomplete answer. Needs a stored catalog, which says how many entries to expect.
 *
 * [info] gets one message per measurement, [debug] one per request. Neither ever holds a login or an address.
 */
class ParallelTest(
    private val xc: Xc, private val db: CatalogDb, private val report: Report, private val progress: (String) -> Unit,
    private val levels: List<Int> = listOf(1, 2, 4, 8), private val categoriesPerLevel: Int = 24,
    private val info: (String) -> Unit = {}, private val debug: (String) -> Unit = {},
) {
    private val section = "Parallel requests"

    /** One answer: how it ended, its size and the file that holds it. */
    private class Answer(val result: String, val bytes: Long, val millis: Long, val file: File?)

    fun run() {
        report.start(section)
        if (db.count(Kind.MOVIE) == 0L) {
            add("No catalog is stored. Run the catalog test first.")
            return
        }
        lists()
        categories()
    }

    private fun lists() {
        progress("The three lists, one after another")
        var start = System.nanoTime()
        val single = Kind.entries.map { request("one-${it.key}.json", "action" to it.list) }
        val singleMillis = millisSince(start)
        add("lists one after another: $singleMillis ms (${describe(single)})")
        // Only the sizes are needed from here on. The files are large.
        single.forEach { it.file?.delete() }

        progress("The three lists at once")
        start = System.nanoTime()
        val together = atOnce(Kind.entries.size, Kind.entries.map { kind -> { request("all-${kind.key}.json", "action" to kind.list) } })
        val togetherMillis = millisSince(start)
        add("lists all three at once: $togetherMillis ms (${describe(together)})")
        Kind.entries.forEachIndexed { i, kind ->
            val file = together[i].file ?: return@forEachIndexed
            // The same number of bytes means the same list. Only a different size is worth reading again.
            if (together[i].bytes != single[i].bytes) {
                add("${kind.key} list at once differs in size: ${entries(file, kind)} entries, ${db.count(kind)} stored")
            }
            file.delete()
        }
    }

    private fun categories() {
        val counts = db.db.query(
            "SELECT cat, count(*) FROM entry WHERE kind=? AND cat IS NOT NULL GROUP BY cat ORDER BY count(*), cat", Kind.MOVIE.ordinal,
        ) { it.getText(0) to it.getLong(1) }
        // A separate set of categories for each step, of similar size, so that no step profits from a cache.
        val wanted = spread(counts.map { listOf(it) }, categoriesPerLevel * levels.size)
        for ((step, atATime) in levels.withIndex()) {
            val set = wanted.filterIndexed { i, _ -> i % levels.size == step }
            if (set.isEmpty()) break
            progress("${set.size} movie categories, $atATime at a time")
            val start = System.nanoTime()
            val answers = atOnce(atATime, set.mapIndexed { i, (category, _) ->
                { request("part-$i.json", "action" to Kind.MOVIE.list, "category_id" to category) }
            })
            val millis = millisSince(start)
            var got = 0L
            var wrong = 0
            answers.forEachIndexed { i, answer ->
                val file = answer.file ?: return@forEachIndexed
                val count = entries(file, Kind.MOVIE)
                got += count.coerceAtLeast(0)
                if (count != set[i].second) wrong++
                file.delete()
            }
            val expected = set.sumOf { it.second }
            val failed = answers.count { it.file == null }
            add(
                "${set.size} movie categories, $atATime at a time: $millis ms, $got of $expected entries, " +
                    "${if (got > 0) millis * 1000 / got else 0} ms per 1000, ${describe(answers)}, incomplete $wrong",
            )
            if (failed > 0 || wrong > 0) {
                add("stopped at $atATime at a time, because an answer was refused or incomplete")
                break
            }
        }
    }

    private fun describe(answers: List<Answer>): String {
        val results = answers.groupingBy { it.result }.eachCount()
        return "${mb(answers.sumOf { it.bytes })}, answers $results"
    }

    /** The number of entries in an answer, or -1 if it cannot be read to its end. */
    private fun entries(file: File, kind: Kind): Long = try {
        var count = 0L
        readList(file, kind) { count++ }
        count
    } catch (e: Exception) {
        debug("an answer could not be read: ${errorCode(e)}")
        -1
    }

    private fun request(name: String, vararg params: Pair<String, String>): Answer {
        val start = System.nanoTime()
        return try {
            val (fetch, file) = xc.fetch(name, *params)
            debug("$name: ${mb(fetch.bytes)} in ${fetch.totalMs} ms")
            Answer("ok", fetch.bytes, fetch.totalMs, file)
        } catch (e: java.io.IOException) {
            debug("$name failed after ${millisSince(start)} ms: ${errorCode(e)}")
            Answer(errorCode(e), 0, millisSince(start), null)
        }
    }

    private fun <T> atOnce(atATime: Int, tasks: List<() -> T>): List<T> {
        val pool = Executors.newFixedThreadPool(atATime)
        try {
            return pool.invokeAll(tasks.map { Callable { it() } }).map {
                try {
                    it.get()
                } catch (e: ExecutionException) {
                    throw e.cause ?: e
                }
            }
        } finally {
            pool.shutdownNow()
        }
    }

    private fun add(line: String) {
        report.add(section, line)
        info(line)
    }
}
