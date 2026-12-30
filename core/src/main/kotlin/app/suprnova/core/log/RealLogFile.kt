package app.suprnova.core.log

import android.util.Log
import app.suprnova.core.common.Tunables
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory
import org.slf4j.event.Level

private const val LOGCAT_TAG = "Suprnova"

/**
 * The log in [Tunables.LOG_FILES] files: the current one and the older one, which the next full file replaces.
 *
 * @param folder of the two files
 * @param cache of the prepared copy
 * @param shared the app's folder on the shared storage, null if the device has none
 * @param testBuild always logs debug, and also writes every line to logcat
 * @param header what the saved copy begins with: the app and the device
 */
internal class RealLogFile(
    folder: File,
    cache: File,
    private val shared: File?,
    private val testBuild: Boolean,
    private val sizeLimit: Long = Tunables.LOG_FILE_SIZE,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val header: () -> String = { "" },
) : LogFile {
    private val current = File(folder, "log.txt")
    private val older = File(folder, "log-old.txt")
    private val prepared = File(cache, "log-prepared.txt")
    private var stream: FileOutputStream? = null
    private var size = 0L

    init {
        LogOutput.attach(this, debugOn = testBuild)
    }

    override fun setDebug(on: Boolean) {
        LogOutput.debug = on || testBuild
        LoggerFactory.getLogger("log").info("Debug messages are written: {}", on || testBuild)
    }

    /** Never throws: a full storage loses the line, not the app. */
    @Synchronized fun write(level: Level, line: String) {
        if (testBuild) Log.println(priority(level), LOGCAT_TAG, line)
        val bytes = (line + "\n").toByteArray()
        try {
            if (stream == null) open()
            if (size > 0 && size + bytes.size > sizeLimit) {
                close()
                older.delete()
                current.renameTo(older)
                open()
            }
            stream?.write(bytes)
            size += bytes.size
        } catch (_: IOException) {
            close()
        }
    }

    private fun open() {
        current.parentFile?.mkdirs()
        stream = FileOutputStream(current, true)
        size = current.length()
    }

    /** Closes the current file. The next line opens it again. */
    @Synchronized fun close() {
        try {
            stream?.close()
        } catch (_: IOException) {
            // Nothing is buffered, so nothing is lost.
        }
        stream = null
    }

    override suspend fun prepare(): Boolean = withContext(io) { copyToCache() }

    @Synchronized private fun copyToCache(): Boolean = try {
        prepared.parentFile?.mkdirs()
        prepared.outputStream().use { target ->
            target.write(header().toByteArray())
            listOf(older, current).filter { it.exists() }.forEach { file -> file.inputStream().use { it.copyTo(target) } }
        }
        true
    } catch (_: IOException) {
        prepared.delete()
        false
    }

    override suspend fun writeTo(target: OutputStream): Boolean = withContext(io) {
        try {
            prepared.inputStream().use { it.copyTo(target) }
            target.flush()
            true
        } catch (_: IOException) {
            false
        }
    }

    override suspend fun writeToSharedStorage(): String? = withContext(io) {
        val target = shared?.let { File(it, "suprnova-log.txt") } ?: return@withContext null
        try {
            prepared.copyTo(target, overwrite = true)
            target.path
        } catch (_: IOException) {
            null
        }
    }

    private fun priority(level: Level) = when (level) {
        Level.ERROR -> Log.ERROR
        Level.WARN -> Log.WARN
        Level.INFO -> Log.INFO
        else -> Log.DEBUG
    }
}
