package app.suprnova.core.storage

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert
import kotlinx.coroutines.flow.Flow

/** The queries of [JobStore]. */
@Dao
interface JobDao {
    /** The jobs of [account] and those of no account. */
    @Query("SELECT * FROM job WHERE account_id IN (:account, 0) ORDER BY account_id, step, part")
    fun watch(account: Long): Flow<List<JobRow>>

    @Query("SELECT * FROM job WHERE account_id = :account AND step = :step AND part = :part")
    suspend fun job(account: Long, step: Int, part: String): JobRow?

    @Upsert
    suspend fun put(row: JobRow)
}
