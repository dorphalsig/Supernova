package probe

import okhttp3.HttpUrl

/**
 * Names for the servers of one stream, for logs and the report: "provider", "redirect target 1" and so on.
 * A name never holds a host, so it can be written down anywhere.
 */
class ServerLabels(private val provider: HttpUrl) {
    private val targets = ArrayList<Pair<String, Int>>()

    @Synchronized
    fun label(url: HttpUrl): String {
        if (url.host == provider.host && url.port == provider.port) return "provider"
        val server = url.host to url.port
        var index = targets.indexOf(server)
        if (index < 0) {
            targets.add(server)
            index = targets.lastIndex
        }
        return "redirect target ${index + 1}"
    }

    /** What a server or proxy says it is, such as "nginx". Anything that could be an address is left out. */
    fun software(header: String?): String? =
        header?.substringBefore('/')?.substringBefore(' ')?.trim()
            ?.takeIf { it.length in 2..30 && '.' !in it && !it.equals(provider.host, ignoreCase = true) }

    /**
     * The words of an error page, for the debug log. It says why a server refused. Addresses, and every part
     * of the requested [url] (which holds the login), are left out.
     */
    fun excerpt(body: String, url: HttpUrl): String {
        var text = body.replace(Regex("(?s)<(script|style)\\b.*?</\\1>|<[^>]*>"), " ")
        text = Regex("(?i)\\b[a-z][a-z0-9+.-]*://\\S+").replace(text, "[address]")
        // Host names and IP addresses.
        text = Regex("(?i)\\b(?:[a-z0-9-]+\\.)+[a-z0-9-]+\\b(?::\\d+)?").replace(text) {
            if (it.value.all { c -> c.isDigit() || c == '.' } && it.value.count { c -> c == '.' } < 3) it.value else "[address]"
        }
        val secrets = (url.pathSegments + url.queryParameterNames.flatMap { url.queryParameterValues(it) } + provider.host)
            .filterNotNull().map { it.substringBeforeLast('.') }.filter { it.length >= 3 && it !in listOf("live", "movie", "series") }
        for (secret in secrets.sortedByDescending { it.length }) text = text.replace(secret, "[hidden]", ignoreCase = true)
        return text.replace(Regex("\\s+"), " ").trim().take(300)
    }
}
