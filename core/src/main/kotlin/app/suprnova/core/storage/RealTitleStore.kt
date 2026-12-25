package app.suprnova.core.storage

import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.certainChannel
import app.suprnova.core.catalog.cleanName
import app.suprnova.core.catalog.sortKey
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.slf4j.LoggerFactory

/**
 * Stores the result of a sorting. It calculates all rows again and writes only what differs from the stored ones. An
 * interrupted sorting stays due, and the next one completes it.
 *
 * @param store the thread for writing
 * @param now the time in UTC seconds
 * @param areas gives the countries of each area
 */
class RealTitleStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val store: CoroutineDispatcher,
    private val now: () -> Long,
    private val areas: () -> Map<String, Set<String>>,
) : TitleStore {
    private val dao = database.titleDao()
    private val savedPlaces = SavedPlaces(dao)

    override suspend fun rawChannels(account: AccountId): List<RawChannel> = withContext(store) {
        dao.rawChannels(account.value).map {
            RawChannel(ListingId(it.id), it.rawName, it.category.orEmpty(), it.number, it.guideId, it.isRadio, it.providerAdult)
        }
    }

    override suspend fun seriesTitles(account: AccountId): List<SeriesTitle> = withContext(store) {
        dao.series(account.value).map { SeriesTitle(it.rawName, it.genre) }
    }

    override suspend fun sortingDue(account: AccountId, basis: SortBasis): Boolean = withContext(store) {
        val last = dao.lastSorting(account.value) ?: return@withContext false
        val due = last.channelsChanged || SortBasis(last.rulesVersion, last.referenceVersion) != basis
        log.debug("Sorting due: {}, channels changed: {}", due, last.channelsChanged)
        due
    }

    override suspend fun saveChannels(
        account: AccountId, basis: SortBasis, sorted: List<SortedChannel>, titles: List<ChannelTitle>,
    ): Written<Unit> = withContext(store) {
        log.info("Saving {} titles of {} channels", titles.size, sorted.size)
        val result = saveAll(account.value, basis, sorted, titles)
        log.info("Titles saved: {}", result is Written.Ok)
        result
    }

    private suspend fun saveAll(account: Long, basis: SortBasis, sorted: List<SortedChannel>, titles: List<ChannelTitle>): Written<Unit> {
        val channels = sorted.associateBy { it.clean.raw.listing }
        val oldTitles = dao.titlesOfListings(account).associate { ListingId(it.id) to it.titleId }
        val ids = when (val written = prepare(account, sorted, keptIds(titles, oldTitles))) {
            is Written.Ok -> written.value
            Written.StorageFull -> return Written.StorageFull
        }
        val liveRows = LiveRows(titles.map { it.from }, areas())
        val planned = titles.zip(ids) { title, id -> PlannedTitle(id, title, title.listings.map(channels::getValue)) }
        for (batch in batches(planned, liveRows)) {
            if (database.write(cleanup) { saveBatch(account, batch, liveRows) } is Written.StorageFull) return Written.StorageFull
        }
        if (removeOld(account, ids, oldTitles.keys - planned.flatMap { it.title.listings }.toSet()) is Written.StorageFull) return Written.StorageFull
        return database.write(cleanup) {
            log.debug("Saved entries without a title: {}", savedPlaces.update(account))
            dao.saveSorting(account, basis.rulesVersion, basis.referenceVersion)
        }
    }

    /** @param listings those of [title], the lowest number first */
    private class PlannedTitle(val id: Long, val title: ChannelTitle, val listings: List<SortedChannel>)

    /**
     * For each title the ID that one of its listings had, the oldest if there are several, or null. If a title was split,
     * the first part keeps the ID.
     */
    private fun keptIds(titles: List<ChannelTitle>, oldTitles: Map<ListingId, Long>): List<Long?> {
        val taken = mutableSetOf<Long>()
        return titles.map { title -> title.listings.mapNotNull { oldTitles[it] }.filter { it !in taken }.minOrNull()?.also { taken += it } }
    }

    /** Writes what the titles need first: names of states, hosts of logos and the range of numbers. Returns [kept] with new IDs in the gaps. */
    private suspend fun prepare(account: Long, sorted: List<SortedChannel>, kept: List<Long?>): Written<List<Long>> = database.write(cleanup) {
        saveStates(sorted)
        saveLogoHosts(account, sorted)
        var next = reserveNumbers(account, kept.count { it == null })
        kept.map { it ?: ((account shl 44) or (LIVE.toLong() shl 40) or next++) }
    }

    private suspend fun saveStates(sorted: List<SortedChannel>) {
        val stored = dao.states().associateBy { it.code }
        val (known, new) = sorted.flatMap { it.states }.distinctBy { it.code }.map { StateRow(it.code, it.name) }.partition { it.code in stored }
        dao.insertStates(new)
        dao.updateStates(known.filter { it != stored[it.code] })
    }

    private suspend fun saveLogoHosts(account: Long, sorted: List<SortedChannel>) {
        val hosts = sorted.mapNotNullTo(mutableSetOf()) { it.logo?.toHttpUrlOrNull()?.host }
        dao.insertNewHosts(hosts.map { HostRow(it, HostPurpose.PICTURE.number, account, now()) })
    }

    /** Returns the first of [count] numbers that no title had before. */
    private suspend fun reserveNumbers(account: Long, count: Int): Long {
        val stored = dao.nextNumber(account)
        val first = stored ?: 1
        if (count == 0) return first
        val range = IdRangeRow(account, LIVE, first + count)
        if (stored == null) dao.insertRange(range) else dao.updateRange(range)
        return first
    }

    /** Groups of titles that write at most [Tunables.BATCH] rows. A changed row of `live` counts twice: one goes, one comes. */
    private fun batches(titles: List<PlannedTitle>, liveRows: LiveRows): List<List<PlannedTitle>> {
        val batches = mutableListOf<MutableList<PlannedTitle>>()
        var free = 0
        for (title in titles) {
            val rows = 1 + title.listings.size + 2 * liveRows.count(title.title.from)
            if (rows > free) {
                batches += mutableListOf<PlannedTitle>()
                free = Tunables.BATCH
            }
            batches.last() += title
            free -= rows
        }
        return batches
    }

    private suspend fun saveBatch(account: Long, batch: List<PlannedTitle>, liveRows: LiveRows) {
        val ids = batch.map { it.id }
        val listings = dao.listings(batch.flatMap { title -> title.title.listings.map { it.value } }).associateBy { ListingId(it.sorted.id) }
        val titles = batch.map { titleRow(account, it, listings) }
        saveTitles(ids, titles)
        val sorted = batch.zip(titles).flatMap { (planned, title) -> planned.listings.map { sortedListing(it, title) } }
        dao.updateListings(sorted.filter { it != listings[ListingId(it.id)]?.sorted })
        val guides = dao.guides(ids).associateBy { it.titleId }
        val live = batch.zip(titles).flatMap { (planned, title) ->
            liveRows.of(title, planned.title.from, listings[planned.title.listings.first()]?.category, guides[title.id])
        }
        saveLive(ids, live)
        log.debug("Batch of {} titles saved", batch.size)
    }

    private suspend fun saveTitles(ids: List<Long>, titles: List<TitleRow>) {
        val stored = dao.titles(ids).associateBy { it.id }
        val (known, new) = titles.partition { it.id in stored }
        dao.insertTitles(new)
        dao.updateTitles(known.filter { it != stored[it.id] })
    }

    private suspend fun saveLive(titles: List<Long>, rows: List<LiveRow>) {
        val stored = dao.live(titles).associateBy { it.copy(id = 0) }
        dao.deleteLive((stored - rows.toSet()).values.map { it.id })
        dao.insertLive(rows - stored.keys)
    }

    /** Topic, states and theme come from the listing with the lowest number. One adult listing makes the title adult. */
    private fun titleRow(account: Long, planned: PlannedTitle, stored: Map<ListingId, StoredListing>): TitleRow {
        val from = planned.title.from
        // Another listing can have the certain match, if the first one joined it by its name only.
        val matched = planned.listings.firstOrNull { it.certainChannel != null }
        return TitleRow(
            id = planned.id, accountId = account, type = LIVE, name = planned.title.name, sortKey = planned.title.sortKey,
            country = from.clean.country, area = from.clean.area, iptvOrgChannel = matched?.certainChannel, feed = from.clean.feed.key,
            number = from.clean.raw.number, topic = from.topic.number, theme = from.theme, alwaysOnTopic = from.alwaysOnTopic?.number,
            states = from.states.joinToString(";") { it.code }.ifEmpty { null },
            qualities = planned.listings.fold(0) { bits, listing -> bits or (1 shl listing.clean.quality.number) },
            adult = planned.listings.any { it.adult }, kids = matched?.kids ?: false,
            logo = planned.title.listings.firstNotNullOfOrNull { stored[it]?.picture }, fallbackLogo = matched?.logo,
        )
    }

    /** The listing gets the iptv-org channel of its title, so that a favorite of it is found by this channel later. */
    private fun sortedListing(channel: SortedChannel, title: TitleRow): SortedListing {
        val clean = channel.clean
        return SortedListing(
            id = clean.raw.listing.value, titleId = title.id, name = clean.cleanName, sortKey = sortKey(clean.cleanName),
            quality = clean.quality.number, country = clean.country, area = clean.area, feed = clean.feed.key,
            iptvOrgChannel = title.iptvOrgChannel, slot = clean.slot.number, eventStart = clean.eventStart,
        )
    }

    /** Takes [listings], such as a listing that is a separator now, out of their titles, and deletes all titles except [ids]. */
    private suspend fun removeOld(account: Long, ids: List<Long>, listings: Set<ListingId>): Written<Unit> {
        for (group in listings.map { it.value }.chunked(Tunables.BATCH)) {
            if (database.write(cleanup) { dao.removeFromTitles(group) } is Written.StorageFull) return Written.StorageFull
        }
        val gone = dao.titleIds(account) - ids.toSet()
        log.debug("Deleting {} titles without a listing", gone.size)
        for (group in gone.chunked(Tunables.DELETE_GROUP)) {
            if (database.write(cleanup) { dao.deleteTitles(group) } is Written.StorageFull) return Written.StorageFull
        }
        return Written.Ok(Unit)
    }

    private companion object {
        val LIVE = ListType.LIVE.number
        val log = LoggerFactory.getLogger("storage")
    }
}
