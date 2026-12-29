package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Login
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.VaultResult
import java.net.URLEncoder
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Puts marks in place of the login and of the provider's own server, so that no stored address holds them (DEC-33).
 *
 * An address is on the own server if host and port are those of one of the account's server addresses. Only such an
 * address gets marks, and only there the marks are filled in again. So a mark in an address of another host never
 * sends the login there.
 *
 * @param savedLogin `SecretReader.login`
 * @param accountServers `ServerMemory.servers`
 */
class RealAddresses(
    private val savedLogin: suspend (AccountId) -> VaultResult<Login?>,
    private val servers: Servers,
    private val accountServers: suspend (AccountId) -> List<ServerAddress>,
) : Addresses {

    /** A list has one picture for each entry, so the login, the servers and the search patterns are prepared before them. */
    override suspend fun marks(account: AccountId): Marks {
        // Without the login nothing can be searched for, so no address may be used.
        val secrets = Secrets(login(account) ?: return Marks { null })
        val own = accountServers(account).mapNotNull { it.url.toHttpUrlOrNull() }
        return Marks { withMarks(it, secrets, own) }
    }

    /** Also null if the address is no web address. */
    private fun withMarks(address: String, secrets: Secrets, servers: List<HttpUrl>): String? {
        val url = address.toHttpUrlOrNull() ?: return null
        val parts = Parts.of(url.toString())
        val own = servers.any { it.host == url.host && it.port == url.port }
        if (own) return "${parts.scheme}${secrets.mark(parts.userInfo)}$SERVER${secrets.mark(parts.rest)}"
        return url.toString().takeUnless { secrets.areIn(parts.userInfo + parts.rest, url.host) }
    }

    override suspend fun toRequest(account: AccountId, stored: String): HttpUrl? {
        val parts = Parts.of(stored)
        if (parts.host != SERVER) return stored.toHttpUrlOrNull()
        if (accountServers(account).isEmpty()) return null
        val server = servers.inUse(account).url.toHttpUrlOrNull() ?: return null
        var userInfo = parts.userInfo
        var rest = parts.rest
        if (MARK.containsMatchIn(userInfo + rest)) {
            val login = login(account) ?: return null
            userInfo = fill(userInfo, login)
            rest = fill(rest, login)
        }
        val authority = Parts.of(server.toString()).host
        // The scheme too is the server's: a login must not go out unencrypted to a server entered with HTTPS.
        return "${server.scheme}://$userInfo$authority$rest".toHttpUrlOrNull()
    }

    private suspend fun login(account: AccountId): Login? = (savedLogin(account) as? VaultResult.Ok)?.value

    private fun fill(text: String, login: Login): String = MARK.replace(text) {
        when (it.value) {
            "{u}" -> login.username
            "{p}" -> login.password
            "{ue}" -> encoded(login.username)
            else -> encoded(login.password)
        }
    }

    /** An address as text: `http://`, `name:password@` or nothing, host with port, and everything from the `/` on. */
    private class Parts(val scheme: String, val userInfo: String, val host: String, val rest: String) {
        companion object {
            fun of(address: String): Parts {
                val start = address.indexOf("://").let { if (it < 0) 0 else it + 3 }
                val end = address.indexOf('/', start).let { if (it < 0) address.length else it }
                val at = address.substring(start, end).lastIndexOf('@') + 1
                return Parts(
                    address.substring(0, start), address.substring(start, start + at),
                    address.substring(start + at, end), address.substring(end),
                )
            }
        }
    }

    /**
     * Finds username and password in every way an address can write them: each character as it is or
     * percent-encoded. An empty value is not searched for. The longer value goes first, in case it holds the other.
     */
    private class Secrets(login: Login) {
        private val values = listOf(login.username to "u", login.password to "p")
            .filter { it.first.isNotEmpty() }
            .sortedByDescending { it.first.length }
        private val pattern = values.joinToString("|") { "(${pattern(it.first)})" }
        private val exact = Regex(pattern)
        private val inAnyCase = Regex(pattern, RegexOption.IGNORE_CASE)

        fun mark(text: String): String {
            if (values.isEmpty()) return text
            return exact.replace(text) { found ->
                val index = values.indices.first { found.groups[it + 1] != null }
                val (value, name) = values[index]
                if (found.value == value) "{$name}" else "{${name}e}"
            }
        }

        /** Host names have no case, so in [host] the case does not count. */
        fun areIn(text: String, host: String): Boolean = values.isNotEmpty() &&
            (exact.containsMatchIn(text) || inAnyCase.containsMatchIn(host))

        private fun pattern(value: String): String = value.codePoints().toArray().joinToString("") { point ->
            val character = String(Character.toChars(point))
            val percent = character.toByteArray().joinToString("") { "%%%02X".format(it.toInt() and 0xFF) }
            // Forms in a query write a space as "+".
            val plus = if (character == " ") "|\\+" else ""
            "(?:(?i:$percent)|${Regex.escape(character)}$plus)"
        }
    }

    private companion object {
        const val SERVER = "{server}"
        val MARK = Regex("\\{(u|p|ue|pe)\\}")

        fun encoded(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
