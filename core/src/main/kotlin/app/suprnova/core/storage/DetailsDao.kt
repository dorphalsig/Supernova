package app.suprnova.core.storage

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query

/** The queries of [DetailsStore]. */
@Dao
interface DetailsDao {
    @Query("SELECT * FROM movie_details WHERE listing_id = :listing")
    suspend fun details(listing: Long): MovieDetailsRow?

    @Query("SELECT EXISTS(SELECT 1 FROM listing WHERE id = :listing)")
    suspend fun exists(listing: Long): Boolean

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(row: MovieDetailsRow)
}
