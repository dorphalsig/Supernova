package app.suprnova.core.storage

import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Written
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.withContext

interface Settings {
    fun flag(name: SettingName): StateFlow<Boolean>
    suspend fun set(name: SettingName, value: String): Written<Unit>
    suspend fun get(name: SettingName): String?
}

/**
 * The settings in the table `setting`, each under its name in lowercase. A setting that was never written has the default of
 * the build spec.
 *
 * [flag] returns at once, so its first value is the default until the database is read. [get] reads before it answers.
 *
 * @param scope keeps the flags up to date
 * @param display the thread for the user's own changes, which do not wait for the sync
 * @param testBuild true in a test build, where the debug log is on by default
 */
class RealSettings(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val scope: CoroutineScope,
    private val display: CoroutineDispatcher,
    private val testBuild: () -> Boolean,
) : Settings {
    private val dao = database.settingsDao()
    private val flags = ConcurrentHashMap<SettingName, StateFlow<Boolean>>()

    override fun flag(name: SettingName): StateFlow<Boolean> = flags.computeIfAbsent(name) {
        val default = default(name)
        dao.watch(name.key).map { (it ?: default) == ON }.stateIn(scope, SharingStarted.Eagerly, default == ON)
    }

    override suspend fun set(name: SettingName, value: String): Written<Unit> = withContext(display) {
        database.write(cleanup) { dao.put(SettingRow(name.key, value)) }
    }

    override suspend fun get(name: SettingName): String? = dao.value(name.key) ?: default(name)

    // The vault reads `setup_finished` under this name.
    private val SettingName.key get() = name.lowercase()

    private fun default(name: SettingName): String? = when (name) {
        SettingName.PUBLIC_GUIDES, SettingName.CHANNEL_REFERENCE, SettingName.PROVIDER_PICTURES -> ON
        SettingName.DEBUG_LOG -> if (testBuild()) ON else OFF
        SettingName.SETUP_FINISHED, SettingName.PRIVACY_NOTICE_SEEN, SettingName.LOW_MEMORY_NOTICE_SEEN,
        SettingName.PICTURE_NOTICE_SEEN, SettingName.ONLY_WITH_GUIDE, SettingName.PIN_FAILURES,
        -> OFF
        SettingName.ACCOUNT_IN_USE, SettingName.PROFILE_IN_USE, SettingName.PIN_WAIT_STARTED, SettingName.PIN_WAIT_BOOT -> null
    }

    private companion object {
        const val ON = "1"
        const val OFF = "0"
    }
}
