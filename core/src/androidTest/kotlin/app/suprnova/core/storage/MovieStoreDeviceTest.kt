package app.suprnova.core.storage

import android.content.Context
import androidx.room3.useWriterConnection
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

private const val COUNT = 5_000

/** The same question as `MovieStoreTest`, with the bundled SQLite of the app: every movie once, newest first. */
@RunWith(AndroidJUnit4::class)
class MovieStoreDeviceTest {
    @Test
    fun everyMovieComesOnceAndNewestFirst() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(AppDatabase.NAME)
        val database = AppDatabase.open(context)
        try {
            database.useWriterConnection { connection ->
                MovieCatalog.statements(COUNT).forEach { sql -> connection.usePrepared(sql) { it.step() } }
            }
            val store = RealMovieStore(database, RealMovieTitles(), Dispatchers.Default)
            val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
            val read = mutableListOf<Long>()
            var after: MovieKey? = null
            do {
                val rows = store.newest(filter, AccountId(1), null, after, 60)
                read += rows.movies.map { it.movie.value }
                after = rows.next
            } while (after != null)
            val expected = (1L..COUNT).filter { it % MovieCatalog.ADULT_EVERY != 0L }
                .sortedWith(compareByDescending<Long> { MovieCatalog.addedOf(it) }.thenByDescending { it })
            assertEquals(expected, read)
        } finally {
            database.close()
            context.deleteDatabase(AppDatabase.NAME)
        }
    }
}
