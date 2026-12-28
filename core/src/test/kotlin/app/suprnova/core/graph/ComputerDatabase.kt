package app.suprnova.core.graph

import android.content.Context
import android.os.Looper
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.sqlite.driver.AndroidSQLiteDriver
import androidx.test.core.app.ApplicationProvider
import app.suprnova.core.storage.AppDatabase
import kotlinx.coroutines.Job
import org.robolectric.Shadows.shadowOf

/**
 * Gives [this] graph a database that opens on a computer. The bundled driver of the app has no library there, and the real
 * objects that read the database would fail in the background, which fails a later test. Call it before the first use.
 */
internal fun CoreGraph.useComputerDatabase() {
    val database = AppDatabase.open(ApplicationProvider.getApplicationContext<Context>(), AndroidSQLiteDriver())
    CoreGraph::class.java.getDeclaredField("database\$delegate").apply { isAccessible = true }.set(this, lazyOf(database))
}

/**
 * Ends the background work of [this] graph and of its view models [models], so that none of it runs into the next test.
 * Give it every view model that the test made: their work is not part of the graph's. It waits for the end of the work,
 * because a cancelled read that still runs can fail, and the next `runTest` reports that.
 */
internal fun CoreGraph.stopWork(models: List<ViewModel> = emptyList()) {
    val jobs = (models.map { it.viewModelScope } + scope).map { it.coroutineContext[Job]!! }
    jobs.forEach { it.cancel() }
    // The coroutines end on the main thread, which is this one, so the thread must run them and not wait for them.
    val end = System.nanoTime() + 10_000_000_000
    while (!jobs.all { it.isCompleted }) {
        check(System.nanoTime() < end) { "The work of the graph or of a view model did not end" }
        shadowOf(Looper.getMainLooper()).idle()
    }
}
