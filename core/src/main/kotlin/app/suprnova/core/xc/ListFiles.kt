package app.suprnova.core.xc

import java.io.Closeable
import java.io.File
import java.io.IOException
import java.io.InterruptedIOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.Deflater
import okio.Buffer
import okio.GzipSink
import okio.GzipSource
import okio.Source
import okio.Timeout
import okio.buffer
import okio.sink
import org.slf4j.LoggerFactory

/**
 * The files for lists on their way from the provider to the storage. They are packed, and each one is deleted when its
 * [ListFile] closes.
 */
class ListFiles(private val folder: File) {
    private val inUse = ConcurrentHashMap.newKeySet<String>()

    /** @throws ListFileFullException if the file can't be written */
    internal fun create(): ListFile {
        val file = try {
            folder.mkdirs()
            File.createTempFile("list", ".gz", folder)
        } catch (e: IOException) {
            throw ListFileFullException(e)
        }
        inUse += file.name
        return ListFile(file) {
            file.delete()
            inUse -= file.name
        }
    }

    /** Deletes what a process left behind that ended in the middle of a load. */
    fun deleteLeftovers() {
        val left = folder.listFiles().orEmpty().filter { it.name !in inUse }
        left.forEach { it.delete() }
        if (left.isNotEmpty()) LoggerFactory.getLogger("xc").info("Deleted {} files of an interrupted load", left.size)
    }
}

/** The file of a list could not be written. This is no fault of the provider. */
internal class ListFileFullException(cause: IOException) : RuntimeException(cause)

/**
 * One list that is written and read at the same time. The reader waits for the writer, so the entries can be stored while
 * the rest is on its way. Only one thread writes and only one reads.
 */
internal class ListFile(private val file: File, private val delete: () -> Unit) : Closeable {
    private val lock = Object()
    private val target = file.sink()
    private val packed = GzipSink(countingSink()).apply { deflater.setLevel(Deflater.BEST_SPEED) }

    /** Bytes in the file that the reader may read. */
    private var ready = 0L
    private var ended = false
    private var closed = false

    val isClosed: Boolean get() = synchronized(lock) { closed }

    /** Bytes of the list, not packed, that were written and that were read. */
    private var written = 0L
    private var read = 0L

    /** Adds the next piece and gives it to the reader. */
    fun write(piece: Buffer) = writing {
        val size = piece.size
        packed.write(piece, size)
        packed.flush()
        synchronized(lock) {
            written += size
            lock.notifyAll()
        }
    }

    /** The list is complete. Without this call the reader waits until [close]. */
    fun end() = writing {
        packed.close()
        synchronized(lock) {
            ended = true
            lock.notifyAll()
        }
    }

    /** Waits as long as [must] is true and the reader is more than [most] bytes behind. */
    fun awaitReader(most: Long, must: () -> Boolean) = synchronized(lock) {
        while (!closed && written - read > most && must()) pause(LOOK_AGAIN_MILLIS)
    }

    /** The list from its beginning. It ends with [end]; after [close] reading fails. */
    fun source(): Source = object : Source {
        private val unpacked = GzipSource(Growing())
        override fun read(sink: Buffer, byteCount: Long): Long = unpacked.read(sink, byteCount).also {
            if (it > 0) synchronized(lock) {
                read += it
                lock.notifyAll()
            }
        }
        override fun timeout(): Timeout = Timeout.NONE
        override fun close() = unpacked.close()
    }

    /** Wakes both sides and deletes the file. */
    override fun close() {
        synchronized(lock) {
            if (closed) return
            closed = true
            lock.notifyAll()
        }
        runCatching { target.close() }
        delete()
    }

    private fun writing(work: () -> Unit) = try {
        work()
    } catch (e: IOException) {
        // After the close nobody needs the file any more.
        if (synchronized(lock) { closed }) throw e else throw ListFileFullException(e)
    }

    private fun countingSink() = object : okio.ForwardingSink(target) {
        override fun write(source: Buffer, byteCount: Long) {
            super.write(source, byteCount)
            synchronized(lock) { ready += byteCount }
        }
    }.buffer()

    /** Called with [lock] held. */
    private fun pause(millis: Long) = try {
        lock.wait(millis)
    } catch (e: InterruptedException) {
        Thread.currentThread().interrupt()
        throw InterruptedIOException("Interrupted while waiting for the list")
    }

    /** The packed bytes. At the end of the file it waits for more. */
    private inner class Growing : Source {
        private val input = RandomAccessFile(file, "r")
        private var place = 0L
        private val part = ByteArray(PART)

        override fun read(sink: Buffer, byteCount: Long): Long {
            val length = synchronized(lock) {
                while (!closed && !ended && place == ready) pause(0)
                if (closed) throw IOException("The file of the list is closed")
                if (place == ready) return -1
                minOf(byteCount, ready - place, PART.toLong()).toInt()
            }
            input.readFully(part, 0, length)
            sink.write(part, 0, length)
            place += length
            return length.toLong()
        }
        override fun timeout(): Timeout = Timeout.NONE
        override fun close() = input.close()
    }

    private companion object {
        const val PART = 8 * 1024
        const val LOOK_AGAIN_MILLIS = 500L
    }
}

/** Counts the elements of a JSON list that comes in pieces, without reading what they say. */
internal class ElementCounter {
    var count = 0
        private set
    private var depth = 0
    private var inText = false
    private var escaped = false

    /** Whether the list was closed. An answer that breaks off is not. */
    var isComplete = false
        private set

    fun add(piece: ByteArray, size: Int) {
        for (index in 0 until size) {
            val character = piece[index].toInt().toChar()
            when {
                escaped -> escaped = false
                inText -> if (character == '\\') escaped = true else if (character == '"') inText = false
                character == '"' -> inText = true
                character == '{' || character == '[' -> if (++depth == 2) count++
                character == '}' || character == ']' -> if (--depth == 0) isComplete = true
            }
        }
    }
}
