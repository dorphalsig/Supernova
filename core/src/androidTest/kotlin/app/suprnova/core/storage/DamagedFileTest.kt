package app.suprnova.core.storage

import android.content.Context
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app's own SQLite report a file that is no database in the way that the check knows? */
@RunWith(AndroidJUnit4::class)
class DamagedFileTest {
    @Test
    fun aFileThatIsNoDatabaseIsReplacedByANewOne() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = context.getDatabasePath(AppDatabase.NAME)
        file.parentFile!!.mkdirs()
        file.writeText("this is no database. ".repeat(500))
        val database = AppDatabase.open(context, DamageCheckingDriver(BundledSQLiteDriver()))
        assertNull(database.settingsDao().value("setup_finished"))
        database.close()
        context.deleteDatabase(AppDatabase.NAME)
        Unit
    }
}
