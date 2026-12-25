package app.suprnova.core.storage

import android.content.Context
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.log.LogOutput
import app.suprnova.core.log.RealLogFile
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

/** Does a damaged database give a new one instead of stopping the app? */
@RunWith(AndroidJUnit4::class)
class DamageTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()
    private val file = context.getDatabasePath(AppDatabase.NAME)

    @get:Rule
    val temp = TemporaryFolder()

    /** The lines of the app's log that [block] writes. */
    private fun logOf(block: () -> Unit): List<String> {
        val folder = temp.newFolder()
        LogOutput.detach()
        LogOutput.attach(RealLogFile(folder, temp.newFolder(), context.filesDir, true, 100_000), debugOn = true)
        try {
            block()
        } finally {
            LogOutput.detach()
        }
        return folder.listFiles().orEmpty().flatMap { it.readLines() }
    }

    private fun List<String>.deletions() = filter { "The database is damaged" in it }

    /**
     * Android's driver, with the errors of the bundled one: it says "not a database" for a file that starts with [JUNK], and
     * throws [failure] at the statement that reads [brokenTable].
     */
    private class BundledErrors(private val failure: String = "", private val brokenTable: String? = null) : SQLiteDriver {
        private val real = AndroidSQLiteDriver()

        override fun open(fileName: String): SQLiteConnection {
            val junk = File(fileName).run { exists() && readBytes().decodeToString().startsWith(JUNK) }
            val connection = if (junk) null else real.open(fileName)
            return object : SQLiteConnection {
                override fun prepare(sql: String): SQLiteStatement {
                    if (connection == null) throw SQLiteException("Error code: 26, message: file is not a database")
                    if (brokenTable != null && sql.contains("FROM $brokenTable")) throw SQLiteException(failure)
                    return connection.prepare(sql)
                }

                override fun inTransaction() = connection?.inTransaction() ?: false
                override fun close() { connection?.close() }
            }
        }
    }

    private fun open(driver: SQLiteDriver) = AppDatabase.open(context, DamageCheckingDriver(driver))

    private suspend fun AppDatabase.setUp() = settingsDao().put(SettingRow("setup_finished", "1"))

    private suspend fun AppDatabase.setupFinished() = settingsDao().value("setup_finished")

    @Test
    fun aFileThatIsNoDatabaseIsReplacedByANewOneWithOneInfoLine() {
        file.parentFile!!.mkdirs()
        file.writeText(JUNK.repeat(500))
        val log = logOf {
            runBlocking(Dispatchers.Default) {
                val database = open(BundledErrors())
                assertNull(database.setupFinished())
                database.setUp()
                assertEquals("1", database.setupFinished())
                database.close()
            }
        }
        val line = log.deletions().single()
        assertTrue(line, " INFO storage " in line)
    }

    @Test
    fun aSoundDatabaseIsKept() = runBlocking {
        open(BundledErrors()).run { setUp(); close() }
        open(BundledErrors()).run {
            assertEquals("1", setupFinished())
            close()
        }
    }

    @Test
    fun damageThatAStatementMeetsIsThrownAndRepairedAtTheNextStart() = runBlocking {
        open(BundledErrors()).run { setUp(); close() }
        // 267 is SQLITE_CORRUPT_VTAB, one of the longer codes of damage.
        val damaged = open(BundledErrors("Error code: 267, message: database disk image is malformed", "job"))
        assertThrows(SQLiteException::class.java) { runBlocking { damaged.jobDao().job(1, 1, "") } }
        assertEquals("The file stays while the database is in use", "1", damaged.setupFinished())
        damaged.close()
        open(BundledErrors()).run {
            assertNull(setupFinished())
            setUp()
            close()
        }
        // The mark is gone, so the new database stays.
        open(BundledErrors()).run {
            assertEquals("1", setupFinished())
            close()
        }
    }

    @Test
    fun anotherErrorDeletesNothing() = runBlocking {
        open(BundledErrors()).run { setUp(); close() }
        val failing = open(BundledErrors("Error code: 5, message: database is locked", "job"))
        assertThrows(SQLiteException::class.java) { runBlocking { failing.jobDao().job(1, 1, "") } }
        failing.close()
        val locked = open(BundledErrors("Error code: 5, message: database is locked", "sqlite_master"))
        assertThrows(Exception::class.java) { runBlocking { locked.setupFinished() } }
        locked.close()
        open(BundledErrors()).run {
            assertEquals("1", setupFinished())
            close()
        }
    }

    private companion object {
        const val JUNK = "this is no database. "
    }
}
