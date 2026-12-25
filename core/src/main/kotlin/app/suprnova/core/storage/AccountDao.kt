package app.suprnova.core.storage

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update

/** The queries of [AccountStore]. */
@Dao
interface AccountDao {
    @Insert
    suspend fun insert(account: AccountRow): Long

    @Query("SELECT * FROM account WHERE id = :id")
    suspend fun account(id: Long): AccountRow?

    @Update
    suspend fun update(account: AccountRow)

    @Query("SELECT id FROM account")
    suspend fun accountIds(): List<Long>

    @Query("SELECT value FROM setting WHERE name = :name")
    suspend fun setting(name: String): String?

    // Servers.

    @Query("SELECT * FROM server WHERE account_id = :account ORDER BY position")
    suspend fun servers(account: Long): List<ServerRow>

    @Insert
    suspend fun insertServers(servers: List<ServerRow>)

    @Query("DELETE FROM server WHERE account_id = :account")
    suspend fun deleteServers(account: Long)

    @Query("UPDATE server SET last_worked = (position = :position) WHERE account_id = :account")
    suspend fun markWorked(account: Long, position: Int)

    // Removing an account. The first four delete at most `limit` rows and say how many, because these tables get large.

    @Query(
        """DELETE FROM program WHERE id IN (SELECT p.id FROM guide_file f JOIN guide_channel c ON c.guide_file_id = f.id
           JOIN program p ON p.guide_channel_id = c.id WHERE f.account_id = :account LIMIT :limit)""",
    )
    suspend fun deletePrograms(account: Long, limit: Int): Int

    @Query(
        """DELETE FROM guide_channel WHERE id IN (SELECT c.id FROM guide_file f JOIN guide_channel c ON c.guide_file_id = f.id
           WHERE f.account_id = :account LIMIT :limit)""",
    )
    suspend fun deleteGuideChannels(account: Long, limit: Int): Int

    @Query("DELETE FROM listing WHERE id IN (SELECT id FROM listing WHERE account_id = :account LIMIT :limit)")
    suspend fun deleteListings(account: Long, limit: Int): Int

    @Query("DELETE FROM title WHERE id IN (SELECT id FROM title WHERE account_id = :account LIMIT :limit)")
    suspend fun deleteTitles(account: Long, limit: Int): Int

    /** Every other table of the account follows through its foreign key. */
    @Query("DELETE FROM account WHERE id = :account")
    suspend fun delete(account: Long)

    @Query("DELETE FROM job WHERE account_id = :account")
    suspend fun deleteJobs(account: Long)

    @Query("DELETE FROM id_range WHERE account_id = :account")
    suspend fun deleteIdRanges(account: Long)

    @Query("DELETE FROM host WHERE account_id = :account")
    suspend fun deleteHosts(account: Long)
}
