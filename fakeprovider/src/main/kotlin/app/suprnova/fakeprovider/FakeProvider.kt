package app.suprnova.fakeprovider

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import java.util.logging.Logger
import java.util.zip.GZIPOutputStream
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockResponseBody
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import mockwebserver3.SocketEffect
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import okio.BufferedSink

/**
 * An invented XC provider. It answers well until a fault is switched on with [fail] or the account is
 * changed. Tests use it in their own process, and [main] runs it on a computer.
 *
 * @param bind the address to listen on. The default is this machine only.
 * @param otherHost the host name of redirects. Without it, `localhost` and `127.0.0.1` swap.
 */
class FakeProvider(
    port: Int = 0,
    bind: InetAddress = InetAddress.getByName("127.0.0.1"),
    private val otherHost: String? = null,
) : AutoCloseable {
    private val server = MockWebServer()
    private val other = MockWebServer()
    private var untrusted: MockWebServer? = null
    private val active = CopyOnWriteArrayList<Active>()
    private val login = LinkedHashMap<String, Any?>()
    private val streaming = AtomicInteger()

    /** Connections given to streams whose body has not started yet: when each one lapses. Guarded by itself. */
    private val reserved = ArrayList<Long>()
    private val catalogRequests = AtomicInteger()

    /** How often the stalled streams were broken off. */
    private val breaks = AtomicInteger()

    @Volatile
    private var closed = false

    /** Path and action of every request, without the login. A request for a part of a movie adds its Range, such as `bytes=5000-`. */
    val requests: MutableList<String> = CopyOnWriteArrayList()

    /** The login that is accepted. A test changes it, as a provider or the user would. */
    @Volatile var username = USER
    @Volatile var password = PASSWORD

    /** Streams that other devices of the account play. They count towards the limit. */
    @Volatile var otherDevices = 0

    /** `max_connections` of the account. A stream above it is refused with [refusalCode]. With 0 the connection ends without an answer. */
    @Volatile var maxConnections = 1
    @Volatile var refusalCode = 403

    /** What was refused because of the limit, in order. */
    val refused: MutableList<String> = CopyOnWriteArrayList()

    /**
     * Whether category, list, guide and picture requests use connections too, as with some providers: they count in
     * `active_cons` and are refused above the limit. Off, as with the provider that was measured.
     */
    @Volatile var catalogCounts = false

    /** Adds wrong and odd entries to categories, lists and both guides. */
    @Volatile var brokenEntries = false

    /** Sends the guide file packed with gzip. */
    @Volatile var gzipGuide = false

    /** The length in bytes of a movie with the fault Truncated. Half of the file, which ends within a picture. */
    @Volatile var movieCut = HALF_MOVIE

    init {
        val dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = answer(request)
        }
        server.dispatcher = dispatcher
        other.dispatcher = dispatcher
        server.start(bind, port)
        other.start(bind, 0)
        log.info("fake provider listens on port ${server.port}, redirects go to port ${other.port}")
    }

    /** The port of the first server. */
    val port: Int get() = server.port

    /** The server address to type into the app when it runs on this machine. */
    val address: String get() = "http://127.0.0.1:$port"

    /** Nobody listens here: the connection is refused. */
    val refusedAddress: String get() = "http://127.0.0.1:" + ServerSocket(0).use { it.localPort }

    /** A name that no name server knows. */
    val unknownNameAddress: String = "http://provider.invalid"

    /** HTTPS with a certificate that no device trusts: a TLS error. */
    val untrustedAddress: String by lazy {
        val certificate = HeldCertificate.Builder().addSubjectAlternativeName("127.0.0.1").build()
        val tls = HandshakeCertificates.Builder().heldCertificate(certificate).build()
        val secure = MockWebServer()
        secure.useHttps(tls.sslSocketFactory())
        secure.start(InetAddress.getByName("127.0.0.1"), 0)
        untrusted = secure
        "https://127.0.0.1:${secure.port}"
    }

    /**
     * Switches a fault on, for all requests or only for [endpoints]. [id] limits it to one channel
     * (STREAM, SHORT_GUIDE), movie (STREAM, DETAILS) or category (LIVE, MOVIES, SERIES), [times] to the next so many requests.
     * The fault that was switched on last wins.
     */
    fun fail(fault: Fault, vararg endpoints: Endpoint, id: String? = null, times: Int? = null) {
        val entry = Active(fault, endpoints.toSet(), id, times)
        active.add(0, entry)
        log.info("fault on: $entry")
    }

    /**
     * Closes the connection of every live stream and movie that runs with a Stall, in the middle of its answer. With it, a
     * test chooses the moment: a BreakOff can come before the player shows its first picture.
     */
    fun breakOffStalled() {
        breaks.incrementAndGet()
        log.info("stalled streams break off")
    }

    /** Sets a field of `user_info` in the login check, such as `status` to `Expired`. null sends JSON null. */
    fun login(field: String, value: Any?) = synchronized(login) { login[field] = value }

    /** Leaves a field of `user_info` out. The field `user_info` leaves the whole object out. */
    fun loginWithout(field: String) = login(field, Missing)

    /** Back to a fake without faults and with a good account. */
    fun reset() {
        active.clear()
        synchronized(login) { login.clear() }
        username = USER
        password = PASSWORD
        otherDevices = 0
        maxConnections = 1
        refusalCode = 403
        catalogCounts = false
        brokenEntries = false
        gzipGuide = false
        movieCut = HALF_MOVIE
        log.info("reset")
    }

    /** What is switched on, as `/fake` shows it. */
    fun state(): String = "faults: ${active.filter { it.times != 0 }}, login: ${synchronized(login) { login.toString() }}, " +
        "username: $username, password: $password, maxConnections: $maxConnections, otherDevices: $otherDevices, streaming: ${streaming.get()}, " +
        "catalogCounts: $catalogCounts, brokenEntries: $brokenEntries, gzipGuide: $gzipGuide"

    override fun close() {
        closed = true
        server.close()
        other.close()
        untrusted?.close()
        log.info("fake provider stopped")
    }

    private fun answer(request: RecordedRequest): MockResponse {
        val url = request.url
        val path = url.pathSegments
        if (path.first() == "fake") return control(url.queryParameterNames.associateWith { url.queryParameter(it).orEmpty() })
        val action = url.queryParameter("action")
        val endpoint = when {
            path.first() == "player_api.php" -> when (action) {
                null -> Endpoint.LOGIN
                "get_live_categories", "get_vod_categories", "get_series_categories" -> Endpoint.CATEGORIES
                "get_live_streams" -> Endpoint.LIVE
                "get_vod_streams" -> Endpoint.MOVIES
                "get_series" -> Endpoint.SERIES
                "get_short_epg" -> Endpoint.SHORT_GUIDE
                "get_vod_info" -> Endpoint.DETAILS
                else -> null
            }
            path.first() == "xmltv.php" -> Endpoint.GUIDE
            path.first() in STREAM_PATHS || path.first() == "hls" -> Endpoint.STREAM
            path.first() == "logo" -> Endpoint.PICTURE
            else -> null
        }
        val what = if (path.first() in STREAM_PATHS) "${path.first()}/${path.getOrElse(3) { "" }}" else path.joinToString("/")
        requests.add(listOfNotNull(what, action, request.headers["Range"]).joinToString(" "))
        log.fine { "request $what ${action ?: ""} on port ${if (isOther(request)) other.port else port}" }
        if (endpoint == null) return status(404)

        val id = when {
            path.first() in STREAM_PATHS -> path.getOrNull(3)?.substringBefore('.')
            path.first() == "hls" -> path.getOrNull(1)
            else -> url.queryParameter("stream_id") ?: url.queryParameter("vod_id") ?: url.queryParameter("category_id")
        }
        val fault = take(endpoint, id, isOther(request))
        if (fault != null) log.info("sends $fault for $what ${action ?: ""}")
        return when (fault) {
            null -> good(request, endpoint, id, null)
            is Fault.Status -> status(fault.code)
            Fault.Silence -> MockResponse.Builder().onResponseStart(SocketEffect.Stall).build()
            Fault.Html -> text("<html><body><h1>Welcome</h1></body></html>", "text/html")
            Fault.OtherJson -> text("""{"message":"something else"}""")
            Fault.EmptyObject -> text("{}")
            Fault.UserInfo -> text(userInfo())
            is Fault.Redirect -> MockResponse.Builder().code(302).addHeader("Location", fault.target ?: otherAddress(request)).build()
            is Fault.Slow, Fault.Stall, Fault.BreakOff, Fault.Truncated -> good(request, endpoint, id, fault)
        }
    }

    private fun isOther(request: RecordedRequest) = request.url.port == other.port

    /** The second server serves what the first one redirects to, so it does not redirect again. */
    private fun take(endpoint: Endpoint, id: String?, onOther: Boolean): Fault? = synchronized(active) {
        val found = active.firstOrNull { it.hits(endpoint, id) && !(onOther && it.fault is Fault.Redirect) } ?: return null
        found.times = found.times?.minus(1)
        found.fault
    }

    private fun otherAddress(request: RecordedRequest): String {
        val host = otherHost ?: if (request.url.host == "127.0.0.1") "localhost" else "127.0.0.1"
        return request.url.newBuilder().host(host).port(other.port).build().toString()
    }

    private fun good(request: RecordedRequest, endpoint: Endpoint, id: String?, fault: Fault?): MockResponse {
        val url = request.url
        val path = url.pathSegments
        if (endpoint == Endpoint.PICTURE) {
            val connection = if (!catalogCounts) null else takeConnection() ?: return refuse("$endpoint")
            return counted(bytes(Media.file("logo.png"), "image/png", fault), connection)
        }
        if (path.first() == "hls") return segment(path, fault)
        val (user, password) = if (path.first() in STREAM_PATHS) path.getOrNull(1) to path.getOrNull(2)
        else url.queryParameter("username") to url.queryParameter("password")
        if (user != username || password != this.password) {
            // As real providers: the API says auth 0, files and streams are refused.
            return if (path.first() == "player_api.php") text("""{"user_info":{"auth":0}}""") else status(401)
        }
        if (path.first() == "movie") return movie(path, request.headers["Range"], fault)
        if (endpoint == Endpoint.STREAM) return stream(path, fault)
        if (endpoint == Endpoint.LOGIN) return bytes(userInfo().toByteArray(), JSON, fault)

        val connection = if (!catalogCounts) null else takeConnection() ?: return refuse("$endpoint")

        val base = url.newBuilder().encodedPath("/").query(null).build().toString().removeSuffix("/")
        val category = url.queryParameter("category_id")
        val action = url.queryParameter("action")
        val body = when (endpoint) {
            Endpoint.GUIDE -> Catalog.xmltv(Instant.now(), brokenEntries).toByteArray()
            Endpoint.SHORT_GUIDE -> json(
                Catalog.shortGuide(id?.toIntOrNull() ?: 0, url.queryParameter("limit")?.toIntOrNull() ?: 4, Instant.now(), brokenEntries),
            ).toString().toByteArray()
            Endpoint.DETAILS -> json(Catalog.details(base, id?.toIntOrNull() ?: 0)).toString().toByteArray()
            Endpoint.CATEGORIES -> json(Catalog.categories(action!!) + if (brokenEntries) Catalog.brokenCategories() else emptyList())
                .toString().toByteArray()
            else -> {
                val entries = when (endpoint) {
                    Endpoint.LIVE -> Catalog.channels(base)
                    Endpoint.MOVIES -> Catalog.movies(base)
                    else -> Catalog.series(base)
                }.filter { category == null || it["category_id"] == category }
                json(entries + if (brokenEntries) Catalog.broken(action!!) else emptyList()).toString().toByteArray()
            }
        }
        val gzip = endpoint == Endpoint.GUIDE && gzipGuide
        val sent = if (gzip) pack(body) else body
        val type = when {
            gzip -> "application/gzip"
            endpoint == Endpoint.GUIDE -> "text/xml"
            else -> JSON
        }
        return counted(bytes(sent, type, fault), connection)
    }

    private fun userInfo(): String {
        val info = linkedMapOf<String, Any?>(
            "username" to username, "auth" to 1, "status" to "Active",
            "exp_date" to "${Instant.now().epochSecond + 365 * 86_400}", "max_connections" to "$maxConnections",
            "active_cons" to "${inUse()}", "allowed_output_formats" to listOf("m3u8", "ts"),
        )
        val changed = synchronized(login) { LinkedHashMap(login) }
        info.putAll(changed)
        info.values.removeAll { it === Missing }
        val server = mapOf("url" to "other.invalid", "port" to "80", "timezone" to "UTC")
        return json(if (changed["user_info"] === Missing) mapOf("server_info" to server) else mapOf("user_info" to info, "server_info" to server))
            .toString()
    }

    private fun refuse(what: String): MockResponse {
        log.info("refuses $what: ${inUse()} of $maxConnections connections in use")
        refused += what
        val code = refusalCode
        return if (code == 0) MockResponse.Builder().onResponseStart(SocketEffect.CloseSocket()).build() else status(code)
    }

    private fun status(code: Int) = MockResponse.Builder().code(code).build()

    private fun text(body: String, type: String = JSON) = bytes(body.toByteArray(), type, null)

    private fun bytes(body: ByteArray, type: String, fault: Fault?): MockResponse {
        val sent = if (fault == Fault.Truncated) body.copyOf(body.size / 2) else body
        val builder = MockResponse.Builder().addHeader("Content-Type", type).body(okio.Buffer().write(sent))
        if (fault is Fault.Slow) builder.body(slowly(sent, fault.millis))
        if (fault == Fault.Stall) builder.onResponseBody(SocketEffect.Stall)
        if (fault == Fault.BreakOff) builder.onResponseBody(SocketEffect.ShutdownConnection)
        return builder.build()
    }

    /** The body in small parts over [millis], so that a client that gave up is noticed quickly. */
    private fun slowly(data: ByteArray, millis: Long) = object : MockResponseBody {
        override val contentLength = data.size.toLong()

        override fun writeTo(sink: BufferedSink) {
            val parts = maxOf(1, millis / 100).toInt()
            val size = data.size / parts + 1
            var at = 0
            repeat(parts) {
                Thread.sleep(minOf(100, millis))
                val length = minOf(size, data.size - at)
                sink.write(data, at, length).flush()
                at += length
            }
        }
    }

    /** Counts the request as running until its body is sent. */
    private fun counted(response: MockResponse, connection: Long?): MockResponse {
        val body = response.body
        // A stalled answer never ends, so it would hold its connection for good.
        if (body == null || response.onResponseBody == SocketEffect.Stall) {
            connection?.let(::giveBack)
            return response
        }
        synchronized(reserved) {
            reserved.remove(connection)
            catalogRequests.incrementAndGet()
        }
        return response.newBuilder().body(object : MockResponseBody {
            override val contentLength = body.contentLength
            override fun writeTo(sink: BufferedSink) = try {
                body.writeTo(sink)
            } finally {
                catalogRequests.decrementAndGet()
                Unit
            }
        }).build()
    }

    private fun inUse(): Int = synchronized(reserved) {
        reserved.removeAll { it < System.nanoTime() }
        streaming.get() + reserved.size + otherDevices + if (catalogCounts) catalogRequests.get() else 0
    }

    /**
     * Waits for a free connection and takes it, checked and counted in one step. null if none gets free.
     * The wait is for a player that changes the channel: it closes one stream just before the next one.
     * A connection that is taken for a body that never starts lapses after a while.
     */
    private fun takeConnection(): Long? {
        val end = System.nanoTime() + 600_000_000
        while (true) {
            synchronized(reserved) {
                if (inUse() < maxConnections) return (System.nanoTime() + RESERVATION).also { reserved.add(it) }
            }
            if (otherDevices >= maxConnections || System.nanoTime() > end) return null
            Thread.sleep(20)
        }
    }

    private fun giveBack(connection: Long) {
        synchronized(reserved) { reserved.remove(connection) }
    }

    private fun stream(path: List<String>, fault: Fault?): MockResponse {
        val file = path.getOrNull(3) ?: return status(404)
        val id = file.substringBefore('.').toIntOrNull()?.takeIf { it in 1..Catalog.CHANNELS } ?: return status(404)
        val connection = takeConnection() ?: return refuse("channel $id")
        val radio = id == Catalog.RADIO_CHANNEL
        return when (file.substringAfter('.')) {
            "ts" -> live(radio, fault, connection)
            // An HLS viewer holds no connection here: it only needs a free one.
            "m3u8" -> bytes(playlist(id).toByteArray(), "application/vnd.apple.mpegurl", fault).also { giveBack(connection) }
            else -> status(404).also { giveBack(connection) }
        }
    }

    /** The same file for every movie and extension, from the first byte of [range] on. A Truncated one is [movieCut] bytes long. */
    private fun movie(path: List<String>, range: String?, fault: Fault?): MockResponse {
        val id = path.getOrNull(3)?.substringBefore('.')?.toIntOrNull()?.takeIf(Catalog::isMovie) ?: return status(404)
        val file = Media.file("movie.mp4").let { if (fault == Fault.Truncated) it.copyOf(movieCut) else it }
        val from = if (range == null) 0 else FROM_BYTE.matchEntire(range)?.groupValues?.get(1)?.toIntOrNull() ?: return status(400)
        if (from >= file.size) return status(416)
        val connection = takeConnection() ?: return refuse("movie $id")
        val answer = MockResponse.Builder()
            .body(movieBody(file, from, fault, connection))
            .addHeader("Content-Type", "video/mp4")
            .addHeader("Accept-Ranges", "bytes")
            .addHeader("Connection", "close")
            .onResponseEnd(SocketEffect.ShutdownConnection)
        if (range != null) answer.code(206).addHeader("Content-Range", "bytes $from-${file.size - 1}/${file.size}")
        return answer.build()
    }

    /**
     * About the first minute at once, then 10 times as fast as playback. So the request still uses its connection while
     * the movie plays, as with a real movie, which is too large for the buffers. A Stall or BreakOff comes after about
     * 20 seconds of the movie.
     */
    private fun movieBody(file: ByteArray, from: Int, fault: Fault?, connection: Long) = object : MockResponseBody {
        override val contentLength = (file.size - from).toLong()

        override fun writeTo(sink: BufferedSink) {
            synchronized(reserved) {
                reserved.remove(connection)
                streaming.incrementAndGet()
            }
            val breaksBefore = breaks.get()
            var counted = true
            try {
                val part = Media.file("movie.mp4").size / Media.MOVIE_SECONDS
                val faultAt = maxOf(from, MOVIE_INDEX) + 20 * part
                for (at in from until file.size step part) {
                    if (closed) return
                    if (at >= faultAt && fault == Fault.BreakOff) return
                    if (at >= faultAt && fault == Fault.Stall) {
                        streaming.decrementAndGet()
                        counted = false
                        return stall(breaksBefore)
                    }
                    sink.write(file, at, minOf(part, file.size - at)).flush()
                    if (at - from >= MOVIE_HEAD_START) Thread.sleep(100)
                }
            } catch (e: IOException) {
                log.fine { "player closed the movie: ${e.message}" }
            } finally {
                if (counted) streaming.decrementAndGet()
            }
        }
    }

    /**
     * Sends nothing more, until [breakOffStalled] is called after the stream began with [breaksBefore]. The caller stops
     * counting the stream first, because a closed one is not noticed here.
     */
    private fun stall(breaksBefore: Int) {
        while (!closed && breaks.get() == breaksBefore) Thread.sleep(100)
    }

    /** A live playlist of the last 3 segments. It never ends. */
    private fun playlist(id: Int): String {
        val newest = System.currentTimeMillis() / 1000 / Media.SEGMENT_SECONDS
        return buildString {
            append("#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:${Media.SEGMENT_SECONDS}\n#EXT-X-MEDIA-SEQUENCE:${newest - 2}\n")
            for (i in newest - 2..newest) append("#EXTINF:${Media.SEGMENT_SECONDS}.0,\n/hls/$id/$i.ts\n")
        }
    }

    private fun segment(path: List<String>, fault: Fault?): MockResponse {
        val id = path.getOrNull(1)?.toIntOrNull() ?: return status(404)
        val index = path.getOrNull(2)?.substringBefore('.')?.toLongOrNull() ?: return status(404)
        return bytes(Media.segment(id == Catalog.RADIO_CHANNEL, index), "video/mp2t", fault)
    }

    /**
     * MPEG-TS without a length: two segments at once, then at the speed of playback. A Stall or BreakOff
     * comes after those two segments, a Truncated stream ends after one clip.
     */
    private fun live(radio: Boolean, fault: Fault?, connection: Long): MockResponse {
        val body = object : MockResponseBody {
            override val contentLength = -1L

            override fun writeTo(sink: BufferedSink) {
                synchronized(reserved) {
                    reserved.remove(connection)
                    streaming.incrementAndGet()
                }
                val breaksBefore = breaks.get()
                var counted = true
                try {
                    var index = 0L
                    while (!closed) {
                        if (index == HEAD_START && fault == Fault.BreakOff) return
                        if (index == HEAD_START && fault == Fault.Stall) {
                            streaming.decrementAndGet()
                            counted = false
                            return stall(breaksBefore)
                        }
                        if (index == Media.SEGMENTS.toLong() && fault == Fault.Truncated) return
                        send(sink, Media.segment(radio, index), paced = index >= HEAD_START)
                        index++
                    }
                } catch (e: IOException) {
                    log.fine { "player closed the stream: ${e.message}" }
                } finally {
                    if (counted) streaming.decrementAndGet()
                }
            }

            /** In small parts, so that a closed connection is noticed quickly. */
            private fun send(sink: BufferedSink, data: ByteArray, paced: Boolean) {
                val parts = Media.SEGMENT_SECONDS * 10
                val size = (data.size / parts / 188 + 1) * 188
                for (at in data.indices step size) {
                    sink.write(data, at, minOf(size, data.size - at))
                    sink.flush()
                    if (paced) Thread.sleep(100)
                }
            }
        }
        return MockResponse.Builder()
            .body(body)
            .removeHeader("Content-Length")
            .removeHeader("Transfer-Encoding")
            .addHeader("Content-Type", "video/mp2t")
            .addHeader("Connection", "close")
            .onResponseEnd(SocketEffect.ShutdownConnection)
            .build()
    }

    private fun pack(data: ByteArray): ByteArray =
        ByteArrayOutputStream().also { out -> GZIPOutputStream(out).use { it.write(data) } }.toByteArray()

    /** `/fake?...` changes the fake while it runs. See the README for the names. */
    private fun control(values: Map<String, String>): MockResponse = try {
        apply(values)
        text(state(), "text/plain")
    } catch (e: IllegalArgumentException) {
        log.info("control refused: ${e.message}")
        MockResponse.Builder().code(400).body(e.message ?: "wrong value").build()
    }

    internal fun apply(values: Map<String, String>) {
        if ("reset" in values) reset()
        for ((name, value) in values) {
            when {
                name in setOf("reset", "on", "id", "times") -> Unit
                name == "fault" -> fail(
                    faultOf(value),
                    *values["on"]?.split(",")?.map { Endpoint.valueOf(it.uppercase()) }.orEmpty().toTypedArray(),
                    id = values["id"],
                    times = values["times"]?.toInt(),
                )
                name == "username" -> username = value
                name == "password" -> password = value
                name.startsWith("login.") -> if (value == "missing") loginWithout(name.substring(6)) else login(name.substring(6), value)
                name == "maxConnections" -> maxConnections = value.toInt()
                name == "otherDevices" -> otherDevices = value.toInt()
                name == "refusalCode" -> refusalCode = value.toInt()
                name == "catalogCounts" -> catalogCounts = value.toBooleanStrict()
                name == "brokenEntries" -> brokenEntries = value.toBooleanStrict()
                name == "gzipGuide" -> gzipGuide = value.toBooleanStrict()
                else -> throw IllegalArgumentException("unknown name $name")
            }
        }
    }

    private fun faultOf(value: String): Fault {
        val (name, argument) = value.split(":", limit = 2).let { it[0].lowercase() to it.getOrNull(1) }
        name.toIntOrNull()?.let { return Fault.Status(it) }
        return when (name) {
            "silence" -> Fault.Silence
            "stall" -> Fault.Stall
            "breakoff" -> Fault.BreakOff
            "truncated" -> Fault.Truncated
            "html" -> Fault.Html
            "otherjson" -> Fault.OtherJson
            "emptyobject" -> Fault.EmptyObject
            "userinfo" -> Fault.UserInfo
            "redirect" -> Fault.Redirect(argument)
            "slow" -> Fault.Slow(argument?.toLong() ?: 5_000)
            else -> throw IllegalArgumentException("unknown fault $name")
        }
    }

    private object Missing {
        override fun toString() = "missing"
    }

    companion object {
        /** The only login that the fake accepts. */
        const val USER = "testuser"
        const val PASSWORD = "testpass"
        private const val JSON = "application/json"
        private const val HEAD_START = 2L
        private val HALF_MOVIE = Media.file("movie.mp4").size / 2
        private const val MOVIE_HEAD_START = 440_000

        /** The index at the front of the movie ends here. */
        private const val MOVIE_INDEX = 283_000

        /** Their paths hold the login: `/live/{user}/{password}/{id}.{extension}`. */
        private val STREAM_PATHS = setOf("live", "movie")
        private val FROM_BYTE = Regex("bytes=(\\d+)-")
        private const val RESERVATION = 2_000_000_000L
        private val log = Logger.getLogger("fakeprovider")

        /** This computer's address in the home network, which an emulator reaches as a second host. */
        internal fun homeNetworkAddress(): String? = NetworkInterface.getNetworkInterfaces().asSequence()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.asSequence() }
            .firstOrNull { it.isSiteLocalAddress && it is java.net.Inet4Address }?.hostAddress
    }
}
