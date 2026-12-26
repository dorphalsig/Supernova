package app.suprnova.core.storage

import android.content.Context
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app start when the installed build left a database with an older schema? */
@RunWith(AndroidJUnit4::class)
class DatabaseReplaceTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun aDatabaseOfAnOlderVersionIsReplacedByAnEmptyOne() = runBlocking {
        // Version 1, with a table that no longer fits and holds a row.
        val file = context.getDatabasePath(AppDatabase.NAME)
        file.parentFile!!.mkdirs()
        AndroidSQLiteDriver().open(file.absolutePath).use {
            it.execSQL("CREATE TABLE account (id INTEGER PRIMARY KEY, old TEXT)")
            it.execSQL("INSERT INTO account (id, old) VALUES (1, 'x')")
            it.execSQL("PRAGMA user_version = 1")
        }
        val database = AppDatabase.open(context, AndroidSQLiteDriver())
        assertEquals(emptyList<Long>(), database.accountDao().accountIds())
        database.close()
    }
}
