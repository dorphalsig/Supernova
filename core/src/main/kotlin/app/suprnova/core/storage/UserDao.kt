package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.Query
import androidx.room3.Update
import androidx.room3.Upsert

/** The queries of [UserStore]. */
@Dao
interface UserDao {
    // Profiles.

    @Query("SELECT * FROM profile WHERE id = :id")
    suspend fun profile(id: Long): ProfileRow?

    @Query("SELECT id FROM profile WHERE type = :type ORDER BY id LIMIT 1")
    suspend fun profileOfType(type: Int): Long?

    @Insert
    suspend fun insertProfile(profile: ProfileRow): Long

    @Query("SELECT scope FROM profile_scope WHERE profile_id = :profile ORDER BY position")
    suspend fun scopes(profile: Long): List<String>

    @Query("DELETE FROM profile_scope WHERE profile_id = :profile")
    suspend fun deleteScopes(profile: Long)

    @Insert
    suspend fun insertScopes(scopes: List<ProfileScopeRow>)

    @Query("UPDATE profile SET last_scope = :scope WHERE id = :profile")
    suspend fun saveLastScope(profile: Long, scope: String)

    @Query("UPDATE profile SET movie_language = :language WHERE id = :profile")
    suspend fun saveMovieLanguage(profile: Long, language: String)

    @Query("UPDATE profile SET audio_language = :audio, subtitle_language = :subtitles WHERE id = :profile")
    suspend fun saveLanguages(profile: Long, audio: String?, subtitles: String?)

    // Saved entries.

    @Query("SELECT * FROM saved_entry WHERE account_id = :account AND type = :type AND provider_id = :providerId")
    suspend fun savedEntry(account: Long, type: Int, providerId: Long): SavedEntryRow?

    @Insert
    suspend fun insertSaved(entry: SavedEntryRow): Long

    @Update
    suspend fun updateSaved(entry: SavedEntryRow)

    /** Its favorites and its history go with it. */
    @Query("DELETE FROM saved_entry WHERE id = :id")
    suspend fun deleteSaved(id: Long)

    // Favorites.

    /** In the order of the list. */
    @Query(
        """SELECT f.saved_entry_id, s.title_id FROM favorite f JOIN saved_entry s ON s.id = f.saved_entry_id
           WHERE f.profile_id = :profile ORDER BY f.position, f.saved_entry_id""",
    )
    suspend fun favorites(profile: Long): List<SavedFavorite>

    @Query("SELECT EXISTS(SELECT 1 FROM favorite WHERE saved_entry_id = :savedEntry)")
    suspend fun isFavorite(savedEntry: Long): Boolean

    @Query("SELECT max(position) FROM favorite WHERE profile_id = :profile")
    suspend fun lastPosition(profile: Long): Int?

    @Upsert
    suspend fun saveFavorite(favorite: FavoriteRow)

    @Update
    suspend fun updateFavorites(favorites: List<FavoriteRow>)

    @Query("DELETE FROM favorite WHERE profile_id = :profile AND saved_entry_id = :savedEntry")
    suspend fun deleteFavorite(profile: Long, savedEntry: Long)

    @Query("DELETE FROM favorite WHERE profile_id = :profile AND saved_entry_id IN (SELECT id FROM saved_entry WHERE title_id = :title)")
    suspend fun deleteFavoritesOfTitle(profile: Long, title: Long)

    // History.

    @Upsert
    suspend fun saveHistory(history: HistoryRow)

    /** A channel is local if it has a row in the topic [local] of Live TV. */
    @Query(
        """SELECT s.country, max(EXISTS(SELECT 1 FROM live l WHERE l.title_id = s.title_id AND l.topic = :local)) AS has_local
           FROM saved_entry s
           WHERE s.country IS NOT NULL AND (EXISTS(SELECT 1 FROM favorite f WHERE f.saved_entry_id = s.id)
               OR EXISTS(SELECT 1 FROM history h WHERE h.saved_entry_id = s.id))
           GROUP BY s.country ORDER BY s.country""",
    )
    suspend fun countries(local: Int): List<UsedCountry>
}

data class SavedFavorite(
    @ColumnInfo(name = "saved_entry_id") val savedEntryId: Long,
    @ColumnInfo(name = "title_id") val titleId: Long?,
)

data class UsedCountry(val country: String, @ColumnInfo(name = "has_local") val hasLocal: Boolean)

/** Stores [listing] as last seen and returns the ID of its saved entry. */
internal suspend fun UserDao.save(listing: ListingRow): Long {
    val old = savedEntry(listing.accountId, listing.type, listing.providerId) ?: return insertSaved(listing.asSavedEntry())
    val standIn = old.standInId.takeIf { old.titleId == listing.titleId }
    updateSaved(listing.asSavedEntry(old.id).copy(standInId = standIn))
    return old.id
}
