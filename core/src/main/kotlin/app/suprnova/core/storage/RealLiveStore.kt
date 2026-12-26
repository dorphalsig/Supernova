package app.suprnova.core.storage

import androidx.room3.useReaderConnection
import androidx.room3.withReadTransaction
import androidx.sqlite.SQLiteStatement
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Sport
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Tunables
import app.suprnova.core.catalog.sortKey
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import kotlin.coroutines.CoroutineContext
import kotlin.math.abs

private const val EVERY_SCOPE = "*"

/**
 * Reads the channels for the screens and the player. A list is a row of [Part]s, one for each region, that are read one after
 * the other. So paging, counting and the neighbor of a channel all come from the same conditions and always agree.
 *
 * The SQL is put together here, because the conditions depend on the list and the chip.
 *
 * @param display the thread of the reads for screens, which the sync does not hold
 * @param zone the time zone of the device, for "until midnight"
 */
class RealLiveStore(private val database: AppDatabase, private val display: CoroutineContext, private val zone: () -> ZoneId) : LiveStore {

    override val changes: Flow<Unit> = database.invalidationTracker.createFlow("live", "program", emitInitialState = false).map { }

    override fun scopes(filter: Filter, account: AccountId): Flow<List<ScopeCount>> =
        watch("live") {
            query(
                "SELECT scope, count(*) FROM live WHERE account_id = ? AND is_main = 1 AND adult <= ? GROUP BY scope",
                account.value, filter.adultLimit,
            ) { ScopeCount(scopeOf(getText(0)), getLong(1).toInt()) }
        }

    override fun topics(filter: Filter, account: AccountId, scopes: List<Scope>): Flow<List<TopicRow>> =
        watch("live", "favorite", "history", "saved_entry") {
            val keys = scopes.map { it.key }
            val perTopic = query(
                "SELECT topic, count(DISTINCT title_id) FROM live WHERE account_id = ? AND scope IN (${marks(keys)}) AND adult <= ? GROUP BY topic",
                account.value, *keys.toTypedArray(), filter.adultLimit,
            ) { getLong(0).toInt() to getLong(1).toInt() }.toMap()
            val lists = listOf(ChannelList.Favorites(filter.profile), ChannelList.Recent(filter.profile), ChannelList.All(scopes))
                .map { TopicRow(it, count(parts(filter, account, OpenList(it, false), 0))) }
            val topics = Topic.entries.filter { it.number <= Topic.OTHER.number }
                .map { TopicRow(ChannelList.InTopic(scopes, it), perTopic[it.number] ?: 0) }
            (lists + topics).filter { it.channels > 0 }
        }

    override suspend fun facts(filter: Filter, account: AccountId, list: ChannelList, now: Long): ListFacts = read {
        var channels = 0
        var withGuide = 0
        var until = 0L
        for (part in parts(filter, account, OpenList(list, false), now)) {
            query(
                "SELECT count(*), coalesce(sum(u > ?), 0), coalesce(max(u), 0) FROM (SELECT ${part.guideUntil} AS u FROM ${part.from} WHERE ${part.where})",
                now, *part.args,
            ) {
                channels += getLong(0).toInt()
                withGuide += getLong(1).toInt()
                until = maxOf(until, getLong(2))
            }
        }
        ListFacts(channels, withGuide, until.takeIf { it > 0 }, unnamedSlots(filter, account, list))
    }

    override suspend fun page(filter: Filter, request: PageRequest): GridPage = read {
        val parts = parts(filter, request.account, request.list, request.now)
        // One more than a page tells whether there is more.
        val found = entries(parts, request.after, request.backward, Tunables.PAGE_CHANNELS + 1)
        val more = found.size > Tunables.PAGE_CHANNELS
        var shown = found.take(Tunables.PAGE_CHANNELS)
        if (request.backward) shown = shown.asReversed()
        val hasBefore = if (request.backward) more else request.after != null
        val hasAfter = if (request.backward) request.after != null else more
        GridPage(
            rows(filter, request, shown),
            next = shown.lastOrNull()?.key?.takeIf { hasAfter },
            previous = shown.firstOrNull()?.key?.takeIf { hasBefore },
        )
    }

    override suspend fun find(filter: Filter, request: PageRequest, title: TitleId): ListPlace? = read {
        val parts = parts(filter, request.account, request.list, request.now)
        val key = keyOf(parts, title) ?: return@read null
        val earlier = parts.take(key.scopeIndex)
        val own = parts[key.scopeIndex]
        val (condition, values) = own.beside(key, backward = true)
        val row = count(earlier) + count(listOf(own.with(condition, values)))
        ListPlace(row, before = entries(parts, key, backward = true, limit = 1).firstOrNull()?.key)
    }

    override suspend fun chips(filter: Filter, account: AccountId, scopes: List<Scope>, topic: Topic?, now: Long): List<Chip> = read {
        val keys = scopes.map { it.key }.toTypedArray()
        val inScopes = "l.account_id = ? AND l.scope IN (${marks(keys.asList())}) AND l.adult <= ?"
        val scopeArgs = arrayOf<Any>(account.value, *keys, filter.adultLimit)
        val topicChips = when (topic) {
            Topic.SPORTS -> sportChips(inScopes, scopeArgs, now)
            Topic.NEWS -> listOfNotNull(
                Chip.LocalNews.takeIf {
                    query("SELECT 1 FROM live l WHERE $inScopes AND l.topic = ${topic.number} AND l.chip = 'local' LIMIT 1", *scopeArgs) { }.isNotEmpty()
                },
            )
            Topic.KIDS, Topic.MOVIES, Topic.ENTERTAINMENT -> listOfNotNull(
                Chip.AlwaysOn.takeIf {
                    query(
                        "SELECT 1 FROM live l JOIN title t ON t.id = l.title_id WHERE $inScopes AND l.topic = ${Topic.ALWAYS_ON.number} AND t.always_on_topic = ? LIMIT 1",
                        *scopeArgs, topic.number,
                    ) { }.isNotEmpty()
                },
            )
            Topic.LOCAL -> stateChips(inScopes, scopeArgs)
            Topic.ALWAYS_ON -> query(
                "SELECT DISTINCT l.chip FROM live l WHERE $inScopes AND l.topic = ${topic.number} AND l.chip <> ''",
                *scopeArgs,
            ) { Chip.Theme(getText(0)) }.sortedBy { sortKey(it.name) }
            Topic.OTHER -> query(
                """SELECT DISTINCT l.chip, c.name, c.position FROM live l CROSS JOIN category c
                   ON c.account_id = l.account_id AND c.type = 0 AND c.provider_id = l.chip
                   WHERE $inScopes AND l.topic = ${topic.number} ORDER BY c.position""",
                *scopeArgs,
            ) { Chip.ProviderCategory(getText(0), getText(1)) }
            else -> emptyList()
        }
        topicChips + countryChips(inScopes, scopeArgs, topic)
    }

    override suspend fun channelToPlay(filter: Filter, title: TitleId, now: Long): PlayableChannel? = read {
        val found = titles(listOf(title.value))[title.value]?.takeIf { it.adult <= filter.adultLimit } ?: return@read null
        val card = card(found, listings(listOf(title.value))[title.value].orEmpty(), title.value in favorites(filter.profile, listOf(title.value)))
        val format = query("SELECT allows_ts, allows_hls FROM account WHERE id = ?", found.account) {
            if (getBoolean(0) || !getBoolean(1)) StreamFormat.TS else StreamFormat.HLS
        }.single()
        val guide = guides(listOf(title.value))[title.value]
        val channel = guide?.at(now)
        // The programs that run now or start next, at most two of them.
        val coming = channel?.let { programs(filter, it, now, now + Tunables.LONGEST_PROGRAM.inWholeSeconds, limit = 2) }.orEmpty()
        PlayableChannel(
            card, AccountId(found.account), format,
            askAgainAt = coming.flatMap { listOf(it.start, it.stop) }.filter { it > now }.minOrNull(),
            lockedNow = coming.any { it.start <= now && it.locked },
            isRadio = found.topic == Topic.RADIO.number,
        )
    }

    override suspend fun channelByNumber(filter: Filter, account: AccountId, number: Int): TitleId? = read {
        // CROSS JOIN makes SQLite start at the few titles with this number.
        query(
            """SELECT l.title_id FROM title t CROSS JOIN live l ON l.title_id = t.id
               WHERE t.account_id = ? AND t.type = 0 AND t.number = ? AND l.account_id = t.account_id AND l.scope = ?
               AND l.is_main = 1 AND l.adult <= ? ORDER BY l.topic, l.place, l.title_id LIMIT 1""",
            account.value, number, EVERY_SCOPE, filter.adultLimit,
        ) { TitleId(getLong(0)) }.firstOrNull()
    }

    override suspend fun neighbor(filter: Filter, account: AccountId, list: OpenList, now: Long, from: TitleId, step: Int): TitleId? = read {
        // A favorite that is gone cannot play, so changing the channel passes over it.
        val parts = parts(filter, account, list, now).map { it.playable() }
        val backward = step < 0
        var key = keyOf(parts, from)
        var found: Entry? = null
        repeat(abs(step)) {
            // From outside the list, and at its end, the search starts at the other end.
            val next = entries(parts, key, backward, limit = 1).firstOrNull()
                ?: entries(parts, null, backward, limit = 1).firstOrNull()
                ?: return@read null
            found = next
            key = next.key
        }
        found?.title?.takeIf { it != from.value }?.let(::TitleId)
    }

    // Lists

    /**
     * The channels that one region, the favorites or the history add to a list.
     *
     * @param key the columns that order the part
     * @param select topic, place and title of the [PageKey], then the title ID and the saved entry
     * @param guideUntil the end of the channel's guide
     */
    private class Part(
        val index: Int, val from: String, val where: String, val args: Array<Any>, val key: List<String>, val select: String,
        val guideUntil: String, val titleColumn: String, val savedColumn: String?,
    ) {
        fun with(condition: String, more: List<Any>) =
            Part(index, from, "$where AND $condition", arrayOf(*args, *more.toTypedArray()), key, select, guideUntil, titleColumn, savedColumn)

        fun playable() = with("$titleColumn IS NOT NULL", emptyList())

        /** The condition for the rows before or after [at], a key of this part. */
        fun beside(at: PageKey, backward: Boolean): Pair<String, List<Any>> {
            val values: List<Any> = if (key.size == 3) listOf(at.topic, at.place, at.title) else listOf(at.place, at.title)
            val sign = if (backward) "<" else ">"
            return "(${key.joinToString()}) $sign (${marks(values)})" to values
        }
    }

    private fun parts(filter: Filter, account: AccountId, open: OpenList, now: Long): List<Part> = when (val list = open.list) {
        is ChannelList.Favorites -> listOf(favorites(filter, account, list.profile, open.onlyWithGuide, now))
        is ChannelList.Recent -> listOf(recent(filter, account, list.profile, open.onlyWithGuide, now))
        is ChannelList.InTopic -> scoped(filter, account, list.scopes, list.topic, list.chip, open.onlyWithGuide, now)
        is ChannelList.All -> scoped(filter, account, list.scopes, null, list.chip, open.onlyWithGuide, now)
    }

    /** @param topic null: "All topics" */
    private fun scoped(
        filter: Filter, account: AccountId, scopes: List<Scope>, topic: Topic?, chip: Chip?, onlyWithGuide: Boolean, now: Long,
    ): List<Part> = scopes.mapIndexed { index, scope ->
        val where = mutableListOf("l.account_id = ?", "l.scope = ?")
        val args = mutableListOf<Any>(account.value, scope.key)
        var from = "live l"
        fun add(condition: String, vararg values: Any) {
            where += condition
            args.addAll(values)
        }
        fun joinTitle() {
            from = "live l CROSS JOIN title t ON t.id = l.title_id"
        }
        when {
            topic == null -> add("l.is_main = 1")
            chip == Chip.AlwaysOn -> {
                joinTitle()
                add("l.topic = ?", Topic.ALWAYS_ON.number)
                add("t.always_on_topic = ?", topic.number)
            }
            else -> add("l.topic = ?", topic.number)
        }
        add("l.adult <= ?", filter.adultLimit)
        // The plus keeps SQLite on the index that has the order of the list.
        if (onlyWithGuide) add("+l.guide_until > ?", now)
        when (chip) {
            null, Chip.AlwaysOn -> Unit
            is Chip.OfSport -> add(
                "(l.chip = ? OR ${hasSport("l.guide_channel_id", "")} OR ${hasSport("l.fill_guide_channel_id", "AND m.start >= l.fill_from")})",
                chip.sport.number.toString(), now, midnight(now), chip.sport.number, now, midnight(now), chip.sport.number,
            )
            Chip.LocalNews -> add("l.chip = 'local'")
            is Chip.State -> add("l.chip = ?", chip.state.code)
            is Chip.Theme -> add("l.chip = ?", chip.name)
            is Chip.ProviderCategory -> add("l.chip = ?", chip.id)
            is Chip.OfCountry -> {
                joinTitle()
                add("t.country = ?", chip.code)
            }
        }
        if (index > 0) {
            val earlier = scopes.take(index).map { it.key }
            add(
                "NOT EXISTS (SELECT 1 FROM live e WHERE e.title_id = l.title_id AND e.account_id = l.account_id AND e.topic = l.topic AND e.scope IN (${marks(earlier)}))",
                *earlier.toTypedArray(),
            )
        }
        Part(
            index, from, where.joinToString(" AND "), args.toTypedArray(),
            key = if (topic == null) listOf("l.topic", "l.place", "l.title_id") else listOf("l.place", "l.title_id"),
            select = "l.topic, l.place, l.title_id, l.title_id, NULL", guideUntil = "l.guide_until",
            titleColumn = "l.title_id", savedColumn = null,
        )
    }

    /** True if the guide channel in [column] has a program of one sport that runs or starts before midnight. */
    private fun hasSport(column: String, more: String) =
        "EXISTS (SELECT 1 FROM sport_program m WHERE m.guide_channel_id = $column AND m.stop > ? AND m.start < ? AND m.sport = ? $more)"

    private fun favorites(filter: Filter, account: AccountId, profile: ProfileId, onlyWithGuide: Boolean, now: Long): Part {
        // Two saved entries can show as one title. The one that comes first in the list stays.
        val where = """f.profile_id = ? AND s.account_id = ? AND (t.id IS NULL OR t.adult <= ?) AND NOT EXISTS (
            SELECT 1 FROM saved_entry s2 CROSS JOIN favorite f2 ON f2.saved_entry_id = s2.id
            WHERE s2.title_id = s.title_id AND f2.profile_id = f.profile_id AND (f2.position, s2.id) < (f.position, s.id))"""
        val part = Part(
            0, "favorite f CROSS JOIN saved_entry s ON s.id = f.saved_entry_id LEFT JOIN title t ON t.id = s.title_id",
            where, arrayOf(profile.value, account.value, filter.adultLimit), listOf("f.position", "s.id"),
            select = "0, f.position, s.id, t.id, s.id", guideUntil = guideOfTitle(), titleColumn = "t.id", savedColumn = "s.id",
        )
        return if (onlyWithGuide) part.with("${guideOfTitle()} > ?", listOf(now)) else part
    }

    private fun recent(filter: Filter, account: AccountId, profile: ProfileId, onlyWithGuide: Boolean, now: Long): Part {
        val where = """h.profile_id = ? AND s.account_id = ? AND s.type = 0 AND t.adult <= ? AND NOT EXISTS (
            SELECT 1 FROM saved_entry s2 CROSS JOIN history h2 ON h2.saved_entry_id = s2.id
            WHERE s2.title_id = s.title_id AND h2.profile_id = h.profile_id
            AND (h2.watched_at > h.watched_at OR (h2.watched_at = h.watched_at AND s2.id < s.id)))"""
        val part = Part(
            0, "history h CROSS JOIN saved_entry s ON s.id = h.saved_entry_id CROSS JOIN title t ON t.id = s.title_id",
            where, arrayOf(profile.value, account.value, filter.adultLimit), listOf("-h.watched_at", "t.id"),
            select = "0, -h.watched_at, t.id, t.id, NULL", guideUntil = guideOfTitle(), titleColumn = "t.id", savedColumn = null,
        )
        return if (onlyWithGuide) part.with("${guideOfTitle()} > ?", listOf(now)) else part
    }

    private fun guideOfTitle() = "coalesce((SELECT max(g.guide_until) FROM live g WHERE g.title_id = t.id AND g.scope = '$EVERY_SCOPE'), 0)"

    /** One row of a list. [title] is null for a favorite that is gone. */
    private class Entry(val key: PageKey, val title: Long?, val saved: Long?)

    /**
     * Up to [limit] rows after [after], or before it, the nearest one first. [after] null: from the start, or from the end.
     */
    private suspend fun Reader.entries(parts: List<Part>, after: PageKey?, backward: Boolean, limit: Int): List<Entry> {
        val found = mutableListOf<Entry>()
        val order = if (backward) parts.asReversed() else parts
        for (part in order) {
            if (after != null && (if (backward) part.index > after.scopeIndex else part.index < after.scopeIndex)) continue
            val limited = if (after != null && part.index == after.scopeIndex) {
                val (condition, values) = part.beside(after, backward)
                part.with(condition, values)
            } else {
                part
            }
            val direction = if (backward) " DESC" else ""
            found += query(
                "SELECT ${part.select} FROM ${limited.from} WHERE ${limited.where} ORDER BY ${part.key.joinToString { it + direction }} LIMIT ?",
                *limited.args, limit - found.size,
            ) { entry(part.index) }
            if (found.size >= limit) break
        }
        return found
    }

    private fun SQLiteStatement.entry(part: Int) = Entry(
        PageKey(part, getLong(0).toInt(), getLong(1), getLong(2)),
        title = if (isNull(3)) null else getLong(3),
        saved = if (isNull(4)) null else getLong(4),
    )

    /** The key of [title] in the list, or null if the list does not have it. A favorite that is gone has minus its saved entry. */
    private suspend fun Reader.keyOf(parts: List<Part>, title: TitleId): PageKey? {
        for (part in parts) {
            val column = if (title.value < 0) part.savedColumn ?: continue else part.titleColumn
            val found = query(
                "SELECT ${part.select} FROM ${part.from} WHERE ${part.where} AND $column = ? LIMIT 1",
                *part.args, abs(title.value),
            ) { entry(part.index) }.firstOrNull()
            if (found != null) return found.key
        }
        return null
    }

    private suspend fun Reader.count(parts: List<Part>): Int = parts.sumOf { part ->
        query("SELECT count(*) FROM ${part.from} WHERE ${part.where}", *part.args) { getLong(0).toInt() }.single()
    }

    private suspend fun Reader.unnamedSlots(filter: Filter, account: AccountId, list: ChannelList): Int {
        if (list !is ChannelList.InTopic || list.topic != Topic.SPORTS) return 0
        val keys = list.scopes.map { it.key }.toTypedArray()
        val sport = (list.chip as? Chip.OfSport)?.sport?.number?.toString()
        return query(
            """SELECT count(DISTINCT title_id) FROM live WHERE account_id = ? AND scope IN (${marks(keys.asList())})
               AND topic = ${Topic.UNNAMED_SLOT.number} AND adult <= ?${if (sport == null) "" else " AND chip = ?"}""",
            account.value, *keys, filter.adultLimit, *listOfNotNull(sport).toTypedArray(),
        ) { getLong(0).toInt() }.single()
    }

    // Chips

    /** The sports of today: those that channel names say and those of the programs until midnight. The most channels first. */
    private suspend fun Reader.sportChips(inScopes: String, scopeArgs: Array<Any>, now: Long): List<Chip> {
        val channels = mutableMapOf<Int, MutableSet<Long>>()
        suspend fun add(sql: String, vararg more: Any) {
            query(sql, *scopeArgs, *more) {
                channels.getOrPut(getLong(0).toInt()) { mutableSetOf() } += getLong(1)
            }
        }
        val sports = Topic.SPORTS.number
        add("SELECT CAST(l.chip AS INTEGER), l.title_id FROM live l WHERE $inScopes AND l.topic = $sports")
        val today = Instant.ofEpochSecond(now).atZone(zone()).toLocalDate().atStartOfDay(zone()).toEpochSecond()
        add(
            """SELECT CAST(l.chip AS INTEGER), l.title_id FROM live l WHERE $inScopes AND l.topic = ${Topic.EVENT_SLOT.number}
               AND l.event_start >= ? AND l.event_start < ?""",
            today, midnight(now),
        )
        for ((column, more) in listOf("l.guide_channel_id" to "", "l.fill_guide_channel_id" to "AND m.start >= l.fill_from")) {
            add(
                """SELECT m.sport, l.title_id FROM live l CROSS JOIN sport_program m ON m.guide_channel_id = $column
                   WHERE $inScopes AND l.topic = $sports AND m.stop > ? AND m.start < ? $more""",
                now, midnight(now),
            )
        }
        return channels.entries.sortedWith(compareByDescending<Map.Entry<Int, Set<Long>>> { it.value.size }.thenBy { it.key })
            .mapNotNull { (number, _) -> Sport.entries.find { it.number == number }?.let(Chip::OfSport) }
    }

    private suspend fun Reader.stateChips(inScopes: String, scopeArgs: Array<Any>): List<Chip> {
        val local = "$inScopes AND l.topic = ${Topic.LOCAL.number}"
        val channels = query("SELECT count(DISTINCT l.title_id) FROM live l WHERE $local", *scopeArgs) { getLong(0) }.single()
        if (channels < Tunables.STATE_CHIPS_FROM) return emptyList()
        return query("SELECT DISTINCT l.chip, s.name FROM live l CROSS JOIN state s ON s.code = l.chip WHERE $local", *scopeArgs) {
            Chip.State(CountryState(getText(0), getText(1)))
        }.sortedBy { sortKey(it.state.name) }
    }

    /** Only if the channels of the list are from two countries or more. */
    private suspend fun Reader.countryChips(inScopes: String, scopeArgs: Array<Any>, topic: Topic?): List<Chip> {
        val ofTopic = if (topic == null) "l.is_main = 1" else "l.topic = ${topic.number}"
        val countries = query(
            """SELECT t.country, count(DISTINCT l.title_id) AS channels FROM live l CROSS JOIN title t ON t.id = l.title_id
               WHERE $inScopes AND $ofTopic AND t.country IS NOT NULL GROUP BY t.country""",
            *scopeArgs,
        ) { getText(0) to getLong(1) }
        if (countries.size < 2) return emptyList()
        return countries.sortedWith(compareByDescending<Pair<String, Long>> { it.second }.thenBy { it.first }).map { Chip.OfCountry(it.first) }
    }

    // Rows of a page

    private suspend fun Reader.rows(filter: Filter, request: PageRequest, entries: List<Entry>): List<GridRow> {
        val ids = entries.mapNotNull { it.title }
        val titles = titles(ids)
        val listings = listings(ids)
        val favorites = favorites(filter.profile, ids)
        val guides = guides(ids)
        val states = states(guides.values.mapNotNull { it.state })
        val ofFavorites = request.list.list is ChannelList.Favorites
        return entries.map { entry ->
            val id = entry.title ?: return@map gone(entry.saved!!)
            val guide = guides[id]
            val channel = guide?.at(request.from)
            val card = card(titles.getValue(id), listings[id].orEmpty(), id in favorites).copy(savedEntry = entry.saved.takeIf { ofFavorites })
            GridRow(
                card,
                programs = channel?.let { programs(filter, it, request.from, request.to) }.orEmpty(),
                hasGuide = guide != null && guide.until > request.now,
                timesChecked = guide?.timesChecked ?: true,
                state = guide?.state?.takeIf { entry.key.topic == Topic.LOCAL.number }?.let { states[it] },
            )
        }
    }

    private class Title(val id: Long, val account: Long, val name: String, val number: Int?, val topic: Int?, val adult: Int,
                        val qualities: Int, val logo: String?, val fallbackLogo: String?)

    private suspend fun Reader.titles(ids: List<Long>): Map<Long, Title> = if (ids.isEmpty()) emptyMap() else query(
        "SELECT id, account_id, name, number, topic, adult, qualities, logo, fallback_logo FROM title WHERE id IN (${marks(ids)}) AND type = 0",
        *ids.toTypedArray(),
    ) {
        Title(getLong(0), getLong(1), getText(2), intOrNull(3), intOrNull(4), getLong(5).toInt(), getLong(6).toInt(), textOrNull(7), textOrNull(8))
    }.associateBy { it.id }

    /** A listing of a title with the name of the category that counts for it. */
    private class Listing(val title: Long, val listing: PlayableListing, val category: String)

    /** The listings of each title, the lowest number first. */
    private suspend fun Reader.listings(ids: List<Long>): Map<Long, List<Listing>> = if (ids.isEmpty()) emptyMap() else query(
        """SELECT l.title_id, l.id, l.provider_id, l.quality, l.raw_name, (SELECT c.name FROM listing_category lc
             CROSS JOIN category c ON c.id = lc.category_id WHERE lc.listing_id = l.id ORDER BY c.position, c.id LIMIT 1)
           FROM listing l WHERE l.title_id IN (${marks(ids)}) ORDER BY l.number IS NULL, l.number, l.id""",
        *ids.toTypedArray(),
    ) {
        Listing(
            getLong(0),
            PlayableListing(ListingId(getLong(1)), getLong(2), qualityOf(getLong(3).toInt()), getText(4)),
            textOrNull(5).orEmpty(),
        )
    }.groupBy { it.title }

    private suspend fun Reader.favorites(profile: ProfileId, ids: List<Long>): Set<Long> = if (ids.isEmpty()) emptySet() else query(
        """SELECT s.title_id FROM saved_entry s CROSS JOIN favorite f ON f.saved_entry_id = s.id
           WHERE s.title_id IN (${marks(ids)}) AND f.profile_id = ?""",
        *ids.toTypedArray(), profile.value,
    ) { getLong(0) }.toSet()

    private fun card(title: Title, listings: List<Listing>, isFavorite: Boolean) = ChannelCard(
        TitleId(title.id), title.number, title.name,
        LogoSource(AccountId(title.account), title.logo, title.fallbackLogo, letters(title.name)),
        // Bit n of qualities stands for the quality with the number n.
        qualityOf((Int.SIZE_BITS - 1 - title.qualities.countLeadingZeroBits()).coerceAtLeast(0)),
        listings.firstOrNull()?.category.orEmpty(), isFavorite, isGone = false, savedEntry = null,
        listings = listings.map { it.listing },
    )

    /** A favorite whose channel the provider no longer has, shown as it was last seen. */
    private suspend fun Reader.gone(saved: Long): GridRow {
        val card = query("SELECT account_id, name, picture FROM saved_entry WHERE id = ?", saved) {
            ChannelCard(
                TitleId(-saved), null, getText(1), LogoSource(AccountId(getLong(0)), textOrNull(2), null, letters(getText(1))),
                Quality.NONE, "", isFavorite = true, isGone = true, savedEntry = saved, listings = emptyList(),
            )
        }.single()
        return GridRow(card, emptyList(), hasGuide = false, timesChecked = true, state = null)
    }

    // Guide

    /** The guide columns of a channel. [state] is the code of the state under which Local lists it. */
    private class Guide(val main: Long?, val fill: Long?, val fillFrom: Long?, val until: Long, val state: String?, val timesChecked: Boolean) {
        /** The guide channel of a window that starts at [time]. */
        fun at(time: Long): Long? = if (fill != null && fillFrom != null && time >= fillFrom) fill else main
    }

    private suspend fun Reader.guides(ids: List<Long>): Map<Long, Guide> = if (ids.isEmpty()) emptyMap() else query(
        """SELECT l.title_id, l.guide_channel_id, l.fill_guide_channel_id, l.fill_from, l.guide_until,
             CASE WHEN l.topic = ${Topic.LOCAL.number} THEN l.chip END, coalesce(g.times_checked, 1)
           FROM live l LEFT JOIN channel_guide g ON g.title_id = l.title_id
           WHERE l.title_id IN (${marks(ids)}) AND l.scope = '$EVERY_SCOPE' ORDER BY l.topic = ${Topic.LOCAL.number}""",
        *ids.toTypedArray(),
    ) {
        getLong(0) to Guide(longOrNull(1), longOrNull(2), longOrNull(3), getLong(4), textOrNull(5), getBoolean(6))
    }.toMap()  // The LOCAL row comes last, so it wins and brings the state.

    private suspend fun Reader.states(codes: List<String>): Map<String, String> = if (codes.isEmpty()) emptyMap() else query(
        "SELECT code, name FROM state WHERE code IN (${marks(codes)})", *codes.toTypedArray(),
    ) { getText(0) to getText(1) }.toMap()

    /** The programs of one guide channel that overlap the time from [from] to [to], by start. */
    private suspend fun Reader.programs(filter: Filter, channel: Long, from: Long, to: Long, limit: Int = -1): List<GridProgram> = query(
        // No program is longer than LONGEST_PROGRAM, so the end of the window also limits the end of a program.
        """SELECT p.start, p.stop, n.name, d.text, p.genre, p.is_match, p.adult, p.age FROM program p
           CROSS JOIN program_title n ON n.id = p.title_id LEFT JOIN program_description d ON d.id = p.description_id
           WHERE p.guide_channel_id = ? AND p.stop > ? AND p.stop < ? AND p.start < ? ORDER BY p.stop LIMIT ?""",
        channel, from, to + Tunables.LONGEST_PROGRAM.inWholeSeconds, to, limit,
    ) {
        val age = intOrNull(7)
        val locked = (getBoolean(6) && !filter.showsAdult) || (age != null && filter.ageLimit != null && age > filter.ageLimit)
        GridProgram(
            getLong(0), getLong(1),
            name = getText(2).takeUnless { locked },
            description = textOrNull(3).takeUnless { locked },
            genre = textOrNull(4).takeUnless { locked },
            isMatch = getBoolean(5), locked = locked,
        )
    }

    // Database

    private fun midnight(now: Long): Long =
        Instant.ofEpochSecond(now).atZone(zone()).toLocalDate().plusDays(1).atStartOfDay(zone()).toEpochSecond()

    /** Reads again after each change of [tables], and never while the last read still runs. */
    private fun <T> watch(vararg tables: String, block: suspend Reader.() -> T): Flow<T> =
        database.invalidationTracker.createFlow(*tables).conflate().map { read(block) }.flowOn(display)

    private suspend fun <T> read(block: suspend Reader.() -> T): T = withContext(display) {
        database.withReadTransaction { block(Reader(database)) }
    }

    /** The reading side of one transaction. */
    private class Reader(private val database: AppDatabase) {
        suspend fun <T> query(sql: String, vararg args: Any, row: SQLiteStatement.() -> T): List<T> =
            database.useReaderConnection { connection ->
                connection.usePrepared(sql) { statement ->
                    args.forEachIndexed { index, value ->
                        if (value is Number) statement.bindLong(index + 1, value.toLong()) else statement.bindText(index + 1, value.toString())
                    }
                    buildList { while (statement.step()) add(statement.row()) }
                }
            }
    }
}

private val Filter.adultLimit: Int get() = if (showsAdult) 1 else 0

private fun marks(values: List<*>) = values.joinToString { "?" }

private fun SQLiteStatement.intOrNull(column: Int) = if (isNull(column)) null else getLong(column).toInt()

private fun SQLiteStatement.longOrNull(column: Int) = if (isNull(column)) null else getLong(column)

private fun SQLiteStatement.textOrNull(column: Int) = if (isNull(column)) null else getText(column)

private fun qualityOf(number: Int) = Quality.entries.first { it.number == number }

private fun scopeOf(key: String): Scope = when {
    key.startsWith("c:") -> Scope.Country(key.drop(2))
    key.startsWith("a:") -> Scope.Area(key.drop(2))
    else -> Scope.Everything
}

private val WORDS = Regex("[^\\p{L}\\p{N}]+")

/** The first letters of the first two words of [name], or the first two letters of a one-word name, in capitals. */
internal fun letters(name: String): String {
    val words = name.split(WORDS).filter { it.isNotEmpty() }
    val letters = if (words.size > 1) "${words[0].first()}${words[1].first()}" else words.firstOrNull()?.take(2).orEmpty()
    return letters.uppercase()
}
