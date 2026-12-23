package probe

/**
 * The report that leaves the device. It holds counts, times and codes. Callers never put names,
 * addresses or error messages into it. [render] still removes the account's values, as a safety net.
 */
class Report {
    private val sections = LinkedHashMap<String, MutableList<String>>()
    private val secrets = mutableSetOf<String>()

    /** Values that must never appear: login, server address, host and its parts. */
    @Synchronized
    fun hide(vararg values: String?) {
        for (v in values) {
            if (v == null || v.length < 3) continue
            secrets += v
            secrets += java.net.URLEncoder.encode(v, "UTF-8")
        }
    }

    @Synchronized
    fun add(section: String, line: String) {
        sections.getOrPut(section) { mutableListOf() }.add(line)
    }

    /** Forgets an earlier run of the same section. */
    @Synchronized
    fun start(section: String) {
        sections.remove(section)
    }

    @Synchronized
    fun render(): String {
        var text = buildString {
            appendLine("Suprnova test report, format 1")
            // The device comes first, whatever ran first.
            for ((name, lines) in sections.entries.sortedBy { it.key != "Device" }) {
                appendLine()
                appendLine("== $name ==")
                lines.forEach { appendLine(it) }
            }
        }
        text = Regex("(?i)\\b(?:https?|rtmp|rtsp)://\\S+").replace(text, "[address]")
        for (s in secrets.sortedByDescending { it.length }) text = text.replace(s, "[hidden]", ignoreCase = true)
        return text
    }
}

/** A failure as a code. Error messages are not used, because they often hold the address. */
fun errorCode(t: Throwable): String = when (t) {
    is HttpError -> "HTTP ${t.code}"
    else -> t.javaClass.simpleName.ifEmpty { "error" } +
        (t.cause?.takeIf { it !== t }?.let { "/" + it.javaClass.simpleName } ?: "")
}

class HttpError(val code: Int) : java.io.IOException("HTTP $code")

/** Median, 90th percentile and maximum of times in milliseconds. */
fun stats(values: List<Long>): String {
    if (values.isEmpty()) return "no values"
    val s = values.sorted()
    return "n=${s.size} median=${s[s.size / 2]}ms p90=${s[(s.size * 9 / 10).coerceAtMost(s.size - 1)]}ms max=${s.last()}ms"
}

fun mb(bytes: Long): String = "%.1f MB".format(java.util.Locale.ROOT, bytes / 1_048_576.0)

fun millisSince(startNanos: Long): Long = (System.nanoTime() - startNanos) / 1_000_000
