package io.github.dorphalsig.suprnova.testbuild

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import probe.CatalogDb
import probe.Entry
import probe.Kind
import probe.Login
import probe.Report
import probe.Xc
import probe.errorCode
import probe.stats
import probe.text
import java.util.concurrent.CancellationException

/** A channel or title that played, kept for the listen test. */
data class Heard(val format: String, val kind: String, val id: String, val extension: String)

private const val PLAYABLE = "name NOT LIKE '#%' AND name NOT LIKE '*%' AND name NOT LIKE '=%' AND name NOT LIKE '-%'"

class StreamTest(
    private val xc: Xc, private val db: CatalogDb, private val streams: Streams, private val report: Report,
    private val progress: (String) -> Unit,
) {
    private val section = "Streams"
    val heard = LinkedHashMap<String, Heard>()

    private suspend fun login(): Login? = runCatching { runInterruptible(Dispatchers.IO) { xc.login().second } }
        .onFailure { if (it is CancellationException) throw it }.getOrNull()

    private fun live(e: Entry, extension: String) = xc.account.stream("live", e.id, extension)

    private fun remember(result: PlayResult, kind: String, id: String, extension: String) {
        if (!result.started) return
        for (format in result.audio) heard.getOrPut(format) { Heard(format, kind, id, extension) }
    }

    private suspend fun once(label: String, kind: String, id: String, extension: String, seconds: Int): PlayResult {
        progress(label)
        streams.open(xc.account.stream(kind, id, extension))
        val result = streams.watch(seconds)
        report.add(section, "$label: ${result.line()}")
        remember(result, kind, id, extension)
        return result
    }

    /** Closes the stream and waits, so that the next test starts with a free connection. */
    private suspend fun pause(ms: Long = 1500) {
        streams.stop()
        delay(ms)
    }

    suspend fun run(longPlayMinutes: Int = 5) {
        report.start(section)
        val login = login()
        if (login == null || !login.auth) {
            report.add(section, "The login did not work, so no stream was tried.")
            return
        }
        if (db.count(Kind.LIVE) == 0L) {
            report.add(section, "No catalog is stored. Run the catalog test first.")
            return
        }
        // 4K channels first, so that the heaviest streams are in the sample.
        val uhd = db.sample(Kind.LIVE, 3, "(sort LIKE '%4k%' OR sort LIKE '%uhd%') AND $PLAYABLE")
        val channels = (uhd + db.sample(Kind.LIVE, 9, PLAYABLE)).distinctBy { it.id }.take(10)
        val ts = "ts" in login.formats || login.formats.isEmpty()
        val hls = "m3u8" in login.formats
        report.add(section, "offered: MPEG-TS $ts, HLS $hls")
        val preferred = if (ts) "ts" else "m3u8"

        val played = ArrayList<Entry>()
        channels.forEachIndexed { i, e ->
            val r = once("channel ${i + 1} $preferred" + if (i < uhd.size) " (4K by name)" else "", "live", e.id, preferred, 12)
            if (r.started) played.add(e)
            pause()
        }
        if (hls && ts) {
            played.take(4).forEachIndexed { i, e ->
                once("working channel ${i + 1} over HLS", "live", e.id, "m3u8", 15)
                pause()
            }
        }
        // Runs whenever any channel can be opened, also if only one of them plays.
        catalogDuringPlayback(played.ifEmpty { channels }, preferred)
        titles()
        if (played.isEmpty()) {
            report.add(section, "No channel played, so the connection tests were skipped.")
            return
        }
        zapping(played, preferred)
        freeing(played, preferred)
        longPlay(played.first(), preferred, longPlayMinutes)
        streams.stop()
    }

    private suspend fun titles() {
        for ((i, e) in db.sample(Kind.MOVIE, 6, PLAYABLE).withIndex()) {
            val extension = e.extension ?: "mp4"
            val r = once("movie ${i + 1} $extension", "movie", e.id, extension, 8)
            if (r.started) report.add(section, "movie ${i + 1} jump to the middle: ${streams.seekToMiddle()?.let { "${it}ms" } ?: "not possible"}")
            pause()
        }
        var tried = 0
        for (series in db.sample(Kind.SERIES, 6, PLAYABLE)) {
            if (tried == 3) break
            val episode = runCatching {
                runInterruptible(Dispatchers.IO) { firstEpisode(xc.json("action" to "get_series_info", "series_id" to series.id).second as JsonObject) }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull() ?: continue
            tried++
            once("episode $tried ${episode.second}", "series", episode.first, episode.second, 8)
            pause()
        }
    }

    private fun firstEpisode(info: JsonObject): Pair<String, String>? {
        val seasons = info["episodes"]
        val lists = when (seasons) {
            is JsonObject -> seasons.values.toList()
            is JsonArray -> seasons.toList()
            else -> emptyList()
        }
        val episode = lists.filterIsInstance<JsonArray>().firstNotNullOfOrNull { it.firstOrNull() as? JsonObject } ?: return null
        val id = episode.text("id") ?: return null
        return id to (episode.text("container_extension") ?: "mp4")
    }

    /** Ten channel changes, two seconds each, on one player. */
    private suspend fun zapping(channels: List<Entry>, extension: String) {
        progress("Fast channel changes")
        val times = ArrayList<Long>()
        val errors = HashMap<String, Int>()
        var started = 0
        repeat(10) { i ->
            streams.open(live(channels[i % channels.size], extension))
            val r = streams.watch(2, startLimitSeconds = 6)
            if (r.started) {
                started++
                r.firstFrameMs?.let(times::add)
            }
            r.error?.let { errors.merge(it, 1, Int::plus) }
        }
        report.add(section, "10 fast channel changes: $started started, errors $errors; picture ${stats(times)}")
        pause(5000)
    }

    private suspend fun freeing(channels: List<Entry>, extension: String) {
        progress("How soon a closed stream frees its connection")
        streams.open(live(channels[0], extension))
        streams.watch(6)
        report.add(section, "while playing: the account reports ${login()?.activeCons} active connections")
        streams.stop()
        val closed = SystemClock.elapsedRealtime()
        var count = login()?.activeCons
        report.add(section, "right after closing: $count active")
        while (count != null && count > 0 && SystemClock.elapsedRealtime() - closed < 90_000) {
            delay(2000)
            count = login()?.activeCons
        }
        report.add(section, "after ${(SystemClock.elapsedRealtime() - closed) / 1000} s: $count active")
        // A new stream with no pause after the old one.
        repeat(3) { i ->
            streams.open(live(channels[0], extension))
            streams.watch(5)
            streams.stop()
            streams.open(live(channels[1 % channels.size], extension))
            val r = streams.watch(3)
            report.add(section, "new stream at once after closing, try ${i + 1}: ${if (r.started) "started" else "did not start"} ${r.error ?: ""}")
            pause(3000)
        }
    }

    /** Catalog requests while one stream plays, alone and several at once. No second stream is opened. */
    private suspend fun catalogDuringPlayback(candidates: List<Entry>, extension: String) {
        if (candidates.isEmpty()) {
            report.add(section, "catalog requests during playback: not tried, because the catalog has no channel to play")
            return
        }
        progress("Catalog requests while a channel plays")
        // A provider may refuse a single attempt, so a few are made before giving up.
        var r: PlayResult? = null
        for (attempt in 0 until 12) {
            if (attempt > 0) pause()
            streams.open(live(candidates[attempt % candidates.size], extension))
            r = streams.watch(8)
            if (r.started && r.error == null) break
        }
        if (r == null || !r.started || r.error != null) {
            report.add(section, "catalog requests during playback: not tried, because no channel played in 12 attempts (${r?.error})")
            pause()
            return
        }
        val idle = login()?.activeCons
        // The same length of time without and with requests, so that the two can be compared.
        var buffered = r.rebuffers
        var stalled = r.stalledMs
        fun interruptions(): String {
            val line = "${r.rebuffers - buffered} rebuffers (${r.stalledMs - stalled}ms)"
            buffered = r.rebuffers
            stalled = r.stalledMs
            return line
        }
        streams.watch(30)
        val quiet = interruptions()
        val categories = db.sample(Kind.MOVIE, 8).mapNotNull { it.category }.distinct()
        val results = HashMap<String, Int>()
        var during: Int? = null
        val from = SystemClock.elapsedRealtime()
        coroutineScope {
            val requests = categories.map { category ->
                async(Dispatchers.IO) {
                    try {
                        runInterruptible { xc.fetch("playing-$category.json", "action" to Kind.MOVIE.list, "category_id" to category) }.second.delete()
                        "ok"
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        errorCode(e)
                    }
                }
            }
            during = login()?.activeCons
            requests.awaitAll().forEach { results.merge(it, 1, Int::plus) }
        }
        val took = SystemClock.elapsedRealtime() - from
        streams.watch((30 - took / 1000).toInt().coerceAtLeast(0))
        val loaded = interruptions()
        report.add(
            section,
            "${categories.size} catalog requests at once during playback: $results in $took ms; active connections: $idle while only playing, " +
                "$during during the requests; the stream " +
                "${if (r.error == null && !r.ended) "went on" else "stopped (${r.error ?: "ended"})"}; " +
                "30 s without requests: $quiet, 30 s with them: $loaded",
        )
        pause(5000)
    }

    private suspend fun longPlay(channel: Entry, extension: String, minutes: Int) {
        streams.open(live(channel, extension))
        val r = streams.watch(0)
        val from = SystemClock.elapsedRealtime()
        var stuck = 0
        var last = -1L
        while (r.error == null && !r.ended && SystemClock.elapsedRealtime() - from < minutes * 60_000L) {
            progress("One channel for $minutes minutes: ${(SystemClock.elapsedRealtime() - from) / 1000} s")
            delay(2000)
            val position = streams.positionMs
            if (position == last) stuck++
            last = position
        }
        r.playedMs = SystemClock.elapsedRealtime() - from
        report.add(section, "long play of ${r.playedMs / 1000} s: ${r.line()}, checks without progress $stuck")
        pause()
    }
}
