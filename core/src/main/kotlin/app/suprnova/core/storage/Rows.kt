package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Entity
import androidx.room3.ForeignKey
import androidx.room3.Index
import androidx.room3.PrimaryKey

// The tables of schema.sql in the build spec, one class for each. Times are UTC seconds, enum columns hold the fixed numbers.

@Entity(
    tableName = "account",
)
data class AccountRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    @ColumnInfo(name = "created_at") val createdAt: Long,
    @ColumnInfo(defaultValue = "0") val status: Int = 0,
    @ColumnInfo(name = "expires_at") val expiresAt: Long? = null,
    @ColumnInfo(name = "max_connections", defaultValue = "1") val maxConnections: Int = 1,
    @ColumnInfo(name = "allows_ts", defaultValue = "1") val allowsTs: Boolean = true,
    @ColumnInfo(name = "allows_hls", defaultValue = "1") val allowsHls: Boolean = true,
    @ColumnInfo(name = "catalog_counts", defaultValue = "0") val catalogCounts: Boolean = false,
    @ColumnInfo(name = "checked_at") val checkedAt: Long? = null,
    @ColumnInfo(name = "channels_changed", defaultValue = "1") val channelsChanged: Boolean = true,
    @ColumnInfo(name = "rules_version", defaultValue = "0") val rulesVersion: Int = 0,
    @ColumnInfo(name = "reference_version", defaultValue = "0") val referenceVersion: Long = 0L,
)

@Entity(
    tableName = "state",
)
data class StateRow(
    @PrimaryKey val code: String,
    val name: String,
)

@Entity(
    tableName = "server",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["account_id", "position"]),
    ],
)
data class ServerRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    val position: Int,
    val address: String,
    @ColumnInfo(name = "last_worked", defaultValue = "0") val lastWorked: Boolean = false,
)

@Entity(
    tableName = "profile",
)
data class ProfileRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: Int,
    val name: String,
    @ColumnInfo(name = "avatar_seed") val avatarSeed: Int,
    @ColumnInfo(name = "pin_locked", defaultValue = "0") val pinLocked: Boolean = false,
    @ColumnInfo(name = "age_limit") val ageLimit: Int? = null,
    @ColumnInfo(name = "last_scope") val lastScope: String? = null,
    @ColumnInfo(name = "evening_minutes") val eveningMinutes: Int? = null,
    @ColumnInfo(name = "audio_language") val audioLanguage: String? = null,
    @ColumnInfo(name = "subtitle_language") val subtitleLanguage: String? = null,
    /** The language chosen last in Movies. Null: never chosen. Unused until the story of the languages. */
    @ColumnInfo(name = "movie_language") val movieLanguage: String? = null,
)

@Entity(
    tableName = "profile_scope",
    primaryKeys = ["profile_id", "scope"],
    foreignKeys = [
        ForeignKey(entity = ProfileRow::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class ProfileScopeRow(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    val scope: String,
    val position: Int,
)

@Entity(
    tableName = "setting",
)
data class SettingRow(
    @PrimaryKey val name: String,
    val value: String,
)

@Entity(
    tableName = "job",
    primaryKeys = ["account_id", "step", "part"],
)
data class JobRow(
    @ColumnInfo(name = "account_id") val accountId: Long,
    val step: Int,
    @ColumnInfo(defaultValue = "''") val part: String = "",
    @ColumnInfo(name = "last_try") val lastTry: Long? = null,
    @ColumnInfo(name = "last_success") val lastSuccess: Long? = null,
    @ColumnInfo(name = "failed_rounds", defaultValue = "0") val failedRounds: Int = 0,
    @ColumnInfo(name = "last_problem") val lastProblem: Int? = null,
)

@Entity(
    tableName = "list_state",
    primaryKeys = ["account_id", "type"],
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class ListStateRow(
    @ColumnInfo(name = "account_id") val accountId: Long,
    val type: Int,
    @ColumnInfo(name = "by_category_since") val byCategorySince: Long? = null,
    @ColumnInfo(name = "failures_in_a_row", defaultValue = "0") val failuresInARow: Int = 0,
    @ColumnInfo(name = "first_read_checked", defaultValue = "0") val firstReadChecked: Boolean = false,
    @ColumnInfo(name = "last_complete") val lastComplete: Long? = null,
    @ColumnInfo(name = "empty_since") val emptySince: Long? = null,
)

@Entity(
    tableName = "id_range",
    primaryKeys = ["account_id", "type"],
)
data class IdRangeRow(
    @ColumnInfo(name = "account_id") val accountId: Long,
    val type: Int,
    val next: Long,
)

@Entity(
    tableName = "category",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["account_id", "type", "provider_id"], unique = true),
    ],
)
data class CategoryRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    val type: Int,
    @ColumnInfo(name = "provider_id") val providerId: String,
    val name: String,
    val position: Int,
    @ColumnInfo(defaultValue = "0") val adult: Boolean = false,
    @ColumnInfo(name = "last_delivered") val lastDelivered: Long? = null,
)

@Entity(
    tableName = "title",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["account_id", "type", "sort_key"]),
        Index(value = ["account_id", "type", "number"]),
        Index(value = ["account_id", "iptv_org_channel"]),
    ],
)
data class TitleRow(
    @PrimaryKey val id: Long,
    @ColumnInfo(name = "account_id") val accountId: Long,
    val type: Int,
    val name: String,
    @ColumnInfo(name = "sort_key") val sortKey: String,
    val year: Int? = null,
    val country: String? = null,
    val area: String? = null,
    @ColumnInfo(name = "iptv_org_channel") val iptvOrgChannel: String? = null,
    @ColumnInfo(defaultValue = "''") val feed: String = "",
    val number: Int? = null,
    val topic: Int? = null,
    val theme: String? = null,
    @ColumnInfo(name = "always_on_topic") val alwaysOnTopic: Int? = null,
    val states: String? = null,
    @ColumnInfo(defaultValue = "0") val qualities: Int = 0,
    @ColumnInfo(defaultValue = "0") val adult: Boolean = false,
    @ColumnInfo(defaultValue = "0") val kids: Boolean = false,
    val logo: String? = null,
    @ColumnInfo(name = "fallback_logo") val fallbackLogo: String? = null,
)

@Entity(
    tableName = "listing",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TitleRow::class, parentColumns = ["id"], childColumns = ["title_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["account_id", "type", "provider_id"], unique = true),
        Index(value = ["title_id"]),
        Index(value = ["account_id", "type", "added", "id"]),
        Index(value = ["account_id", "type", "language", "added", "id"]),
    ],
)
data class ListingRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    val type: Int,
    @ColumnInfo(name = "provider_id") val providerId: Long,
    val fingerprint: Long,
    @ColumnInfo(name = "title_id") val titleId: Long? = null,
    @ColumnInfo(name = "raw_name") val rawName: String,
    val name: String,
    @ColumnInfo(name = "sort_key") val sortKey: String,
    val number: Int? = null,
    val picture: String? = null,
    val added: Long? = null,
    @ColumnInfo(defaultValue = "0") val quality: Int = 0,
    @ColumnInfo(name = "provider_adult", defaultValue = "0") val providerAdult: Boolean = false,
    val country: String? = null,
    val area: String? = null,
    @ColumnInfo(defaultValue = "''") val feed: String = "",
    @ColumnInfo(name = "guide_id") val guideId: String? = null,
    @ColumnInfo(name = "iptv_org_channel") val iptvOrgChannel: String? = null,
    @ColumnInfo(name = "is_radio", defaultValue = "0") val isRadio: Boolean = false,
    @ColumnInfo(name = "catch_up_days", defaultValue = "0") val catchUpDays: Int = 0,
    @ColumnInfo(defaultValue = "0") val slot: Int = 0,
    @ColumnInfo(name = "event_start") val eventStart: Long? = null,
    val year: Int? = null,
    @ColumnInfo(name = "tmdb_id") val tmdbId: Long? = null,
    val rating: Double? = null,
    val genre: String? = null,
    val extension: String? = null,
    /** The language of a movie. Empty until the story of the languages fills it. */
    @ColumnInfo(defaultValue = "''") val language: String = "",
    /** The genres of a movie, the bit `1 shl number` for each. */
    @ColumnInfo(defaultValue = "0") val genres: Int = 0,
)

/** One genre of a movie, with the language and the time of its listing, for the rows of the genres. */
@Entity(
    tableName = "movie_genre",
    primaryKeys = ["listing_id", "genre"],
    foreignKeys = [
        ForeignKey(entity = ListingRow::class, parentColumns = ["id"], childColumns = ["listing_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["account_id", "genre", "added", "listing_id"]),
        Index(value = ["account_id", "genre", "language", "added", "listing_id"]),
    ],
)
data class MovieGenreRow(
    @ColumnInfo(name = "listing_id") val listingId: Long,
    val genre: Int,
    @ColumnInfo(name = "account_id") val accountId: Long,
    val language: String,
    val added: Long,
)

@Entity(
    tableName = "listing_category",
    primaryKeys = ["listing_id", "category_id"],
    foreignKeys = [
        ForeignKey(entity = ListingRow::class, parentColumns = ["id"], childColumns = ["listing_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = CategoryRow::class, parentColumns = ["id"], childColumns = ["category_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["category_id"]),
    ],
)
data class ListingCategoryRow(
    @ColumnInfo(name = "listing_id") val listingId: Long,
    @ColumnInfo(name = "category_id") val categoryId: Long,
    @ColumnInfo(name = "missing_since") val missingSince: Long? = null,
)

@Entity(
    tableName = "live",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = TitleRow::class, parentColumns = ["id"], childColumns = ["title_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["account_id", "scope", "topic", "place", "title_id"], unique = true),
        Index(value = ["account_id", "scope", "is_main", "topic", "place", "title_id"]),
        Index(value = ["account_id", "scope", "topic", "guide_until"]),
        Index(value = ["title_id"]),
    ],
)
data class LiveRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    @ColumnInfo(name = "title_id") val titleId: Long,
    val scope: String,
    val topic: Int,
    val place: Long,
    @ColumnInfo(name = "is_main") val isMain: Boolean,
    val adult: Boolean,
    val chip: String? = null,
    @ColumnInfo(name = "event_start") val eventStart: Long? = null,
    @ColumnInfo(name = "guide_channel_id") val guideChannelId: Long? = null,
    @ColumnInfo(name = "guide_until", defaultValue = "0") val guideUntil: Long = 0L,
    @ColumnInfo(name = "fill_guide_channel_id") val fillGuideChannelId: Long? = null,
    @ColumnInfo(name = "fill_from") val fillFrom: Long? = null,
)

@Entity(
    tableName = "guide_file",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["key"], unique = true),
        Index(value = ["account_id"]),
    ],
)
data class GuideFileRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val key: String,
    @ColumnInfo(name = "account_id") val accountId: Long? = null,
    @ColumnInfo(defaultValue = "0") val refresh: Long = 0L,
    @ColumnInfo(name = "read_at") val readAt: Long? = null,
)

@Entity(
    tableName = "guide_channel",
    foreignKeys = [
        ForeignKey(entity = GuideFileRow::class, parentColumns = ["id"], childColumns = ["guide_file_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["guide_file_id", "xmltv_id"], unique = true),
    ],
)
data class GuideChannelRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "guide_file_id") val guideFileId: Long,
    @ColumnInfo(name = "xmltv_id") val xmltvId: String,
    val names: String,
    @ColumnInfo(name = "shift_minutes") val shiftMinutes: Int? = null,
    @ColumnInfo(name = "had_overlaps", defaultValue = "0") val hadOverlaps: Boolean = false,
    @ColumnInfo(name = "last_refresh") val lastRefresh: Long,
)

@Entity(
    tableName = "program_title",
)
data class ProgramTitleRow(
    @PrimaryKey val id: Long,
    val name: String,
)

@Entity(
    tableName = "program_description",
)
data class ProgramDescriptionRow(
    @PrimaryKey val id: Long,
    val text: String,
)

@Entity(
    tableName = "program",
    foreignKeys = [
        ForeignKey(entity = GuideChannelRow::class, parentColumns = ["id"], childColumns = ["guide_channel_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["guide_channel_id", "start"], unique = true),
        Index(value = ["guide_channel_id", "stop"]),
    ],
)
data class ProgramRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "guide_channel_id") val guideChannelId: Long,
    val start: Long,
    val stop: Long,
    @ColumnInfo(name = "title_id") val titleId: Long,
    @ColumnInfo(name = "description_id") val descriptionId: Long? = null,
    val refresh: Long,
    @ColumnInfo(defaultValue = "0") val type: Int = 0,
    @ColumnInfo(name = "is_match", defaultValue = "0") val isMatch: Boolean = false,
    val genre: String? = null,
    val age: Int? = null,
    @ColumnInfo(defaultValue = "0") val adult: Boolean = false,
)

@Entity(
    tableName = "sport_program",
    foreignKeys = [
        ForeignKey(entity = ProgramRow::class, parentColumns = ["id"], childColumns = ["program_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["guide_channel_id", "stop"]),
    ],
)
data class SportProgramRow(
    @PrimaryKey @ColumnInfo(name = "program_id") val programId: Long,
    @ColumnInfo(name = "guide_channel_id") val guideChannelId: Long,
    val start: Long,
    val stop: Long,
    @ColumnInfo(defaultValue = "0") val sport: Int = 0,
    @ColumnInfo(name = "is_match", defaultValue = "0") val isMatch: Boolean = false,
)

@Entity(
    tableName = "guide_candidate",
    primaryKeys = ["title_id", "guide_channel_id"],
    foreignKeys = [
        ForeignKey(entity = TitleRow::class, parentColumns = ["id"], childColumns = ["title_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = GuideChannelRow::class, parentColumns = ["id"], childColumns = ["guide_channel_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["guide_channel_id"]),
    ],
)
data class GuideCandidateRow(
    @ColumnInfo(name = "title_id") val titleId: Long,
    @ColumnInfo(name = "guide_channel_id") val guideChannelId: Long,
    @ColumnInfo(name = "by_name_only", defaultValue = "0") val byNameOnly: Boolean = false,
    @ColumnInfo(name = "times_checked", defaultValue = "1") val timesChecked: Boolean = true,
)

@Entity(
    tableName = "channel_guide",
    foreignKeys = [
        ForeignKey(entity = TitleRow::class, parentColumns = ["id"], childColumns = ["title_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = GuideChannelRow::class, parentColumns = ["id"], childColumns = ["guide_channel_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = GuideChannelRow::class, parentColumns = ["id"], childColumns = ["pending_guide_channel_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = GuideChannelRow::class, parentColumns = ["id"], childColumns = ["fill_guide_channel_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["guide_channel_id"]),
        Index(value = ["pending_guide_channel_id"]),
        Index(value = ["fill_guide_channel_id"]),
    ],
)
data class ChannelGuideRow(
    @PrimaryKey @ColumnInfo(name = "title_id") val titleId: Long,
    @ColumnInfo(name = "guide_channel_id") val guideChannelId: Long? = null,
    @ColumnInfo(name = "pending_guide_channel_id") val pendingGuideChannelId: Long? = null,
    @ColumnInfo(name = "fill_guide_channel_id") val fillGuideChannelId: Long? = null,
    @ColumnInfo(name = "fill_from") val fillFrom: Long? = null,
    @ColumnInfo(name = "times_checked", defaultValue = "1") val timesChecked: Boolean = true,
    @ColumnInfo(name = "compared_at") val comparedAt: Long,
)

@Entity(
    tableName = "saved_entry",
    foreignKeys = [
        ForeignKey(entity = AccountRow::class, parentColumns = ["id"], childColumns = ["account_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SavedEntryRow::class, parentColumns = ["id"], childColumns = ["stand_in_id"], onDelete = ForeignKey.SET_NULL),
        ForeignKey(entity = TitleRow::class, parentColumns = ["id"], childColumns = ["title_id"], onDelete = ForeignKey.SET_NULL),
    ],
    indices = [
        Index(value = ["account_id", "type", "provider_id"], unique = true),
        Index(value = ["title_id"]),
        Index(value = ["stand_in_id"]),
    ],
)
data class SavedEntryRow(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "account_id") val accountId: Long,
    val type: Int,
    @ColumnInfo(name = "provider_id") val providerId: Long,
    @ColumnInfo(name = "raw_name") val rawName: String,
    val name: String,
    val year: Int? = null,
    val country: String? = null,
    @ColumnInfo(defaultValue = "''") val feed: String = "",
    @ColumnInfo(name = "guide_id") val guideId: String? = null,
    @ColumnInfo(name = "iptv_org_channel") val iptvOrgChannel: String? = null,
    @ColumnInfo(name = "tmdb_id") val tmdbId: Long? = null,
    val added: Long? = null,
    val picture: String? = null,
    @ColumnInfo(name = "stand_in_id") val standInId: Long? = null,
    @ColumnInfo(name = "title_id") val titleId: Long? = null,
)

@Entity(
    tableName = "favorite",
    primaryKeys = ["profile_id", "saved_entry_id"],
    foreignKeys = [
        ForeignKey(entity = ProfileRow::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SavedEntryRow::class, parentColumns = ["id"], childColumns = ["saved_entry_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["saved_entry_id"]),
    ],
)
data class FavoriteRow(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "saved_entry_id") val savedEntryId: Long,
    val position: Int,
)

@Entity(
    tableName = "history",
    primaryKeys = ["profile_id", "saved_entry_id", "season", "episode"],
    foreignKeys = [
        ForeignKey(entity = ProfileRow::class, parentColumns = ["id"], childColumns = ["profile_id"], onDelete = ForeignKey.CASCADE),
        ForeignKey(entity = SavedEntryRow::class, parentColumns = ["id"], childColumns = ["saved_entry_id"], onDelete = ForeignKey.CASCADE),
    ],
    indices = [
        Index(value = ["saved_entry_id"]),
        Index(value = ["profile_id", "watched_at"]),
    ],
)
data class HistoryRow(
    @ColumnInfo(name = "profile_id") val profileId: Long,
    @ColumnInfo(name = "saved_entry_id") val savedEntryId: Long,
    @ColumnInfo(defaultValue = "0") val season: Int = 0,
    @ColumnInfo(defaultValue = "0") val episode: Int = 0,
    @ColumnInfo(name = "position_ms", defaultValue = "0") val positionMs: Long = 0L,
    @ColumnInfo(name = "duration_ms", defaultValue = "0") val durationMs: Long = 0L,
    @ColumnInfo(name = "watched_at") val watchedAt: Long,
)

@Entity(
    tableName = "host",
    primaryKeys = ["name", "purpose", "account_id"],
)
data class HostRow(
    val name: String,
    val purpose: Int,
    @ColumnInfo(name = "account_id", defaultValue = "0") val accountId: Long = 0L,
    @ColumnInfo(name = "first_seen") val firstSeen: Long,
)

@Entity(
    tableName = "picture",
)
data class PictureRow(
    @PrimaryKey val address: String,
    @ColumnInfo(name = "failed_at") val failedAt: Long? = null,
    @ColumnInfo(name = "dark_plate") val darkPlate: Boolean? = null,
)

/** What the app learned about one movie from the provider. Written by the story of the movie page. */
@Entity(
    tableName = "movie_details",
    foreignKeys = [
        ForeignKey(entity = ListingRow::class, parentColumns = ["id"], childColumns = ["listing_id"], onDelete = ForeignKey.CASCADE),
    ],
)
data class MovieDetailsRow(
    @PrimaryKey @ColumnInfo(name = "listing_id") val listingId: Long,
    @ColumnInfo(name = "asked_at") val askedAt: Long,
    val plot: String? = null,
    @ColumnInfo(name = "cast_names") val castNames: String? = null,
    val genre: String? = null,
    val year: Int? = null,
    val rating: Double? = null,
    val seconds: Int? = null,
    val picture: String? = null,
    val backdrop: String? = null,
    val extension: String? = null,
)
