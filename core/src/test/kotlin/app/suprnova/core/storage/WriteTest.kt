package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useReaderConnection
import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Written
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith

/** Does a write tell the user truthfully whether it was stored, also when the storage is full? */
@RunWith(AndroidJUnit4::class)
class WriteTest {
    private val database = AppDatabase.open(ApplicationProvider.getApplicationContext<Context>(), AndroidSQLiteDriver())

    @After
    fun close() = database.close()

    private class CountingCleanup(private val free: suspend () -> Unit = {}) : Cleanup {
        var calls = 0
        override suspend fun weekly(): Written<Unit> = Written.Ok(Unit)
        override suspend fun freeSpace(): Boolean {
            calls++
            free()
            return true
        }
    }

    private suspend fun execute(sql: String) = database.useWriterConnection { connection -> connection.usePrepared(sql) { it.step() } }

    private suspend fun storedTexts(): Long = database.useReaderConnection { connection ->
        connection.usePrepared("SELECT count(*) FROM program_description") {
            it.step()
            it.getLong(0)
        }
    }

    // The file may grow by a few pages only. The limit belongs to a connection, so it is set inside a transaction, which
    // uses the connection that writes.
    private suspend fun limitFileSize() = database.withWriteTransaction {
        val pages = database.useWriterConnection { connection ->
            connection.usePrepared("PRAGMA page_count") {
                it.step()
                it.getLong(0)
            }
        }
        execute("PRAGMA max_page_count = ${pages + 5}")
    }

    private suspend fun addText(id: Int, length: Int) =
        execute("INSERT INTO program_description (id, text) VALUES ($id, hex(zeroblob($length)))")

    @Test
    fun aWriteThatFitsIsStored() = runBlocking {
        val cleanup = CountingCleanup()
        assertEquals(Written.Ok(7), database.write(cleanup) { addText(1, 10); 7 })
        assertEquals(1, storedTexts())
        assertEquals(0, cleanup.calls)
    }

    @Test
    fun aFullStorageIsFreedOnceAndThenReported() = runBlocking {
        limitFileSize()
        val cleanup = CountingCleanup()
        var tries = 0
        val result = database.write(cleanup) {
            tries++
            addText(1, 10)
            addText(2, 500_000)
        }
        assertEquals(Written.StorageFull, result)
        assertEquals(1, cleanup.calls)
        assertEquals(2, tries)
        assertEquals("Nothing of the failed write stays", 0, storedTexts())
        // The database still takes a write that fits.
        assertEquals(Written.Ok(Unit), database.write(cleanup) { addText(3, 10); Unit })
    }

    @Test
    fun theSecondTryStoresWhenSpaceWasFreed() = runBlocking {
        limitFileSize()
        val cleanup = CountingCleanup { database.withWriteTransaction { execute("PRAGMA max_page_count = 1000000") } }
        assertEquals(Written.Ok(Unit), database.write(cleanup) { addText(1, 500_000); Unit })
        assertEquals(1, cleanup.calls)
        assertEquals(1, storedTexts())
    }

    @Test
    fun anotherErrorIsNotTakenForAFullStorage() {
        val cleanup = CountingCleanup()
        assertThrows(Exception::class.java) {
            runBlocking { database.write(cleanup) { addText(1, 10); addText(1, 10) } }
        }
        assertEquals(0, cleanup.calls)
    }
}
