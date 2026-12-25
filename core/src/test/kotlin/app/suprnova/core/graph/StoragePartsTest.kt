package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.storage.AppDatabase
import app.suprnova.core.storage.RealCatalogStore
import app.suprnova.core.storage.RealTitleStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the app store its channels in the real database, and in one only? */
@RunWith(AndroidJUnit4::class)
class StoragePartsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Test
    fun theGraphGivesTheRealDatabaseOnce() {
        val database: AppDatabase = graph.database
        assertSame(database, graph.database)
        assertEquals(AppDatabase::class.java, database.javaClass.superclass)
    }

    @Test
    fun theGraphGivesTheRealTitleStore() = assertTrue(graph.titleStore is RealTitleStore)

    @Test
    fun theGraphGivesTheRealCatalogStore() = assertTrue(graph.catalogStore is RealCatalogStore)
}
