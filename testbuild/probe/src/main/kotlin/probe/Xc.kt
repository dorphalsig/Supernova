package probe

import kotlinx.serialization.json.*
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

data class Account(val server: String, val user: String, val password: String) {
    /** The server address without a path. A missing scheme means http. */
    val base: HttpUrl = run {
        val s = server.trim().trimEnd('/')
        val url = (if ("://" in s) s else "http://$s").toHttpUrlOrNull()
        requireNotNull(url) { "The server address is not valid." }
    }

    val host: String get() = base.host

    fun hideIn(report: Report) {
        val parts = host.split('.')
        val domain = if (parts.size > 1 && parts.last().toIntOrNull() == null) parts.takeLast(2).joinToString(".") else null
        val name = if (domain != null && parts[parts.size - 2].length >= 5) parts[parts.size - 2] else null
        report.hide(server.trim(), user, password, host, domain, name)
    }

    private fun builder() = base.newBuilder()

    fun api(vararg params: Pair<String, String>): HttpUrl = builder().addPathSegment("player_api.php")
        .addQueryParameter("username", user).addQueryParameter("password", password)
        .apply { params.forEach { addQueryParameter(it.first, it.second) } }.build()

    fun guide(): HttpUrl = builder().addPathSegment("xmltv.php")
        .addQueryParameter("username", user).addQueryParameter("password", password).build()

    /** kind is live, movie or series. */
    fun stream(kind: String, id: String, extension: String): HttpUrl = builder()
        .addPathSegment(kind).addPathSegment(user).addPathSegment(password).addPathSegment("$id.$extension").build()
}

/** How long one request took and how big the answer was. */
data class Fetch(val code: Int, val headersMs: Long, val totalMs: Long, val bytes: Long, val gzip: Boolean)

data class Login(
    val auth: Boolean, val status: String?, val maxConnections: Int?, val activeCons: Int?,
    val formats: List<String>, val timezoneOffsetKnown: Boolean,
)

fun httpClient(): OkHttpClient = OkHttpClient.Builder()
    .protocols(listOf(Protocol.HTTP_1_1))
    // No idle connections: a closed stream must really be closed.
    .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))
    .connectTimeout(8, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .build()

private const val AGENT = "SuprnovaTest/0.1"

/** Downloads to a file, still compressed if the server compressed it. Throws [HttpError] for a bad code. */
fun OkHttpClient.download(url: HttpUrl, into: File): Fetch {
    val start = System.nanoTime()
    val request = Request.Builder().url(url).header("User-Agent", AGENT).header("Accept-Encoding", "gzip").build()
    newCall(request).execute().use { response ->
        val headers = millisSince(start)
        if (!response.isSuccessful) throw HttpError(response.code)
        val bytes = into.outputStream().use { out -> response.body.byteStream().copyTo(out, 65536) }
        return Fetch(response.code, headers, millisSince(start), bytes, response.header("Content-Encoding") == "gzip")
    }
}

/** Opens a downloaded file, whether it is gzip or plain. */
fun open(file: File): InputStream {
    val input = file.inputStream().buffered(65536)
    input.mark(2)
    val gzip = input.read() == 0x1f && input.read() == 0x8b
    input.reset()
    return if (gzip) GZIPInputStream(input, 65536) else input
}

class Xc(val account: Account, private val http: OkHttpClient, private val dir: File) {
    fun fetch(name: String, vararg params: Pair<String, String>): Pair<Fetch, File> {
        val file = File(dir, name)
        return http.download(account.api(*params), file) to file
    }

    fun json(vararg params: Pair<String, String>): Pair<Fetch, JsonElement> {
        val (fetch, file) = fetch("answer.json", *params)
        val element = open(file).use { Json.parseToJsonElement(it.readBytes().decodeToString()) }
        file.delete()
        return fetch to element
    }

    fun login(): Pair<Fetch, Login> {
        val (fetch, element) = json()
        return fetch to parseLogin(element)
    }
}

fun parseLogin(element: JsonElement): Login {
    val root = element as? JsonObject
    val user = root?.get("user_info") as? JsonObject ?: root
    val server = root?.get("server_info") as? JsonObject
    return Login(
        auth = user?.text("auth") == "1",
        status = user?.text("status"),
        maxConnections = user?.text("max_connections")?.toIntOrNull(),
        activeCons = user?.text("active_cons")?.toIntOrNull(),
        formats = (user?.get("allowed_output_formats") as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
        timezoneOffsetKnown = server?.text("timezone") != null,
    )
}

/** A field as text, whether the provider sent text or a number. Empty and null count as missing. */
fun JsonObject.text(key: String): String? =
    (this[key] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.content?.trim()?.ifEmpty { null }
