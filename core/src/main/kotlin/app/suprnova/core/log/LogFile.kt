package app.suprnova.core.log

import java.io.OutputStream

// log
interface LogFile {
    fun setDebug(on: Boolean)                                               // from the setting debug_log. Called by AppViewModel and SyncWorker at the start, and by the settings
    suspend fun prepare(): Boolean                                          // copies the log into one file in the cache. false: the storage is full
    suspend fun writeTo(target: OutputStream): Boolean                      // the prepared file
    suspend fun writeToSharedStorage(): String?                             // the prepared file. Returns the path
}
