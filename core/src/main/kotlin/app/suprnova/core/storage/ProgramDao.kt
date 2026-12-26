package app.suprnova.core.storage

import androidx.room3.ColumnInfo
import androidx.room3.Dao
import androidx.room3.Query

/** A match or an event slot, as [ProgramDao.events] finds it. [name] is null for a slot, which shows the name of its channel. */
data class FoundEvent(
    @ColumnInfo(name = "title_id") val title: Long,
    val name: String?,
    val start: Long?,
    val stop: Long?,
    val sport: Int?,
)

/** One program of a guide channel with its texts. */
data class FoundProgram(
    val start: Long,
    val stop: Long,
    val name: String,
    val description: String?,
    val genre: String?,
    @ColumnInfo(name = "is_match") val isMatch: Boolean,
    val adult: Boolean,
    val age: Int?,
)

/** The guide columns of a channel. */
data class FoundGuide(
    @ColumnInfo(name = "guide_channel_id") val main: Long?,
    @ColumnInfo(name = "fill_guide_channel_id") val fill: Long?,
    @ColumnInfo(name = "fill_from") val fillFrom: Long?,
    @ColumnInfo(name = "times_checked") val timesChecked: Boolean,
)

private const val OF_SPORTS = """l.account_id = :account AND l.scope IN (:scopes) AND l.topic = 3 AND l.adult <= :adult"""

// A match that the profile may not see has no name to show, and an event row cannot say that it is locked. So it is left out.
private const val MATCH = """m.stop > :now AND m.start < :midnight AND m.is_match = 1 AND (:sport IS NULL OR m.sport = :sport)
    AND (p.adult = 0 OR :showsAdult) AND (:ageLimit IS NULL OR p.age IS NULL OR p.age <= :ageLimit)"""

private const val MATCH_TABLES = """CROSS JOIN program p ON p.id = m.program_id CROSS JOIN program_title n ON n.id = p.title_id"""

/** The queries of [ProgramStore]. */
@Dao
interface ProgramDao {
    /**
     * The matches on the Sports channels of [scopes] that run now or start before [midnight], from the guide channel that the
     * channel uses at [now] or later, and the event slots from [today] on. By start, those without a time last.
     */
    @Query(
        """SELECT title_id, name, start, stop, sport FROM (
             SELECT l.title_id, n.name, m.start, m.stop, m.sport FROM live l
               CROSS JOIN sport_program m ON m.guide_channel_id = l.guide_channel_id $MATCH_TABLES
               WHERE $OF_SPORTS AND $MATCH
               AND (l.fill_guide_channel_id IS NULL OR l.fill_from IS NULL OR (l.fill_from > :now AND m.start < l.fill_from))
             UNION
             SELECT l.title_id, n.name, m.start, m.stop, m.sport FROM live l
               CROSS JOIN sport_program m ON m.guide_channel_id = l.fill_guide_channel_id $MATCH_TABLES
               WHERE $OF_SPORTS AND $MATCH AND (l.fill_from <= :now OR m.start >= l.fill_from)
             UNION
             SELECT l.title_id, NULL, l.event_start, NULL, CAST(l.chip AS INTEGER) FROM live l
               WHERE l.account_id = :account AND l.scope IN (:scopes) AND l.topic = 15 AND l.adult <= :adult
               AND (:sport IS NULL OR l.chip = CAST(:sport AS TEXT))
               AND (l.event_start IS NULL OR (l.event_start >= :today AND l.event_start < :midnight))
           ) ORDER BY start IS NULL, start, title_id LIMIT :limit""",
    )
    suspend fun events(
        account: Long, scopes: List<String>, adult: Int, showsAdult: Boolean, ageLimit: Int?, sport: Int?,
        now: Long, today: Long, midnight: Long, limit: Int,
    ): List<FoundEvent>

    /** The guide of a channel, or null if the profile does not see the channel. */
    @Query(
        """SELECT l.guide_channel_id, l.fill_guide_channel_id, l.fill_from, coalesce(g.times_checked, 1) AS times_checked
           FROM live l LEFT JOIN channel_guide g ON g.title_id = l.title_id
           WHERE l.title_id = :title AND l.scope = '*' AND l.adult <= :adult LIMIT 1""",
    )
    suspend fun guide(title: Long, adult: Int): FoundGuide?

    /** The programs of a guide channel that end after [after] and start in [startFrom] until before [startBefore]. */
    @Query(
        """SELECT p.start, p.stop, n.name, d.text AS description, p.genre, p.is_match, p.adult, p.age FROM program p
           CROSS JOIN program_title n ON n.id = p.title_id LEFT JOIN program_description d ON d.id = p.description_id
           WHERE p.guide_channel_id = :channel AND p.stop > :after AND p.start >= :startFrom AND p.start < :startBefore
           ORDER BY p.stop LIMIT :limit""",
    )
    suspend fun programs(channel: Long, after: Long, startFrom: Long, startBefore: Long, limit: Int): List<FoundProgram>
}
