package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Query

/**
 * The listing `l` of a saved movie `s`. Providers also give the number of an old movie to a new one, so the TMDB ID or the
 * raw name must still be the same. [isSameMovie] is the same rule.
 */
private const val SAME_MOVIE = """s.account_id = l.account_id AND s.type = l.type AND s.provider_id = l.provider_id
    AND (s.raw_name = l.raw_name OR s.tmdb_id = l.tmdb_id)"""

/** The movie was not opened by mistake, and it was not watched: 90% of its length count as watched, if the length is known. */
private const val IN_PROGRESS = "h.position_ms >= :from AND (h.duration_ms = 0 OR h.position_ms * 10 < h.duration_ms * 9)"

/** The queries of [HistoryStore]. Type 1 is `ListType.MOVIE`. */
@Dao
interface HistoryDao {
    @Query("SELECT * FROM listing WHERE id = :id AND type = 1")
    suspend fun movie(id: Long): ListingRow?

    @Query(
        """SELECT h.position_ms, h.duration_ms FROM listing l JOIN saved_entry s ON $SAME_MOVIE
           JOIN history h ON h.profile_id = :profile AND h.saved_entry_id = s.id AND h.season = 0 AND h.episode = 0
           WHERE l.id = :movie AND l.type = 1 AND $IN_PROGRESS""",
    )
    suspend fun place(profile: Long, movie: Long, from: Long): StoredPlace?

    @Query(
        """SELECT $MOVIE_COLUMNS, h.position_ms, h.duration_ms, d.backdrop FROM history h
           JOIN saved_entry s ON s.id = h.saved_entry_id JOIN listing l ON $SAME_MOVIE
           LEFT JOIN movie_details d ON d.listing_id = l.id
           WHERE h.profile_id = :profile AND s.account_id = :account AND s.type = 1 AND $IN_PROGRESS AND $MOVIE_VISIBLE
           ORDER BY h.watched_at DESC, s.id DESC LIMIT :limit""",
    )
    suspend fun inProgress(profile: Long, account: Long, from: Long, adult: Boolean, limit: Int): List<StoredMovieInProgress>
}

data class StoredPlace(
    @ColumnInfo(name = "position_ms") val positionMs: Long,
    @ColumnInfo(name = "duration_ms") val durationMs: Long,
)

data class StoredMovieInProgress(@Embedded val movie: StoredMovie, @Embedded val place: StoredPlace, val backdrop: String?)
