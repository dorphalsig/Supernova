package io.github.dorphalsig.suprnova.testbuild

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import probe.Entry
import probe.Kind
import probe.Xc
import probe.readList
import timber.log.Timber

/** Popular channels that usually work, in the order they are tried. */
private val WANTED = listOf("BBC WORLD NEWS", "ESPN", "CNN")

private val log get() = Timber.tag("SuprnovaLive")

/**
 * Plays up to three popular live channels, one at a time, and shows what happens on screen. It reads only the
 * live channel list and stores nothing, so it takes seconds instead of the full test's half hour.
 */
class LiveCheck(private val xc: Xc, private val streams: Streams, private val status: (String) -> Unit) {

    suspend fun run(addButton: (label: String, action: () -> Unit) -> Unit) = coroutineScope {
        val login = runInterruptible(Dispatchers.IO) { xc.login().second }
        log.i("login accepted %s, connections %s, active %s", login.auth, login.maxConnections, login.activeCons)
        if (!login.auth) return@coroutineScope status("The login was not accepted.")
        if ((login.activeCons ?: 0) > 0) return@coroutineScope status("The account is in use (${login.activeCons} active). Nothing was played.")
        val extension = if ("ts" in login.formats || login.formats.isEmpty()) "ts" else "m3u8"

        status("Loading the channel list")
        val channels = runInterruptible(Dispatchers.IO) { pick() }
        log.i("channels found: %s", channels.joinToString { it.first })
        if (channels.isEmpty()) return@coroutineScope status("None of the channels is in the list.")

        var watching = launch { }
        fun play(number: Int) {
            val (label, channel) = channels[number]
            watching.cancel()
            streams.open(xc.account.stream("live", channel.id, extension))
            log.i("channel %d is %s", number + 1, label)
            watching = launch {
                val result = streams.current
                var seconds = 0
                while (true) {
                    val state = when {
                        result.error != null -> "failed with ${result.error}"
                        result.ended -> "the stream ended"
                        result.firstFrameMs != null -> "picture after ${result.firstFrameMs} ms, position ${streams.positionMs / 1000} s"
                        else -> "no picture after $seconds s"
                    }
                    status("${number + 1} $label: $state, rebuffers ${result.rebuffers}")
                    if (result.error != null || result.ended) break
                    delay(1000)
                    seconds++
                }
                log.i("channel %d over: %s", number + 1, result.line())
            }
        }
        channels.forEachIndexed { i, c -> addButton("${i + 1} ${c.first}") { play(i) } }
        play(0)
    }

    /** For each wanted name the plainest US listing that holds it. */
    private fun pick(): List<Pair<String, Entry>> {
        val (_, file) = xc.fetch("live.json", "action" to Kind.LIVE.list)
        val best = arrayOfNulls<Entry>(WANTED.size)
        readList(file, Kind.LIVE) { entry ->
            val name = entry.name.uppercase()
            if (!name.startsWith("US")) return@readList
            WANTED.forEachIndexed { i, wanted ->
                if (Regex("\\b$wanted\\b").containsMatchIn(name) && rank(name, wanted) < (best[i]?.let { rank(it.name.uppercase(), wanted) } ?: Int.MAX_VALUE)) {
                    best[i] = entry
                }
            }
        }
        file.delete()
        return WANTED.indices.mapNotNull { i -> best[i]?.let { WANTED[i] to it } }
    }

    /** Lower is better: "US: CNN HD" before "US: CNN", and both before longer names such as "US: CNN EN ESPANOL". */
    private fun rank(name: String, wanted: String): Int = when (name) {
        "US: $wanted HD" -> 0
        "US: $wanted" -> 1
        else -> name.length
    }
}
