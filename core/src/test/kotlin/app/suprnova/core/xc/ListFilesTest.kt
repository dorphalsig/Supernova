package app.suprnova.core.xc

import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import kotlin.concurrent.thread
import okio.Buffer
import okio.IOException
import okio.buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.CompletableFuture

class ListFilesTest {
    @get:Rule val folder = TemporaryFolder()
    private val lists by lazy { File(folder.root, "lists") }
    private val files by lazy { ListFiles(lists) }

    @Test
    fun theReaderGetsWhatIsThereAndWaitsForTheRest() {
        files.create().use { file ->
            val source = file.source().buffer()
            file.write(Buffer().writeUtf8("first "))
            assertEquals("first ", source.readUtf8(6))
            val rest = CompletableFuture.supplyAsync { source.readUtf8() }
            assertThrows(TimeoutException::class.java) { rest.get(100, TimeUnit.MILLISECONDS) }
            file.write(Buffer().writeUtf8("second"))
            file.end()
            assertEquals("second", rest.get(5, TimeUnit.SECONDS))
        }
        assertEquals("the file is deleted", 0, lists.list()!!.size)
    }

    @Test
    fun closingWakesAReaderThatWaits() {
        val file = files.create()
        val read = CompletableFuture.supplyAsync { runCatching { file.source().buffer().readUtf8() }.exceptionOrNull() }
        Thread.sleep(50)
        file.close()
        assertTrue(read.get(5, TimeUnit.SECONDS) is IOException)
    }

    @Test
    fun theWriterStaysNearTheReaderOnlyWhileItMust() {
        files.create().use { file ->
            var must = true
            file.write(Buffer().write(ByteArray(1_000)))
            val writer = thread { file.awaitReader(100) { must } }
            writer.join(100)
            assertTrue("waits", writer.isAlive)
            must = false
            writer.join(5_000)
            assertFalse(writer.isAlive)
        }
    }

    @Test
    fun leftoversGoButNotTheFilesInUse() {
        lists.mkdirs()
        File(lists, "list1.gz").writeText("of an earlier process")
        files.create().use {
            files.deleteLeftovers()
            assertEquals(1, lists.list()!!.size)
            assertFalse(File(lists, "list1.gz").exists())
        }
    }

    @Test
    fun onlyTheEntriesOfTheListAreCounted() {
        val counter = ElementCounter()
        val list = """[{"a":[1,{"b":2}],"name":"no } \" { end"},{},{"c":"ü"}"""
        // In single bytes, so that every place is once the border of two pieces.
        list.toByteArray().forEach { counter.add(byteArrayOf(it), 1) }
        assertEquals(3, counter.count)
        assertFalse("it broke off", counter.isComplete)
        counter.add("]".toByteArray(), 1)
        assertTrue(counter.isComplete)
    }
}
