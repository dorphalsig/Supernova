package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Delete
import androidx.room3.Embedded
import androidx.room3.Insert
import androidx.room3.MapColumn
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Update

/** `category.position` of a category that the provider's category list does not hold. So it comes after all others. */
internal const val NOT_LISTED = Int.MAX_VALUE

/** The queries of [CatalogStore]. */
@Dao
interface CatalogDao {
    // Categories.

    @Query("SELECT * FROM category WHERE account_id = :account AND type = :type ORDER BY position, id")
    suspend fun categories(account: Long, type: Int): List<CategoryRow>

    @Insert
    suspend fun insertCategory(category: CategoryRow): Long

    @Update
    suspend fun updateCategories(categories: List<CategoryRow>)

    @Query(
        """DELETE FROM category WHERE account_id = :account AND type = :type AND position = :notListed
           AND NOT EXISTS (SELECT 1 FROM listing_category WHERE category_id = category.id)""",
    )
    suspend fun deleteUnusedCategories(account: Long, type: Int, notListed: Int)

    // Entries.

    @Query("SELECT * FROM listing WHERE account_id = :account AND type = :type AND provider_id IN (:providerIds)")
    suspend fun listings(account: Long, type: Int, providerIds: List<Long>): List<ListingRow>

    /** Returns the new IDs in the order of [listings]. */
    @Insert
    suspend fun insertListings(listings: List<ListingRow>): List<Long>

    @Update
    suspend fun updateListings(listings: List<ListingRow>)

    /** What was learned about these movies no longer holds. */
    @Query("DELETE FROM movie_details WHERE listing_id IN (:listings)")
    suspend fun deleteDetails(listings: List<Long>)

    @Query("DELETE FROM movie_genre WHERE listing_id IN (:listings)")
    suspend fun deleteGenres(listings: List<Long>)

    @Insert
    suspend fun insertGenres(genres: List<MovieGenreRow>)

    @Query("SELECT EXISTS(SELECT 1 FROM listing WHERE account_id = :account AND type = :type)")
    suspend fun hasListings(account: Long, type: Int): Boolean

    /** A known host keeps the time when it was first seen. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNewHosts(hosts: List<HostRow>)

    @Query("UPDATE account SET channels_changed = 1 WHERE id = :account AND channels_changed = 0")
    suspend fun markChannelsChanged(account: Long)

    @Query("SELECT type, count(*) AS entries FROM listing WHERE account_id = :account GROUP BY type")
    suspend fun counts(account: Long): Map<@MapColumn(columnName = "type") Int, @MapColumn(columnName = "entries") Int>

    // Entries in categories.

    @Query("SELECT * FROM listing_category WHERE listing_id IN (:listings)")
    suspend fun links(listings: List<Long>): List<ListingCategoryRow>

    /** All links of a list, or those of [category] and of the categories that left the category list. */
    @Query(
        """SELECT lc.listing_id, lc.category_id, lc.missing_since, l.provider_id, c.provider_id AS category
           FROM listing l JOIN listing_category lc ON lc.listing_id = l.id JOIN category c ON c.id = lc.category_id
           WHERE l.account_id = :account AND l.type = :type
           AND (:category IS NULL OR c.provider_id = :category OR (c.position = :notListed AND c.provider_id <> ''))""",
    )
    suspend fun linksOfList(account: Long, type: Int, category: String?, notListed: Int): List<StoredLink>

    @Insert
    suspend fun insertLinks(links: List<ListingCategoryRow>)

    @Update
    suspend fun updateLinks(links: List<ListingCategoryRow>)

    @Delete
    suspend fun deleteLinks(links: List<ListingCategoryRow>)

    // What is left without a link.

    @Query(
        """SELECT id, title_id FROM listing WHERE id IN (:listings)
           AND NOT EXISTS (SELECT 1 FROM listing_category WHERE listing_id = listing.id)""",
    )
    suspend fun withoutCategory(listings: List<Long>): List<OrphanListing>

    @Query("DELETE FROM listing WHERE id IN (:listings)")
    suspend fun deleteListings(listings: List<Long>)

    /** Their rows in `live` and `channel_guide` go too, and saved entries lose the title. */
    @Query("DELETE FROM title WHERE id IN (:titles) AND NOT EXISTS (SELECT 1 FROM listing WHERE title_id = title.id)")
    suspend fun deleteTitlesWithoutListing(titles: List<Long>)

    // How a list is read.

    @Query("SELECT * FROM list_state WHERE account_id = :account AND type = :type")
    suspend fun listState(account: Long, type: Int): ListStateRow?

    @Insert
    suspend fun insertListState(state: ListStateRow)

    @Query(
        """UPDATE list_state SET by_category_since = :byCategorySince, failures_in_a_row = :failuresInARow,
           first_read_checked = :firstReadChecked, last_complete = :lastComplete, empty_since = :emptySince
           WHERE account_id = :account AND type = :type""",
    )
    suspend fun updateListState(
        account: Long, type: Int, byCategorySince: Long?, failuresInARow: Int, firstReadChecked: Boolean, lastComplete: Long?, emptySince: Long?,
    )
}

/** One entry in one category, with the provider's IDs of both. */
data class StoredLink(
    @Embedded val link: ListingCategoryRow,
    @ColumnInfo(name = "provider_id") val providerId: Long,
    val category: String,
)

data class OrphanListing(val id: Long, @ColumnInfo(name = "title_id") val titleId: Long?)
