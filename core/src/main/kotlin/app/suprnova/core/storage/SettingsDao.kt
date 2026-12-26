package app.suprnova.core.storage

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** The queries of [Settings]. */
@Dao
interface SettingsDao {
    @Query("SELECT value FROM setting WHERE name = :name")
    suspend fun value(name: String): String?

    @Query("SELECT value FROM setting WHERE name = :name")
    fun watch(name: String): Flow<String?>

    @Upsert
    suspend fun put(row: SettingRow)
}
