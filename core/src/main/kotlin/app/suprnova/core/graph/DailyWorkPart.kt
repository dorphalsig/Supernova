package app.suprnova.core.graph

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.suprnova.core.sync.DailyWork

/** The first version does nothing, because the app starts it before the daily refresh is written. */
internal fun dailyWorkPart(graph: CoreGraph): DailyWork = object : DailyWork {
    override val factory = object : WorkerFactory() {
        override fun createWorker(appContext: Context, workerClassName: String, workerParameters: WorkerParameters): ListenableWorker? = null
    }

    override fun schedule() = Unit
}
