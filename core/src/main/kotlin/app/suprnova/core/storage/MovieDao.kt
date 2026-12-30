package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query

internal const val MOVIE_COLUMNS = "l.id, l.account_id, l.raw_name, l.picture, l.added, l.year, l.genre, l.rating, l.provider_id, l.extension"

/** A movie is visible if the provider did not mark it and none of its categories is for adults. */
internal const val MOVIE_VISIBLE = """(:adult OR l.provider_adult = 0 AND NOT EXISTS (SELECT 1 FROM listing_category k
    JOIN category y ON y.id = k.category_id WHERE k.listing_id = l.id AND y.adult = 1))"""

/** Not a movie whose only genre is SPORTS, the bit 1 shl 18. Recorded matches stand in their own row. */
private const val NOT_ONLY_SPORTS = "l.genres <> 262144"

/** The queries of [MovieStore]. Type 1 is `ListType.MOVIE`. */
@Dao
interface MovieDao {
    @Query(
        """SELECT $MOVIE_COLUMNS FROM listing l WHERE l.account_id = :account AND l.type = 1 AND (l.added, l.id) < (:added, :last)
           AND $NOT_ONLY_SPORTS AND $MOVIE_VISIBLE ORDER BY l.added DESC, l.id DESC LIMIT :limit""",
    )
    suspend fun newest(account: Long, added: Long, last: Long, adult: Boolean, limit: Int): List<StoredMovie>

    @Query(
        """SELECT $MOVIE_COLUMNS FROM listing l WHERE l.account_id = :account AND l.type = 1 AND l.language = :language
           AND (l.added, l.id) < (:added, :last) AND $NOT_ONLY_SPORTS AND $MOVIE_VISIBLE ORDER BY l.added DESC, l.id DESC LIMIT :limit""",
    )
    suspend fun newestOfLanguage(account: Long, language: String, added: Long, last: Long, adult: Boolean, limit: Int): List<StoredMovie>

    // CROSS JOIN keeps movie_genre first, so that the rows come in the order of its index.
    @Query(
        """SELECT $MOVIE_COLUMNS FROM movie_genre g CROSS JOIN listing l ON l.id = g.listing_id
           WHERE g.account_id = :account AND g.genre = :genre AND (g.added, g.listing_id) < (:added, :last)
           AND $MOVIE_VISIBLE ORDER BY g.added DESC, g.listing_id DESC LIMIT :limit""",
    )
    suspend fun newestOfGenre(account: Long, genre: Int, added: Long, last: Long, adult: Boolean, limit: Int): List<StoredMovie>

    @Query(
        """SELECT $MOVIE_COLUMNS FROM movie_genre g CROSS JOIN listing l ON l.id = g.listing_id
           WHERE g.account_id = :account AND g.genre = :genre AND g.language = :language
           AND (g.added, g.listing_id) < (:added, :last) AND $MOVIE_VISIBLE ORDER BY g.added DESC, g.listing_id DESC LIMIT :limit""",
    )
    suspend fun newestOfGenreAndLanguage(
        account: Long, genre: Int, language: String, added: Long, last: Long, adult: Boolean, limit: Int,
    ): List<StoredMovie>

    // From one language to the next higher one by the index. DISTINCT would read the index entries of all movies.
    @Query(
        """WITH RECURSIVE t(x) AS (SELECT min(language) FROM listing WHERE account_id = :account AND type = 1
           UNION ALL SELECT (SELECT min(language) FROM listing WHERE account_id = :account AND type = 1 AND language > t.x)
           FROM t WHERE t.x IS NOT NULL)
           SELECT x FROM t WHERE x IS NOT NULL
           AND EXISTS(SELECT 1 FROM listing l WHERE l.account_id = :account AND l.type = 1 AND l.language = t.x AND $MOVIE_VISIBLE)""",
    )
    suspend fun languages(account: Long, adult: Boolean): List<String>

    @Query("SELECT $MOVIE_COLUMNS FROM listing l WHERE l.id = :id AND l.type = 1 AND $MOVIE_VISIBLE")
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
    @ColumnInfo(name = "provider_id") val providerId: Long,
    val extension: String?,
)
