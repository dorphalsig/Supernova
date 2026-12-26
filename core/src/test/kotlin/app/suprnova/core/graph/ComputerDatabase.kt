package app.suprnova.core.graph

import android.content.Context
import android.os.Looper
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

/** Ends the background work of [this] graph, so that none of it runs into the next test. */
internal fun CoreGraph.stopWork() {
    val job = scope.coroutineContext[Job]!!
    job.cancel()
    // Its coroutines end on the main thread, which is this one, so the thread must run them and not wait for them.
    val end = System.nanoTime() + 10_000_000_000
    while (!job.isCompleted) {
        check(System.nanoTime() < end) { "The work of the graph did not end" }
        shadowOf(Looper.getMainLooper()).idle()
    }
}
