package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query

private const val COLUMNS = "l.id, l.account_id, l.raw_name, l.picture, l.added, l.year, l.genre, l.rating"

/** A movie is visible if the provider did not mark it and none of its categories is for adults. */
private const val VISIBLE = """(:adult OR l.provider_adult = 0 AND NOT EXISTS (SELECT 1 FROM listing_category k
    JOIN category y ON y.id = k.category_id WHERE k.listing_id = l.id AND y.adult = 1))"""

/** The queries of [MovieStore]. Type 1 is `ListType.MOVIE`. */
@Dao
interface MovieDao {
    @Query(
        """SELECT $COLUMNS FROM listing l WHERE l.account_id = :account AND l.type = 1 AND (l.added, l.id) < (:added, :last)
           AND $VISIBLE ORDER BY l.added DESC, l.id DESC LIMIT :limit""",
    )
    suspend fun newest(account: Long, added: Long, last: Long, adult: Boolean, limit: Int): List<StoredMovie>

    @Query("SELECT $COLUMNS FROM listing l WHERE l.id = :id AND l.type = 1 AND $VISIBLE")
    suspend fun movie(id: Long, adult: Boolean): StoredMovie?
}

/** The columns of a movie that a card shows. `added` of a movie is never null. */
data class StoredMovie(
    val id: Long,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "raw_name") val rawName: String,
    val picture: String?,
    val added: Long,
    val year: Int?,
    val genre: String?,
    val rating: Double?,
)
