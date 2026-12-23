package probe

import androidx.sqlite.execSQL
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import java.io.File
import java.io.StringReader
import java.time.OffsetDateTime
import java.time.format.DateTimeFormatter
import javax.xml.parsers.SAXParserFactory

class Program(val channel: String, val start: Long, val end: Long, val title: String, val description: String)

private val TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss Z")

/** XMLTV time to seconds since 1970. A time without an offset is read as UTC. */
fun xmltvTime(value: String?): Long? {
    if (value == null || value.length < 14) return null
    val offset = value.drop(14).trim().ifEmpty { "+0000" }
    return runCatching { OffsetDateTime.parse(value.take(14) + " " + offset, TIME).toEpochSecond() }.getOrNull()
}

/** Reads an XMLTV file piece by piece. */
fun readGuide(file: File, onChannel: () -> Unit, onProgram: (Program?) -> Unit) {
    val handler = object : DefaultHandler() {
        private var channel: String? = null
        private var start: Long? = null
        private var end: Long? = null
        private val title = StringBuilder()
        private val description = StringBuilder()
        private var into: StringBuilder? = null

        override fun startElement(uri: String?, localName: String?, qName: String, a: Attributes) {
            when (qName) {
                "channel" -> onChannel()
                "programme" -> {
                    channel = a.getValue("channel"); start = xmltvTime(a.getValue("start")); end = xmltvTime(a.getValue("stop"))
                    title.clear(); description.clear()
                }
                "title" -> into = title.takeIf { it.isEmpty() }
                "desc" -> into = description.takeIf { it.isEmpty() }
            }
        }

        override fun characters(ch: CharArray, from: Int, length: Int) {
            into?.append(ch, from, length)
        }

        override fun endElement(uri: String?, localName: String?, qName: String) {
            into = null
            if (qName != "programme") return
            val c = channel
            val s = start
            val e = end
            onProgram(if (c != null && s != null && e != null && e > s) Program(c, s, e, title.toString(), description.toString()) else null)
        }

        // A guide file must not make the app load another file.
        override fun resolveEntity(publicId: String?, systemId: String?) = InputSource(StringReader(""))
    }
    open(file).use { SAXParserFactory.newInstance().newSAXParser().parse(it, handler) }
}

class GuideTest(
    private val account: Account, private val http: OkHttpClient, private val db: CatalogDb, private val report: Report,
    private val dir: File, private val progress: (String) -> Unit,
    private val publicFiles: List<String> = listOf("DE1", "US_LOCALS1"),
    private val publicBase: String = "https://epgshare01.online/epgshare01/",
    private val providerGuide: Boolean = true,
) {
    private val section = "Guide"

    fun run() {
        report.start(section)
        if (providerGuide) read("provider guide", "provider.xml", match = true) { http.download(account.guide(), it) }
        for (name in publicFiles) {
            read("public guide $name", "public.xml", match = false) {
                http.download("${publicBase}epg_ripper_$name.xml.gz".toHttpUrlOrNull()!!, it)
            }
        }
    }

    private fun read(label: String, fileName: String, match: Boolean, download: (File) -> Fetch) {
        val file = File(dir, fileName)
        try {
            progress("Downloading the $label")
            val fetch = download(file)
            report.add(section, "$label: ${mb(file.length())} downloaded in ${fetch.totalMs} ms, gzip=${fetch.gzip}, first byte ${fetch.headersMs} ms")
            progress("Reading the $label")
            store(label, file, match)
        } catch (e: java.util.concurrent.CancellationException) {
            throw e
        } catch (e: InterruptedException) {
            throw e
        } catch (e: Throwable) {
            report.add(section, "$label failed: ${errorCode(e)}")
        } finally {
            file.delete()
        }
    }

    private fun store(label: String, file: File, match: Boolean) {
        db.db.execSQL("DROP TABLE IF EXISTS program")
        db.db.execSQL("DROP TABLE IF EXISTS text")
        db.db.execSQL("CREATE TABLE program(channel TEXT, start INTEGER, end INTEGER, title INTEGER)")
        db.db.execSQL("CREATE TABLE text(id INTEGER PRIMARY KEY, title TEXT, description TEXT)")
        var channels = 0
        var programs = 0
        var bad = 0
        var first = Long.MAX_VALUE
        var last = Long.MIN_VALUE
        var open = 0
        // Texts are stored once, as in the design (DEC-26).
        val texts = HashMap<Long, Long>()
        val start = System.nanoTime()
        db.db.prepare("INSERT INTO program VALUES(?,?,?,?)").use { row ->
            db.db.prepare("INSERT INTO text VALUES(?,?,?)").use { text ->
                readGuide(file, { channels++ }) { p ->
                    if (Thread.currentThread().isInterrupted) throw InterruptedException()
                    if (p == null) {
                        bad++
                        return@readGuide
                    }
                    if (open == 0) db.db.execSQL("BEGIN")
                    // Only a number for each text stays in memory. A large guide would not fit otherwise.
                    val key = (p.title.hashCode().toLong() shl 32) or (p.description.hashCode().toLong() and 0xffffffffL)
                    val id = texts.getOrPut(key) {
                        val next = texts.size + 1L
                        text.bind(arrayOf<Any?>(next, p.title, p.description)); text.step(); text.reset()
                        next
                    }
                    row.bind(arrayOf<Any?>(p.channel, p.start, p.end, id)); row.step(); row.reset()
                    programs++
                    first = minOf(first, p.start)
                    last = maxOf(last, p.end)
                    if (++open == 1000) {
                        db.db.execSQL("COMMIT"); open = 0
                    }
                }
            }
        }
        if (open > 0) db.db.execSQL("COMMIT")
        db.db.execSQL("CREATE INDEX program_now ON program(channel, end)")
        val now = System.currentTimeMillis() / 1000
        val span = if (programs == 0) "no times" else "from ${(first - now) / 3600} to ${(last - now) / 3600} hours from now"
        report.add(section, "$label: read and stored in ${millisSince(start)} ms; $channels channels, $programs programs, $bad unusable, ${texts.size} different texts, $span")
        report.add(section, "database size with this guide: ${mb(db.bytes())}")
        if (match) {
            val live = db.count(Kind.LIVE)
            val withData = db.db.query(
                "SELECT count(*) FROM entry WHERE kind=0 AND epg IN (SELECT channel FROM program WHERE end>? AND start<?)",
                now, now + 86400,
            ) { it.getLong(0) }.first()
            report.add(section, "live entries with programs for the next 24 hours, matched by guide ID: $withData of $live")
            pageTime(now)
            programSearch()
        }
        db.db.execSQL("DROP TABLE program")
        db.db.execSQL("DROP TABLE text")
    }

    /** Typing errors in the titles of programs (DEC-53, DEC-62). */
    private fun programSearch() {
        db.db.execSQL("CREATE VIRTUAL TABLE programs USING fts5(title, content='', tokenize='unicode61 remove_diacritics 2')")
        db.db.execSQL("INSERT INTO programs(rowid, title) SELECT min(id), title FROM text GROUP BY title")
        var t = System.nanoTime()
        val vocabulary = Vocabulary.of(db, "programs")
        report.add(section, "program words: ${vocabulary.size}, read in ${millisSince(t)} ms")
        val random = kotlin.random.Random(11)
        val titles = db.db.query("SELECT id, title FROM text GROUP BY title") { it.getLong(0) to fold(it.getText(1)) }
            .filter { it.second.length > 5 }.shuffled(random).take(100)
        val times = ArrayList<Long>()
        var found = 0
        for ((id, title) in titles) {
            val query = typo(title, random) ?: continue
            t = System.nanoTime()
            val hits = db.db.query(
                "SELECT text.id, text.title FROM programs JOIN text ON text.id=programs.rowid WHERE programs MATCH ? LIMIT 400",
                widened(fold(query), vocabulary),
            ) { it.getLong(0) to fold(it.getText(1)) }.sortedBy { closeness(fold(query), it.second) }
            times.add(millisSince(t))
            if (hits.take(10).any { it.first == id }) found++
        }
        report.add(section, "program search with one typing error: right title in the first 10 in $found of ${times.size}; ${stats(times)}")
        db.db.execSQL("DROP TABLE programs_vocab")
        db.db.execSQL("DROP TABLE programs")
    }

    /** Now and next for a screen of 8 channels, in one query (DEC-54). */
    private fun pageTime(now: Long) {
        val ids = db.db.query("SELECT DISTINCT channel FROM program LIMIT 400") { it.getText(0) }
        val times = ids.chunked(8).map { page ->
            val t = System.nanoTime()
            db.db.query(
                "SELECT channel, start, end, title FROM program WHERE channel IN (${page.joinToString { "?" }}) AND end>? AND start<?",
                *(page + listOf<Any>(now, now + 7200)).toTypedArray(),
            ) { it.getText(0) }
            millisSince(t)
        }
        report.add(section, "now and next for 8 channels: ${stats(times)}")
    }
}
