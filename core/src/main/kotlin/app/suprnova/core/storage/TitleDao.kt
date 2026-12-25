package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Embedded
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.Update

/** The queries of [TitleStore]. Lists and types are those of channels (type 0), if a name does not say more. */
@Dao
interface TitleDao {
    // What the rules get.

    /** A channel in several categories counts with the first one of the provider's list. */
    @Query(
        """SELECT id, raw_name, number, guide_id, is_radio, provider_adult,
           (SELECT c.name FROM listing_category lc JOIN category c ON c.id = lc.category_id
            WHERE lc.listing_id = listing.id ORDER BY c.position, c.id LIMIT 1) AS category
           FROM listing WHERE account_id = :account AND type = 0 ORDER BY id""",
    )
    suspend fun rawChannels(account: Long): List<RawChannelRow>

    @Query("SELECT raw_name, genre FROM listing WHERE account_id = :account AND type = 2 ORDER BY id")
    suspend fun series(account: Long): List<SeriesRow>

    // When to sort.

    @Query("SELECT channels_changed, rules_version, reference_version FROM account WHERE id = :account")
    suspend fun lastSorting(account: Long): LastSorting?

    @Query("UPDATE account SET channels_changed = 0, rules_version = :rules, reference_version = :reference WHERE id = :account")
    suspend fun saveSorting(account: Long, rules: Int, reference: Long)

    // Titles and their numbers.

    @Query("SELECT id, title_id FROM listing WHERE account_id = :account AND type = 0 AND title_id IS NOT NULL")
    suspend fun titlesOfListings(account: Long): List<TitleOfListing>

    @Query("SELECT id FROM title WHERE account_id = :account AND type = 0")
    suspend fun titleIds(account: Long): List<Long>

    @Query("SELECT next FROM id_range WHERE account_id = :account AND type = 0")
    suspend fun nextNumber(account: Long): Long?

    @Insert
    suspend fun insertRange(range: IdRangeRow)

    @Update
    suspend fun updateRange(range: IdRangeRow)

    @Query("SELECT * FROM title WHERE id IN (:ids)")
    suspend fun titles(ids: List<Long>): List<TitleRow>

    @Insert
    suspend fun insertTitles(titles: List<TitleRow>)

    @Update
    suspend fun updateTitles(titles: List<TitleRow>)

    /** Their rows in `live`, `channel_guide` and `guide_candidate` go too. */
    @Query("DELETE FROM title WHERE id IN (:ids)")
    suspend fun deleteTitles(ids: List<Long>)

    // Listings.

    @Query(
        """SELECT id, title_id, name, sort_key, quality, country, area, feed, iptv_org_channel, slot, event_start, picture,
           (SELECT c.provider_id FROM listing_category lc JOIN category c ON c.id = lc.category_id
            WHERE lc.listing_id = listing.id ORDER BY c.position, c.id LIMIT 1) AS category
           FROM listing WHERE id IN (:ids)""",
    )
    suspend fun listings(ids: List<Long>): List<StoredListing>

    @Update(entity = ListingRow::class)
    suspend fun updateListings(listings: List<SortedListing>)

    @Query("UPDATE listing SET title_id = NULL WHERE id IN (:ids)")
    suspend fun removeFromTitles(ids: List<Long>)

    // Places in Live TV.

    @Query("SELECT * FROM live WHERE title_id IN (:titles)")
    suspend fun live(titles: List<Long>): List<LiveRow>

    @Insert
    suspend fun insertLive(rows: List<LiveRow>)

    @Query("DELETE FROM live WHERE id IN (:ids)")
    suspend fun deleteLive(ids: List<Long>)

    @Query(
        """SELECT title_id, guide_channel_id, fill_guide_channel_id, fill_from,
           max(coalesce((SELECT max(stop) FROM program WHERE guide_channel_id = g.guide_channel_id), 0),
               coalesce((SELECT max(stop) FROM program WHERE guide_channel_id = g.fill_guide_channel_id), 0)) AS guide_until
           FROM channel_guide g WHERE title_id IN (:titles)""",
    )
    suspend fun guides(titles: List<Long>): List<GuideOfTitle>

    @Query("SELECT * FROM state")
    suspend fun states(): List<StateRow>

    @Insert
    suspend fun insertStates(states: List<StateRow>)

    @Update
    suspend fun updateStates(states: List<StateRow>)

    /** A known host keeps the time when it was first seen. */
    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertNewHosts(hosts: List<HostRow>)

    // Saved entries.

    @Query("SELECT * FROM saved_entry WHERE account_id = :account AND type = 0 ORDER BY id")
    suspend fun savedChannels(account: Long): List<SavedEntryRow>

    @Query("SELECT * FROM saved_entry WHERE id = :id")
    suspend fun savedEntry(id: Long): SavedEntryRow?

    @Query("SELECT id FROM saved_entry WHERE account_id = :account AND type = 0 AND provider_id = :providerId")
    suspend fun savedEntryOf(account: Long, providerId: Long): Long?

    @Insert
    suspend fun insertSaved(entry: SavedEntryRow): Long

    @Update
    suspend fun updateSaved(entry: SavedEntryRow)

    @Query("SELECT * FROM listing WHERE account_id = :account AND type = 0 AND provider_id = :providerId AND title_id IS NOT NULL")
    suspend fun listingWithTitle(account: Long, providerId: Long): ListingRow?

    @Query("SELECT * FROM listing WHERE title_id = :title ORDER BY number IS NULL, number, id")
    suspend fun listingsOf(title: Long): List<ListingRow>

    @Query("SELECT * FROM title WHERE id = :id")
    suspend fun title(id: Long): TitleRow?

    @Query("SELECT * FROM title WHERE account_id = :account AND type = 0 AND iptv_org_channel = :channel AND feed = :feed")
    suspend fun titlesOfChannel(account: Long, channel: String, feed: String): List<TitleRow>

    /** [sortKey] belongs to [name]. It is here because the index has it. */
    @Query(
        """SELECT * FROM title WHERE account_id = :account AND type = 0 AND sort_key = :sortKey
           AND name = :name AND country IS :country AND feed = :feed""",
    )
    suspend fun titlesOfName(account: Long, sortKey: String, name: String, country: String?, feed: String): List<TitleRow>
}

data class RawChannelRow(
    val id: Long,
    @ColumnInfo(name = "raw_name") val rawName: String,
    val number: Int?,
    @ColumnInfo(name = "guide_id") val guideId: String?,
    @ColumnInfo(name = "is_radio") val isRadio: Boolean,
    @ColumnInfo(name = "provider_adult") val providerAdult: Boolean,
    val category: String?,
)

data class SeriesRow(@ColumnInfo(name = "raw_name") val rawName: String, val genre: String?)

data class LastSorting(
    @ColumnInfo(name = "channels_changed") val channelsChanged: Boolean,
    @ColumnInfo(name = "rules_version") val rulesVersion: Int,
    @ColumnInfo(name = "reference_version") val referenceVersion: Long,
)

data class TitleOfListing(val id: Long, @ColumnInfo(name = "title_id") val titleId: Long)

/** The columns of a listing that the sorting writes. */
data class SortedListing(
    val id: Long,
    @ColumnInfo(name = "title_id") val titleId: Long?,
    val name: String,
    @ColumnInfo(name = "sort_key") val sortKey: String,
    val quality: Int,
    val country: String?,
    val area: String?,
    val feed: String,
    @ColumnInfo(name = "iptv_org_channel") val iptvOrgChannel: String?,
    val slot: Int,
    @ColumnInfo(name = "event_start") val eventStart: Long?,
)

/** @param category the provider's ID of the listing's first category */
data class StoredListing(@Embedded val sorted: SortedListing, val picture: String?, val category: String?)

/** The guide columns of `live`, calculated from the chosen guide. */
data class GuideOfTitle(
    @ColumnInfo(name = "title_id") val titleId: Long,
    @ColumnInfo(name = "guide_channel_id") val guideChannelId: Long?,
    @ColumnInfo(name = "fill_guide_channel_id") val fillGuideChannelId: Long?,
    @ColumnInfo(name = "fill_from") val fillFrom: Long?,
    @ColumnInfo(name = "guide_until") val guideUntil: Long,
)
