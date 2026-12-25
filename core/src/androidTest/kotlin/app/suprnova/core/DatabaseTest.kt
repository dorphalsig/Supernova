package app.suprnova.core

import android.content.Context
import androidx.room3.Dao
import androidx.room3.Database
import androidx.room3.Entity
import androidx.room3.Fts5
import androidx.room3.Insert
import androidx.room3.PrimaryKey
import androidx.room3.Query
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.cash.turbine.test
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@Fts5
@Entity(tableName = "word")
data class Word(val text: String)

@Entity(tableName = "note")
data class Note(@PrimaryKey val id: Long)

@Dao
interface WordDao {
    @Insert
    suspend fun add(word: Word)

    @Query("SELECT text FROM word WHERE word MATCH :query")
    fun find(query: String): Flow<List<String>>
}

@Database(entities = [Word::class, Note::class], version = 1, exportSchema = false)
abstract class ProbeDatabase : RoomDatabase() {
    abstract fun words(): WordDao
}

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Test
    fun fts5TableAndFlow() = runBlocking {
        context.deleteDatabase("probe.db")
        val database = Room.databaseBuilder<ProbeDatabase>(context, context.getDatabasePath("probe.db").absolutePath)
            .setDriver(BundledSQLiteDriver())
            .build()
        database.words().find("new*").test {
            assertEquals(emptyList<String>(), awaitItem())
            database.words().add(Word("evening news"))
            assertEquals(listOf("evening news"), awaitItem())
        }
        database.close()
    }

    // Only creates the helper. The first migration test needs exported schemas.
    @Test
    fun roomTestingIsThere() {
        MigrationTestHelper(
            InstrumentationRegistry.getInstrumentation(), context.getDatabasePath("migration.db"),
            BundledSQLiteDriver(), ProbeDatabase::class,
        )
        Unit
    }
}
