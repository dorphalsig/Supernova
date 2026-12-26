package app.suprnova.core.publicfiles

import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.catalog.ReferenceReader
import app.suprnova.core.common.HostRefusedException
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.hosts.Clients
import java.io.File
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("publicfiles")

/** The tables of the channel reference. Each one is `<name>.csv` at iptv-org and `db_<name>.csv` on the device. */
private val TABLES = listOf("channels", "feeds", "logos", "regions", "countries", "cities", "subdivisions")

/**
 * The public files: the iptv-org tables and the list of guide sources.
 *
 * @param sources opens guide-sources.json
 * @param network the thread for requests and files
 */
class RealPublicFiles(
    private val clients: Clients,
    private val reader: ReferenceReader,
    private val sources: () -> InputStream,
    private val network: CoroutineDispatcher,
) : PublicFiles {
    /** Keeps a reading of the tables and the exchange of their folders apart, so that one reading sees one download. */
    private val folders = Mutex()

    /**
     * An [address] that ends in `/` is the channel reference: all its tables are loaded into the folder [target], which
     * changes only if every table arrived and can be read. Every other address is one file.
     */
    override suspend fun download(address: String, target: File): FileResult = withContext(network) {
        val tables = address.endsWith('/')
        val next = File("${target.path}.new")
        log.info("Download of {} started", if (tables) "the channel reference" else "a public file")
        next.deleteRecursively()                                           // left over if the app was stopped
        val problem = try {
            if (tables) downloadTables(address, next, target) else downloadFile(address, next, target)
        } finally {
            next.deleteRecursively()
        }
        if (problem == null) {
            log.info("Download saved")
            FileResult.Saved
        } else {
            log.info("Download failed: {}", problem)
            FileResult.Failed(problem)
        }
    }

    private suspend fun downloadTables(address: String, next: File, target: File): SyncProblem? {
        if (!next.mkdirs()) return SyncProblem.STORAGE_FULL
        for (table in TABLES) {
            log.debug("Loading table {}", table)
            fetch("$address$table.csv", File(next, "db_$table.csv"))?.let { return it }
        }
        // The reader refuses a table that lacks a column.
        if (reader.read(next, 0) == null) return SyncProblem.BAD_FILE
        return folders.withLock { replace(next, target) }
    }

    private suspend fun downloadFile(address: String, next: File, target: File): SyncProblem? {
        next.parentFile?.mkdirs()
        return fetch(address, next) ?: if (next.renameTo(target)) null else SyncProblem.STORAGE_FULL
    }

    /** Puts the folder [next] in the place of [target]. The old tables stay if that fails. */
    private fun replace(next: File, target: File): SyncProblem? {
        val old = File("${target.path}.old")
        old.deleteRecursively()
        if (target.exists() && !target.renameTo(old)) return SyncProblem.STORAGE_FULL
        if (!next.renameTo(target)) {
            old.renameTo(target)
            return SyncProblem.STORAGE_FULL
        }
        old.deleteRecursively()
        return null
    }

    /** Loads one address into [into]. null: it arrived completely. A cancel ends the request at once. */
    private suspend fun fetch(address: String, into: File): SyncProblem? = coroutineScope {
        val call = clients.client(ClientPurpose.PUBLIC_FILE).newCall(Request.Builder().url(address).build())
        // Reading blocks, so only closing the call ends it soon after a cancel.
        val cancel = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                call.cancel()
            }
        }
        var answered = false
        try {
            call.execute().use { response ->
                answered = true
                when (response.code) {
                    200 -> {
                        save(response.body.byteStream(), into)
                        null
                    }
                    429 -> SyncProblem.TOO_MANY_REQUESTS
                    else -> SyncProblem.REFUSED
                }
            }
        } catch (e: IOException) {
            ensureActive()
            when {
                e is HostRefusedException -> SyncProblem.HOST_REFUSED
                e is NotStored -> SyncProblem.STORAGE_FULL
                answered -> SyncProblem.BROKEN_OFF
                else -> SyncProblem.NO_ANSWER
            }
        } finally {
            cancel.cancel()
        }
    }

    /** A failure of the storage, to tell it apart from a failure of the connection. */
    private class NotStored(cause: IOException) : IOException(cause)

    private fun save(body: InputStream, into: File) {
        val out = stored { into.outputStream() }
        out.use {
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val count = body.read(buffer)
                if (count < 0) break
                stored { out.write(buffer, 0, count) }
            }
        }
    }

    private fun <T> stored(write: () -> T): T = try {
        write()
    } catch (e: IOException) {
        throw NotStored(e)
    }

    /** The version is the time at which the tables were written, so it stays the same until the next download. */
    override suspend fun channelReference(folder: File): ChannelReference? = withContext(network) {
        folders.withLock {
            // The app may have been stopped between the two renames of an exchange.
            if (!folder.exists()) File("${folder.path}.old").renameTo(folder)
            val version = File(folder, "db_channels.csv").lastModified() / 1000
            if (version == 0L) return@withLock null
            try {
                reader.read(folder, version)
            } catch (e: IOException) {
                log.info("The channel reference cannot be read")
                null
            }
        }
    }

    /** The lines of guide-sources.json without faulty ones, those that are off and those that name a wrong line. */
    override suspend fun guideSources(): List<GuideSource> = withContext(network) {
        val text = sources().bufferedReader().use { it.readText() }
        val entries = Json.parseToJsonElement(text).jsonObject.getValue("sources").jsonArray
        val lines = entries.mapNotNull {
            try {
                Json.decodeFromJsonElement(GuideSource.serializer(), it)
            } catch (e: SerializationException) {
                log.info("A faulty line of the guide sources is ignored")
                null
            } catch (e: IllegalArgumentException) {
                log.info("A faulty line of the guide sources is ignored")
                null
            }
        }
        val byId = lines.associateBy { it.id }
        lines.filter { line ->
            val clock = line.clockReference?.let { byId[it] }
            line.enabled && (line.reserveFor == null || line.reserveFor in byId) &&
                (line.clockReference == null || clock != null && clock.enabled && clock.priority <= line.priority)
        }
    }
}
