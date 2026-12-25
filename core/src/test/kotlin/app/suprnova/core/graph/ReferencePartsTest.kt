package app.suprnova.core.graph

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealNameIndexMaker
import app.suprnova.core.catalog.RealReferenceReader
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Does the graph give the real reference reader and name index maker, not stubs? */
@RunWith(AndroidJUnit4::class)
class ReferencePartsTest {
    private val graph = CoreGraph(ApplicationProvider.getApplicationContext<Context>(), emptySet())

    @Test
    fun graphGivesTheRealReferenceParts() {
        assertTrue(graph.referenceReader is RealReferenceReader)
        assertTrue(graph.nameIndexMaker is RealNameIndexMaker)
    }
}
