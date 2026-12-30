package app.suprnova.core.storage

import android.content.Context
import android.database.sqlite.SQLiteFullException
import androidx.room3.AutoMigration
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.AutoMigrationSpec
import androidx.room3.withWriteTransaction
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.SQLiteDriver
import androidx.sqlite.SQLiteException
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.ListType
import app.suprnova.core.common.Written
import org.slf4j.LoggerFactory

/** The one database of the app. Every store has its own DAO. */
@Database(
    entities = [
        AccountRow::class, StateRow::class, ServerRow::class, ProfileRow::class, ProfileScopeRow::class, SettingRow::class,
        JobRow::class, ListStateRow::class, IdRangeRow::class, CategoryRow::class, TitleRow::class, ListingRow::class,
        ListingCategoryRow::class, LiveRow::class, GuideFileRow::class, GuideChannelRow::class, ProgramTitleRow::class,
        ProgramDescriptionRow::class, ProgramRow::class, SportProgramRow::class, GuideCandidateRow::class,
        ChannelGuideRow::class, SavedEntryRow::class, FavoriteRow::class, HistoryRow::class, HostRow::class,
        PictureRow::class, MovieDetailsRow::class,
    ],
    version = AppDatabase.VERSION,
    // Version 2 is on the owner's device, with login, PIN, favorites and history that must stay.
    autoMigrations = [AutoMigration(from = 2, to = 3, spec = AppDatabase.ToMovies::class)],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun accountDao(): AccountDao
    abstract fun catalogDao(): CatalogDao
    abstract fun titleDao(): TitleDao
    abstract fun guideDao(): GuideDao
    abstract fun guideChoiceDao(): GuideChoiceDao
    abstract fun liveDao(): LiveDao
    abstract fun programDao(): ProgramDao
    abstract fun userDao(): UserDao
    abstract fun settingsDao(): SettingsDao
    abstract fun jobDao(): JobDao
    abstract fun hostDao(): HostDao
    abstract fun pictureDao(): PictureDao
    abstract fun movieDao(): MovieDao
    abstract fun detailsDao(): DetailsDao
    abstract fun historyDao(): HistoryDao
    abstract fun cleanupDao(): CleanupDao

    /**
     * The one way to write: [block] runs in one transaction. If the storage is full, [cleanup] frees space and [block] runs a
     * second time, so it must give the same result when repeated. Every other error is thrown.
     */
    suspend fun <T> write(cleanup: Cleanup, block: suspend () -> T): Written<T> {
        attempt(block)?.let { return it }
        log.info("Storage full, freeing space")
        val freed = cleanup.freeSpace()
        log.debug("Trying the write again, space freed: {}", freed)
        return attempt(block) ?: Written.StorageFull.also { log.info("Write failed: the storage is still full") }
    }

    // null: the storage is full.
    private suspend fun <T> attempt(block: suspend () -> T): Written.Ok<T>? =
        try {
            Written.Ok(withWriteTransaction { block() })
        } catch (e: SQLiteException) {
            if (!e.isStorageFull()) throw e
            null
        }

    // Android's driver has a class for SQLITE_FULL, the bundled driver only has the number in its message.
    private fun SQLiteException.isStorageFull() = this is SQLiteFullException || message?.startsWith("Error code: 13,") == true

    /**
     * What the new tables don't say by themselves. Version 2 already stored movies, and an unchanged movie is not written
     * again, so its missing `added` and its adult categories are set here.
     */
    class ToMovies : AutoMigrationSpec {
        private val titles = RealMovieTitles()

        override suspend fun onPostMigrate(connection: SQLiteConnection) {
            connection.execSQL("UPDATE listing SET added = 0 WHERE type = ${ListType.MOVIE.number} AND added IS NULL")
            val adult = mutableListOf<Long>()
            connection.prepare("SELECT id, name FROM category WHERE type <> ${ListType.LIVE.number}").use { rows ->
                while (rows.step()) if (titles.isAdultCategory(rows.getText(1))) adult += rows.getLong(0)
            }
            adult.forEach { connection.execSQL("UPDATE category SET adult = 1 WHERE id = $it") }
        }
    }

    companion object {
        const val NAME = "suprnova.db"

        /** Every change of the schema raises it. */
        const val VERSION = 3
        private val log = LoggerFactory.getLogger("storage")

        /** [driver] is for tests on the computer, where the bundled SQLite of the app cannot load. */
        fun open(context: Context, driver: SQLiteDriver = BundledSQLiteDriver()): AppDatabase =
            Room.databaseBuilder<AppDatabase>(context, context.getDatabasePath(NAME).absolutePath)
                .setDriver(driver)
                // Only a database of a version without a migration is deleted and starts empty. From version 2 on every new
                // version needs a migration, because users would lose their favorites.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
