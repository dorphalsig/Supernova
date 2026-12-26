package app.suprnova.core.storage

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteDatabaseCorruptException
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.SQLiteStatement
import java.io.File
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("storage")

/**
 * Deletes a damaged database, so that it is created again and the setup starts.
 *
 * The first opening of a run reads the schema, which finds a file that is no database. Damage that a later statement meets
 * cannot be repaired while the database is in use: the error is thrown, a mark is left beside the file, and the next run
 * deletes the file. A full check of the file at each start would find it sooner, but takes too long for a large database.
 */
class DamageCheckingDriver(private val driver: SQLiteDriver) : SQLiteDriver by driver {
    private var checked = false

    override fun open(fileName: String): SQLiteConnection {
        check(fileName)
        return Watched(driver.open(fileName), mark(fileName))
    }

    // Only before the first connection: later ones would delete the file under the connections that are open.
    @Synchronized
    private fun check(fileName: String) {
        if (checked) return
        if (mark(fileName).exists() || isUnreadable(fileName)) {
            log.info("The database is damaged and is created again")
            SQLiteDatabase.deleteDatabase(File(fileName))
            mark(fileName).delete()
        }
        checked = true
    }

    private fun isUnreadable(fileName: String): Boolean =
        try {
            driver.open(fileName).use { connection -> connection.prepare("SELECT count(*) FROM sqlite_master").use { it.step() } }
            false
        } catch (e: SQLiteException) {
            if (!e.isDamage()) throw e
            true
        }

    private fun mark(fileName: String) = File("$fileName.damaged")

    private class Watched(private val connection: SQLiteConnection, private val mark: File) : SQLiteConnection by connection {
        override fun prepare(sql: String): SQLiteStatement {
            val statement = watch { connection.prepare(sql) }
            return object : SQLiteStatement by statement {
                override fun step(): Boolean = watch { statement.step() }
            }
        }

        private fun <T> watch(block: () -> T): T =
            try {
                block()
            } catch (e: SQLiteException) {
                if (e.isDamage()) mark.createNewFile()
                throw e
            }
    }
}

// SQLITE_CORRUPT is 11 and SQLITE_NOTADB 26; the higher bytes of a code only say more about the case. Android's driver has a
// class for the first one, the bundled driver only has the number in its message.
private fun SQLiteException.isDamage(): Boolean {
    if (this is SQLiteDatabaseCorruptException) return true
    val code = message?.removePrefix("Error code: ")?.takeWhile { it.isDigit() }?.toIntOrNull() ?: return false
    return code and 0xff == 11 || code and 0xff == 26
}
