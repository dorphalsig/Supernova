package app.suprnova.core.storage

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

/** The queries of [HostStore]. */
@Dao
interface HostDao {
    @Query("SELECT * FROM host WHERE account_id = :account ORDER BY first_seen, name, purpose")
    fun watch(account: Long): Flow<List<HostRow>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNew(row: HostRow)
}
