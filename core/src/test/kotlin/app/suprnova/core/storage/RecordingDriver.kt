package app.suprnova.core.storage

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteStatement
import androidx.sqlite.driver.AndroidSQLiteDriver

/** Android's driver, which also notes every statement that is prepared. So a test can ask SQLite how it runs them. */
class RecordingDriver(private val driver: SQLiteDriver = AndroidSQLiteDriver()) : SQLiteDriver by driver {
    val statements: MutableSet<String> = java.util.Collections.synchronizedSet(linkedSetOf())

    override fun open(fileName: String): SQLiteConnection {
        val connection = driver.open(fileName)
        return object : SQLiteConnection by connection {
            override fun prepare(sql: String): SQLiteStatement {
                statements += sql
                return connection.prepare(sql)
            }
        }
    }
}
