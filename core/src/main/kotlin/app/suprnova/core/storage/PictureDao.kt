package app.suprnova.core.storage

import androidx.room3.Dao
import androidx.room3.Query
import androidx.room3.Upsert

/** The queries of [PictureStore]. */
@Dao
interface PictureDao {
    @Query("SELECT * FROM picture WHERE address = :address")
    suspend fun picture(address: String): PictureRow?

    @Upsert
    suspend fun put(row: PictureRow)
}
