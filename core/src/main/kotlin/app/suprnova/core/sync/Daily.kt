package app.suprnova.core.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import app.suprnova.core.log.LogFile
import app.suprnova.core.storage.Settings

class SyncWorker(context: Context, parameters: WorkerParameters, private val queue: SyncQueue, private val settings: Settings, private val log: LogFile) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result =
        TODO("LogFile.setDebug with the stored setting, then SyncQueue.round")
}

interface DailyWork {                                                      // the only access of the app to WorkManager
    val factory: WorkerFactory                                             // creates SyncWorker with SyncQueue, Settings and LogFile
    fun schedule()                                                         // registers the periodic work. A second call changes nothing
}
