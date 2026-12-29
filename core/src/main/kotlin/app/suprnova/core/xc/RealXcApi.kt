package app.suprnova.core.xc

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Login
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.StartLimit
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.VaultResult
import app.suprnova.core.connections.Permit
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.DecodeSequenceMode
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeToSequence
import okhttp3.Call
import okhttp3.Connection
import okhttp3.EventListener
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okio.Buffer
import okio.BufferedSource
import okio.ByteString.Companion.decodeHex
import okio.buffer
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("xc")

/** The first two bytes of a packed file. */
private val GZIP = "1f8b".decodeHex()

/** Enough of a file to see what it is. */
private const val GUIDE_HEAD = 512L

/** A list goes to its reader in pieces of this size. Each one ends a block of the packing, so small ones would pack badly. */
private const val PIECE = 256L * 1024

/** The beginnings of an XMLTV file that is not packed. */
private val XMLTV_STARTS = listOf("<?xml", "<tv", "<!DOCTYPE tv", "<!--")

/**
 * Reads the categories, lists, guides and movie details of the provider, and builds the address of a live stream.
 *
 * A list is read element by element, so its size does not matter for the memory. A whole list goes through a file of
 * [files], because storing takes longer than downloading. A request ends when its coroutine is
 * cancelled. Every fault of a request is a [ListResult.Failed], by the table "What the answer of a request means".
 *
 * The parts that it needs come as functions, so that the graph does not create them before the first request.
 *
 * @param savedLogin `SecretReader.login`
 * @param client the client for the provider
 * @param marks `Addresses.marks` with the given login in place of the saved one. A login that is saved while an answer
 * comes must not change what is searched for in it (#297)
 * @param allowTyped `HostList.allowTyped`, for an address that is not saved yet
 * @param playing whether a channel plays now
 */
class RealXcApi(
    private val savedLogin: suspend (AccountId) -> VaultResult<Login?>,
    private val client: () -> OkHttpClient,
    private val servers: Servers,
    private val marks: suspend (AccountId, Login) -> Marks,
    private val allowTyped: (String) -> AutoCloseable,
    private val network: CoroutineDispatcher,
    private val files: ListFiles,
    private val playing: () -> Boolean,
) : XcApi {

    override suspend fun categories(permit: Permit, account: AccountId, type: ListType): ListResult<List<CategoryEntry>> =
        atServerInUse(account) { login, server ->
            readCategories(permit, server.url, login, type) { servers.noAnswer(account, server, it) }
        }

    override suspend fun categoriesAt(
        permit: Permit, address: String, with: LoginSource, type: ListType,
    ): ListResult<List<CategoryEntry>> = withContext(network) {
        val login = when (with) {
            is LoginSource.Typed -> with.login
            is LoginSource.Saved -> login(with.account) ?: return@withContext ListResult.Failed(SyncProblem.LOGIN_UNREADABLE)
        }
        // A typed address belongs to no account, so there is nobody to tell that it gave no answer.
        allowTyped(address).use { readCategories(permit, address, login, type) {} }
    }

    override suspend fun readList(
        permit: Permit, account: AccountId, type: ListType, category: String?,
        onFound: (found: Int, complete: Boolean) -> Unit, onBatch: suspend (List<ProviderEntry>) -> Unit,
    ): ListResult<ListSummary> = atServerInUse(account) { login, server ->
        val action = when (type) {
            ListType.LIVE -> "get_live_streams"
            ListType.MOVIE -> "get_vod_streams"
            ListType.SERIES -> "get_series"
        }
        val url = api(server.url, login, action)?.apply { category?.let { addQueryParameter("category_id", it) } }?.build()
        log.info("Reading list {} of account {}", type, account.value)
        val noAnswer = { connected: Boolean -> servers.noAnswer(account, server, connected) }
        val prepare = suspend { marks(account, login) }
        val result = if (category == null) {
            readThroughFile(permit, url, type, prepare, noAnswer, onFound, onBatch)
        } else {
            request(permit, url, noAnswer) { source -> readEntries(source, type, category, prepare, onBatch) }
        }
        if (result is ListResult.Complete) {
            log.info("Read list {}: {} entries, {} skipped", type, result.value.delivered, result.value.skipped)
        }
        result
    }

    /** Downloads into a file and reads the entries from it at the same time. The file is deleted at the end, whatever happens. */
    private suspend fun readThroughFile(
        permit: Permit, url: HttpUrl?, type: ListType, prepare: suspend () -> Marks, noAnswer: (Boolean) -> Unit,
        onFound: (Int, Boolean) -> Unit, onBatch: suspend (List<ProviderEntry>) -> Unit,
    ): ListResult<ListSummary> = try {
        coroutineScope {
            files.create().use { file ->
                // Both sides may wait for each other, and only closing the file wakes them after a cancel.
                val close = launch(start = CoroutineStart.UNDISPATCHED) {
                    try {
                        awaitCancellation()
                    } finally {
                        file.close()
                    }
                }
                val reading = async {
                    try {
                        file.source().buffer().use { readEntries(it, type, requested = "", prepare, onBatch) }
                    } catch (e: IOException) {
                        // Closing the file ends a cancelled or failed load. That is no fault of the reader, and it can
                        // see the closed file before it is cancelled itself.
                        if (file.isClosed) throw CancellationException("The list is no longer read", e)
                        throw e
                    }
                }
                val loaded = request(permit, url, noAnswer, StartLimit(Tunables.LIST_START_LIMIT)) { download(it, file, onFound) }
                val result = when (loaded) {
                    is ListResult.Complete -> {
                        onFound(loaded.value, true)
                        reading.await() ?: failed(SyncProblem.NOT_A_LIST)
                    }
                    is ListResult.Failed -> {
                        reading.cancel()
                        file.close()
                        reading.join()
                        loaded
                    }
                }
                close.cancel()
                result
            }
        }
    } catch (e: ListFileFullException) {
        log.info("The file for a list can't be written")
        failed(SyncProblem.STORAGE_FULL)
    } catch (_: SerializationException) {
        failed(SyncProblem.BROKEN_OFF)
    }

    /** Returns the number of entries, or null if the answer is no list. */
    private fun download(source: BufferedSource, file: ListFile, onFound: (Int, Boolean) -> Unit): ListResult<Int>? {
        val first = firstCharacter(source)
        // Only the begin of the answer may take long.
        source.timeout().timeout(client().readTimeoutMillis.toLong(), TimeUnit.MILLISECONDS)
        if (first != '[' && !(first == '{' && firstCharacter(source, skip = 1) == '}')) return null
        val counter = ElementCounter()
        val part = ByteArray(DEFAULT_BUFFER_SIZE)
        val piece = Buffer()
        while (true) {
            val length = source.read(part)
            if (length > 0) {
                counter.add(part, length)
                piece.write(part, 0, length)
            }
            if (piece.size >= PIECE || (length < 0 && piece.size > 0)) {
                file.write(piece)
                onFound(counter.count, false)
                file.awaitReader(Tunables.AHEAD_WHILE_PLAYING, playing)
            }
            if (length < 0) break
        }
        if (!counter.isComplete) return failed(SyncProblem.BROKEN_OFF)
        file.end()
        return ListResult.Complete(counter.count)
    }

    override suspend fun guideFile(permit: Permit, account: AccountId, target: File): ListResult<Unit> =
        atServerInUse(account) { login, server ->
            val url = server.url.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("xmltv.php")
                ?.addQueryParameter("username", login.username)?.addQueryParameter("password", login.password)?.build()
            log.info("Loading the guide file of account {}", account.value)
            var stored = false
            try {
                request(permit, url, { servers.noAnswer(account, server, it) }) { source ->
                    when {
                        !isGuideFile(source) -> null
                        save(source, target) -> ListResult.Complete(Unit)
                        else -> failed(SyncProblem.STORAGE_FULL)
                    }
                }.also { stored = it is ListResult.Complete }
            } finally {
                // Half a file is of no use.
                if (!stored) target.delete()
            }
        }

    override suspend fun shortGuide(permit: Permit, account: AccountId, channel: Long, limit: Int): ListResult<List<GuideEntry>> =
        atServerInUse(account) { login, server ->
            val url = api(server.url, login, "get_short_epg")
                ?.addQueryParameter("stream_id", channel.toString())?.addQueryParameter("limit", limit.toString())?.build()
            log.debug("Reading the short guide of a channel of account {}", account.value)
            request(permit, url, { servers.noAnswer(account, server, it) }) { source ->
                if (firstCharacter(source) != '{') return@request null
                val root = Json.parseToJsonElement(source.readUtf8())
                shortGuideOf(root, channel)?.let { ListResult.Complete(it) }
            }
        }

    override suspend fun movieDetails(permit: Permit, account: AccountId, movie: Long): ListResult<MovieDetails> =
        atServerInUse(account) { login, server ->
            val url = api(server.url, login, "get_vod_info")?.addQueryParameter("vod_id", movie.toString())?.build()
            log.debug("Reading the details of a movie of account {}", account.value)
            request(permit, url, { servers.noAnswer(account, server, it) }) { source ->
                if (firstCharacter(source) != '{') return@request null
                val root = Json.parseToJsonElement(source.readUtf8()) as? JsonObject ?: return@request null
                // Such as the answer to a rejected login. Nothing empty may be kept for it.
                if ("info" !in root && "movie_data" !in root) return@request null
                ListResult.Complete(movieDetailsOf(root, marks(account, login)::of))
            }
        }

    override suspend fun liveAddress(account: AccountId, channel: Long, server: ServerAddress, format: StreamFormat): StreamAddress? {
        val hls = format == StreamFormat.HLS
        return streamAddress(account, server, "live", "$channel." + if (hls) "m3u8" else "ts", hls)
    }

    override suspend fun movieAddress(account: AccountId, movie: Long, server: ServerAddress, extension: String?): StreamAddress? =
        streamAddress(account, server, "movie", "$movie.${extension ?: "mp4"}", isHls = false)

    private suspend fun streamAddress(account: AccountId, server: ServerAddress, folder: String, file: String, isHls: Boolean): StreamAddress? {
        val login = login(account) ?: return null
        val url = server.url.toHttpUrlOrNull()?.newBuilder()
            ?.addPathSegment(folder)?.addPathSegment(login.username)?.addPathSegment(login.password)?.addPathSegment(file)
            ?.build() ?: return null
        return StreamAddress(url, isHls)
    }

    private suspend fun <T> atServerInUse(account: AccountId, block: suspend (Login, ServerAddress) -> ListResult<T>): ListResult<T> =
        withContext(network) {
            val login = login(account) ?: return@withContext ListResult.Failed(SyncProblem.LOGIN_UNREADABLE)
            block(login, servers.inUse(account))
        }

    private suspend fun login(account: AccountId): Login? {
        val login = (savedLogin(account) as? VaultResult.Ok)?.value
        if (login == null) log.info("The saved login of account {} can't be read", account.value)
        return login
    }

    /** The address of `player_api.php` with [action]. */
    private fun api(address: String, login: Login, action: String): HttpUrl.Builder? =
        address.toHttpUrlOrNull()?.newBuilder()?.addPathSegment("player_api.php")
            ?.addQueryParameter("username", login.username)?.addQueryParameter("password", login.password)
            ?.addQueryParameter("action", action)

    private suspend fun readCategories(
        permit: Permit, address: String, login: Login, type: ListType, noAnswer: (Boolean) -> Unit,
    ): ListResult<List<CategoryEntry>> {
        val action = when (type) {
            ListType.LIVE -> "get_live_categories"
            ListType.MOVIE -> "get_vod_categories"
            ListType.SERIES -> "get_series_categories"
        }
        log.debug("Reading the categories of type {}", type)
        return request(permit, api(address, login, action)?.build(), noAnswer) { source ->
            elements(source)?.let { ListResult.Complete(it.mapNotNull(::categoryOf).toList()) }
        }
    }

    /**
     * One request. [read] gets the body of an answer with code 200 and returns null if it has another form than the
     * expected one. [noAnswer] says that the address is in doubt, and whether it took the connection.
     */
    private suspend fun <T> request(
        permit: Permit, url: HttpUrl?, noAnswer: (connected: Boolean) -> Unit, startLimit: StartLimit? = null,
        read: suspend (BufferedSource) -> ListResult<T>?,
    ): ListResult<T> = coroutineScope {
        if (url == null) return@coroutineScope failed(SyncProblem.NO_ANSWER).also { noAnswer(false) }
        var connected = false
        var answered = false
        val call = permit.requests(client()).newCall(Request.Builder().url(url).tag(StartLimit::class.java, startLimit).build())
        call.addEventListener(object : EventListener() {
            override fun connectionAcquired(call: Call, connection: Connection) {
                connected = true
            }
        })
        // Reading blocks, so only closing the call ends it soon after a cancel.
        val cancel = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        try {
            call.execute().use { response ->
                answered = true
                when (response.code) {
                    200 -> read(response.body.source()) ?: failed(SyncProblem.NOT_A_LIST).also { noAnswer(true) }
                    429 -> failed(SyncProblem.TOO_MANY_REQUESTS)
                    in 500..599 -> failed(SyncProblem.REFUSED).also { noAnswer(true) }
                    else -> failed(SyncProblem.REFUSED)
                }
            }
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            when {
                // A closed permit fails the request in several ways, so ask the permit and not the error.
                !permit.isOpen -> failed(SyncProblem.INTERRUPTED)
                e is HostRefusedException -> failed(SyncProblem.HOST_REFUSED)
                answered -> failed(SyncProblem.BROKEN_OFF)
                else -> failed(SyncProblem.NO_ANSWER).also { noAnswer(connected) }
            }
        } catch (_: SerializationException) {
            // The answer began well and is not complete JSON.
            failed(SyncProblem.BROKEN_OFF)
        } finally {
            cancel.cancel()
        }
    }

    private fun failed(problem: SyncProblem): ListResult<Nothing> {
        log.info("A request to the provider failed: {}", problem)
        return ListResult.Failed(problem)
    }

    /** The first character after white space, or null at the end. Nothing is taken from [source]. */
    private fun firstCharacter(source: BufferedSource, skip: Int = 0): Char? {
        val ahead = source.peek()
        var left = skip
        while (!ahead.exhausted()) {
            val character = ahead.readByte().toInt().toChar()
            if (!character.isWhitespace() && left-- == 0) return character
        }
        return null
    }

    /** The elements of a list answer, read one by one. `{}` is an empty list. null: the answer is no list. */
    @OptIn(ExperimentalSerializationApi::class)
    private fun elements(source: BufferedSource): Sequence<JsonElement>? = when (firstCharacter(source)) {
        '[' -> Json.decodeToSequence(source.inputStream(), JsonElement.serializer(), DecodeSequenceMode.ARRAY_WRAPPED)
        '{' -> if (firstCharacter(source, skip = 1) == '}') emptySequence() else null
        else -> null
    }

    private suspend fun readEntries(
        source: BufferedSource, type: ListType, requested: String, prepare: suspend () -> Marks,
        onBatch: suspend (List<ProviderEntry>) -> Unit,
    ): ListResult<ListSummary>? {
        val elements = elements(source) ?: return null
        val marks = prepare()
        var batch = ArrayList<ProviderEntry>(Tunables.BATCH)
        var ids = LongArray(Tunables.BATCH)
        var count = 0
        var delivered = 0
        var skipped = 0
        var unreadableId = false
        for (element in elements) {
            currentCoroutineContext().ensureActive()
            val id = idOf(element, type)
            if (id == null) {
                skipped++
                unreadableId = true
                continue
            }
            if (count == ids.size) ids = ids.copyOf(count * 2)
            ids[count++] = id
            val entry = entryOf(element as JsonObject, id, type, requested, marks::of)
            if (entry == null) {
                skipped++
                continue
            }
            batch.add(entry)
            delivered++
            if (batch.size == Tunables.BATCH) {
                onBatch(batch)
                log.debug("{} entries read", delivered)
                // A new list, because the receiver may keep the old one.
                batch = ArrayList(Tunables.BATCH)
            }
        }
        if (batch.isNotEmpty()) onBatch(batch)
        return ListResult.Complete(ListSummary(delivered, skipped, unreadableId, ids.copyOf(count).apply { sort() }))
    }

    /** Whether the answer looks like a guide file, packed or not, and not like a web page or JSON. */
    private fun isGuideFile(source: BufferedSource): Boolean {
        val ahead = source.peek()
        ahead.request(GUIDE_HEAD)
        val head = ahead.buffer.snapshot()
        if (head.startsWith(GZIP)) return true
        val start = head.utf8().removePrefix("\uFEFF").trimStart()
        return XMLTV_STARTS.any { start.startsWith(it) }
    }

    /** Writes the body to [target]. false: the file could not be written. A failed read is thrown. */
    private fun save(source: BufferedSource, target: File): Boolean {
        val output = try {
            target.parentFile?.mkdirs()
            target.outputStream()
        } catch (_: IOException) {
            return false
        }
        val input = source.inputStream()
        val part = ByteArray(DEFAULT_BUFFER_SIZE)
        output.use {
            while (true) {
                val length = input.read(part)
                if (length < 0) return true
                try {
                    it.write(part, 0, length)
                } catch (_: IOException) {
                    return false
                }
            }
        }
    }
}
