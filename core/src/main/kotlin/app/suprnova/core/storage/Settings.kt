package app.suprnova.core.storage

import app.suprnova.core.common.SettingName
import app.suprnova.core.common.Written
import kotlinx.coroutines.flow.StateFlow

interface Settings {
    fun flag(name: SettingName): StateFlow<Boolean>
    suspend fun set(name: SettingName, value: String): Written<Unit>
    suspend fun get(name: SettingName): String?
}
