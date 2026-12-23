package probe

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Loads a sample of the provider's channel logos and posters, one at a time. Decision 125. */
class LogoTest(
    private val account: Account, http: OkHttpClient, private val db: CatalogDb, private val report: Report,
    private val progress: (String) -> Unit,
) {
    private val client = http.newBuilder().callTimeout(10, TimeUnit.SECONDS).build()
    private val section = "Pictures"

    fun run() {
        report.start(section)
        sample("channel logos", Kind.LIVE, 200)
        sample("movie posters", Kind.MOVIE, 50)
        sample("series posters", Kind.SERIES, 50)
    }

    private fun sample(label: String, kind: Kind, n: Int) {
        val entries = db.sample(kind, n, "icon IS NOT NULL")
        if (entries.isEmpty()) {
            report.add(section, "$label: no entry with a picture address. Without a catalog, run the catalog test first.")
            return
        }
        val results = HashMap<String, Int>()
        val times = ArrayList<Long>()
        val sizes = ArrayList<Long>()
        val hosts = HashSet<String>()
        var providerHost = 0
        var https = 0
        entries.forEachIndexed { i, e ->
            if (i % 10 == 0) progress("$label $i of ${entries.size}")
            val url = e.icon?.toHttpUrlOrNull()
            if (url == null) {
                results.merge("not a web address", 1, Int::plus)
                return@forEachIndexed
            }
            hosts.add(url.host)
            if (url.host == account.host) providerHost++
            if (url.isHttps) https++
            val start = System.nanoTime()
            val result = runCatching {
                client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                    if (!r.isSuccessful) throw HttpError(r.code)
                    // Only the first bytes are kept. A huge picture must not fill the memory.
                    val input = r.body.byteStream()
                    val head = ByteArray(16)
                    var kept = 0
                    while (kept < head.size) {
                        val n = input.read(head, kept, head.size - kept)
                        if (n < 0) break
                        kept += n
                    }
                    if (!isPicture(head.copyOf(kept), r.header("Content-Type"))) return@use "not a picture"
                    val rest = ByteArray(16_384)
                    var size = kept.toLong()
                    while (true) {
                        val n = input.read(rest)
                        if (n < 0) break
                        size += n
                    }
                    times.add(millisSince(start))
                    sizes.add(size)
                    "loaded"
                }
            }.getOrElse { if (it is java.util.concurrent.CancellationException) throw it else errorCode(it) }
            results.merge(result, 1, Int::plus)
        }
        report.add(section, "$label: ${results["loaded"] ?: 0} of ${entries.size} loaded; all results $results")
        report.add(
            section,
            "$label: ${hosts.size} hosts, $providerHost on the provider's host, $https over HTTPS, " +
                "average size ${if (sizes.isEmpty()) 0 else sizes.sum() / sizes.size / 1024} KB; ${stats(times)}",
        )
    }
}

fun isPicture(bytes: ByteArray, contentType: String?): Boolean {
    fun starts(vararg head: Int) = bytes.size >= head.size && head.indices.all { bytes[it] == head[it].toByte() }
    return starts(0x89, 0x50, 0x4E, 0x47) || starts(0xFF, 0xD8) || starts(0x47, 0x49, 0x46) ||
        starts(0x52, 0x49, 0x46, 0x46) || contentType?.startsWith("image/") == true
}
