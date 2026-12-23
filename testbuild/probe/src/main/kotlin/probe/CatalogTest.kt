package probe

import kotlinx.serialization.json.*
import java.io.File
import java.security.MessageDigest

/** Downloads the three lists, stores them and counts what they hold. All requests run one after another. */
class CatalogTest(
    private val xc: Xc, private val db: CatalogDb, private val report: Report, private val dir: File,
    private val progress: (String) -> Unit,
) {
    private val section = "Catalog"

    fun run() {
        report.start(section)
        db.clear()
        val categories = HashMap<Kind, Set<String>>()
        for (kind in Kind.entries) {
            progress("Categories: ${kind.key}")
            attempt("${kind.key} categories") {
                val (fetch, element) = xc.json("action" to kind.categories)
                val ids = (element as? JsonArray).orEmpty().mapNotNull { (it as? JsonObject)?.text("category_id") }.toSet()
                categories[kind] = ids
                report.add(section, "${kind.key} categories: ${ids.size}, ${fetch.totalMs} ms")
            }
        }
        for (kind in Kind.entries) list(kind, categories[kind].orEmpty())
        val indexStart = System.nanoTime()
        db.index()
        report.add(section, "index build: ${millisSince(indexStart)} ms")
        report.add(section, "database size: ${mb(db.bytes())}")
        stableIds()
        byCategory()
        refusals()
        details()
    }

    private fun list(kind: Kind, categories: Set<String>) = attempt("${kind.key} list") {
        progress("Downloading the ${kind.key} list")
        val (fetch, file) = xc.fetch("list-${kind.key}.json", "action" to kind.list)
        report.add(
            section,
            "${kind.key} list: ${mb(fetch.bytes)} on the wire, gzip=${fetch.gzip}, first byte ${fetch.headersMs} ms, download ${fetch.totalMs} ms",
        )
        progress("Storing the ${kind.key} list")
        val start = System.nanoTime()
        val ids = HashSet<String>()
        val tags = HashMap<String, Int>()
        var duplicates = 0
        var noTmdb = 0
        var noIcon = 0
        var adult = 0
        var unknownCategory = 0
        var noEpg = 0
        var bad = 0
        var count = 0
        var addNanos = 0L
        var countingNanos = 0L
        val writer = db.Writer()
        writer.use {
            bad = readList(file, kind) { e ->
                val begin = System.nanoTime()
                writer.add(e)
                val added = System.nanoTime()
                if (!ids.add(e.id)) duplicates++
                if (e.tmdb == null) noTmdb++
                if (e.icon == null) noIcon++
                if (e.adult) adult++
                if (e.category !in categories) unknownCategory++
                if (e.epg == null) noEpg++
                prefixTag(e.name)?.let { tags.merge(it, 1, Int::plus) }
                addNanos += added - begin
                countingNanos += System.nanoTime() - added
            }
            count = writer.count
        }
        val total = millisSince(start)
        report.add(section, "${kind.key} read and store: $total ms for $count entries, $bad unusable")
        fun ms(nanos: Long) = nanos / 1_000_000
        report.add(
            section,
            "${kind.key} read and store, by part: reading JSON ${total - ms(addNanos + countingNanos)} ms, cleaning names ${ms(writer.cleanNanos)} ms, " +
                "rows ${ms(writer.rowNanos)} ms, search index ${ms(writer.wordNanos)} ms, commits ${ms(writer.commitNanos)} ms, test counting ${ms(countingNanos)} ms",
        )
        report.add(
            section,
            "${kind.key} faults: duplicate ids $duplicates, without TMDB ID $noTmdb, without picture $noIcon, adult $adult, " +
                "unknown category $unknownCategory" + if (kind == Kind.LIVE) ", without guide ID $noEpg" else "",
        )
        report.add(
            section,
            "${kind.key} names with a leading tag: ${tags.values.sum()}; most used: " +
                tags.entries.sortedByDescending { it.value }.take(25).joinToString { "${it.key}=${it.value}" },
        )
    }

    /** Compares IDs and names with the last run on this device. Only hashes of names are kept. */
    private fun stableIds() = attempt("stable IDs") {
        val file = File(dir, "ids.tsv")
        val now = HashMap<String, String>()
        db.db.prepare("SELECT kind, sid, name FROM entry").use {
            while (it.step()) now["${it.getLong(0)}\t${it.getText(1)}"] = hash(it.getText(2))
        }
        if (file.exists()) {
            var kept = 0
            var renamed = 0
            var gone = 0
            file.forEachLine { line ->
                val key = line.substringBeforeLast('\t')
                when (now[key]) {
                    null -> gone++
                    line.substringAfterLast('\t') -> kept++
                    else -> renamed++
                }
            }
            val hours = (System.currentTimeMillis() - file.lastModified()) / 3_600_000
            report.add(section, "IDs against the run $hours hours ago: same name $kept, new name $renamed, gone $gone, added ${now.size - kept - renamed}")
        } else {
            report.add(section, "IDs: first run. Run the catalog test again after a day to see whether they stay.")
        }
        if (now.isNotEmpty()) file.bufferedWriter().use { out -> now.forEach { (key, value) -> out.appendLine("$key\t$value") } }
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-256").digest(s.toByteArray()).take(8).joinToString("") { "%02x".format(it) }

    /** Does the provider filter by category, and does that give the same number as the whole list? */
    private fun byCategory() {
        for (kind in Kind.entries) attempt("${kind.key} by category") {
            val counts = db.db.query("SELECT cat, count(*) FROM entry WHERE kind=? AND cat IS NOT NULL GROUP BY cat", kind.ordinal) {
                it.getText(0) to it.getLong(1)
            }
            val results = spread(counts.map { listOf(it) }, 3).map { (category, expected) ->
                progress("One ${kind.key} category")
                val (fetch, file) = xc.fetch("category.json", "action" to kind.list, "category_id" to category)
                var got = 0L
                readList(file, kind) { got++ }
                file.delete()
                "$got of $expected in ${fetch.totalMs} ms"
            }
            report.add(section, "${kind.key} by category (got of expected): ${results.joinToString()}")
        }
    }

    private fun refusals() {
        progress("30 quick requests")
        val codes = HashMap<String, Int>()
        val times = ArrayList<Long>()
        repeat(30) {
            val result = runCatching { xc.json("action" to Kind.LIVE.categories).first }
            result.onSuccess { times.add(it.totalMs) }
            codes.merge(result.fold({ "ok" }, ::errorCode), 1, Int::plus)
        }
        report.add(section, "30 requests in a row: $codes; ${stats(times)}")
    }

    private fun details() {
        for ((kind, action, param) in listOf(Triple(Kind.MOVIE, "get_vod_info", "vod_id"), Triple(Kind.SERIES, "get_series_info", "series_id"))) {
            progress("Details of some ${kind.key} titles")
            val codes = HashMap<String, Int>()
            val times = ArrayList<Long>()
            for (e in db.sample(kind, 8)) {
                val result = runCatching { xc.json("action" to action, param to e.id).first }
                result.onSuccess { times.add(it.totalMs) }
                codes.merge(result.fold({ "ok" }, ::errorCode), 1, Int::plus)
            }
            report.add(section, "${kind.key} details: $codes; ${stats(times)}")
        }
    }

    private fun attempt(what: String, block: () -> Unit) {
        try {
            block()
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Throwable) {
            report.add(section, "$what failed: ${errorCode(e)}")
        }
    }
}
