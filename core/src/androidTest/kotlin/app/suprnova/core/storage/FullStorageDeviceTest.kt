package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.Written
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app's own SQLite, which only runs on a device, report a full storage as such? */
@RunWith(AndroidJUnit4::class)
class FullStorageDeviceTest {
    @Test
    fun aFullStorageIsReported() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(AppDatabase.NAME)
        val database = AppDatabase.open(context)
        var freed = 0
        val cleanup = object : Cleanup {
            override suspend fun weekly(): Written<Unit> = Written.Ok(Unit)
            override suspend fun freeSpace(): Boolean = false.also { freed++ }
        }
        suspend fun execute(sql: String) = database.useWriterConnection { connection -> connection.usePrepared(sql) { it.step() } }
        // The limit is below what the database uses already, so it cannot grow at all.
        database.withWriteTransaction { execute("PRAGMA max_page_count = 1") }

        val result = database.write(cleanup) {
            execute("INSERT INTO program_description (id, text) VALUES (1, hex(zeroblob(500000)))")
        }

        assertEquals(Written.StorageFull, result)
        assertEquals(1, freed)
        database.close()
        context.deleteDatabase(AppDatabase.NAME)
        Unit
    }
}
