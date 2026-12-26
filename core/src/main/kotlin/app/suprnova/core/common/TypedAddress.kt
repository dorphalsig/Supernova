package app.suprnova.core.common

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

interface TypedAddress { fun clean(text: String): String? }                  // null: not readable. Rules in xc-requests.md

/** The rules of "Address typed by the user" in xc-requests.md. */
internal class RealTypedAddress : TypedAddress {
    override fun clean(text: String): String? {
        val typed = text.trim()
        val web = typed.startsWith("http://", ignoreCase = true) || typed.startsWith("https://", ignoreCase = true)
        // Without this check another scheme would be read as the host name.
        if (!web && OTHER_SCHEME.containsMatchIn(typed)) return null
        val url = (if (web) typed else "http://$typed").toHttpUrlOrNull() ?: return null
        // Only scheme, host and port are taken over. So a login before the host is never saved.
        return HttpUrl.Builder().scheme(url.scheme).host(url.host).port(url.port).build().toString().removeSuffix("/")
    }

    private companion object {
        val OTHER_SCHEME = Regex("^[A-Za-z][A-Za-z0-9+.-]*://")
    }
}
