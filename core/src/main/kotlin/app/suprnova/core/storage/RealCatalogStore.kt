package app.suprnova.core.storage

import app.suprnova.core.catalog.Genre
import app.suprnova.core.catalog.MovieGenres
import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.catalog.MovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.HostPurpose
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.slf4j.LoggerFactory

/** `listing.genres`: one bit for each genre. */
internal fun bitsOf(genres: Set<Genre>): Int = genres.fold(0) { bits, genre -> bits or (1 shl genre.number) }

/**
 * Stores the provider's lists. It writes only what differs from the stored rows, and an entry leaves only after two finished
 * reads lacked it, the second one at least [Tunables.SECOND_READ_AFTER] after the first.
 *
 * While a list is read whole, an entry is in exactly the categories that it names. While it is read category by category,
 * a link also goes only by the two reads of [finishRead]: a category that the provider refuses must keep its entries.
 *
 * @param store the thread for writing
 * @param now the time in UTC seconds
 */
class RealCatalogStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val titles: MovieTitles,
    private val languages: MovieLanguages,
    private val genres: MovieGenres,
    private val store: CoroutineDispatcher,
    private val now: () -> Long,
) : CatalogStore {
    private val dao = database.catalogDao()

    override suspend fun saveCategories(account: AccountId, type: ListType, categories: List<CategoryEntry>): Written<Unit> =
        withContext(store) {
            // An empty answer changes nothing (DEC-17).
            if (categories.isEmpty()) return@withContext Written.Ok(Unit)
            log.debug("Saving {} categories of type {}", categories.size, type)
            database.write(cleanup) {
                val stored = dao.categories(account.value, type.number).associateBy { it.providerId }
                val listed = categories.associateBy { it.providerId }.values.mapIndexed { position, entry ->
                    CategoryRow(
                        id = stored[entry.providerId]?.id ?: 0, accountId = account.value, type = type.number,
                        providerId = entry.providerId, name = entry.name, position = position, adult = isAdult(type, entry.name),
                    )
                }
                listed.filter { it.id == 0L }.forEach { dao.insertCategory(it) }
                val gone = (stored - listed.mapTo(mutableSetOf()) { it.providerId }).values.map { it.copy(position = NOT_LISTED) }
                val byId = stored.values.associateBy { it.id }
                dao.updateCategories((listed.filter { it.id != 0L } + gone).filter { it != byId[it.id] })
                dao.deleteUnusedCategories(account.value, type.number, NOT_LISTED)
            }
        }

    override suspend fun saveEntries(account: AccountId, type: ListType, batch: List<ProviderEntry>): Written<SaveCount> =
        withContext(store) {
            // An ID that comes twice counts with its later entry.
            val entries = batch.associateBy { it.id }.values
            var total = SaveCount(0, 0, 0)
            for (group in groups(entries)) {
                when (val written = database.write(cleanup) { saveGroup(account.value, type, group) }) {
                    is Written.Ok -> written.value.let { total = SaveCount(total.new + it.new, total.changed + it.changed, total.same + it.same) }
                    Written.StorageFull -> return@withContext Written.StorageFull
                }
            }
            log.debug("Saved entries of type {}: {} new, {} changed, {} same", type, total.new, total.changed, total.same)
            Written.Ok(total)
        }

    /** Channels keep 0, because the sorting marks adult channels itself. */
    private fun isAdult(type: ListType, category: String) = type != ListType.LIVE && titles.isAdultCategory(category)

    /** Groups of entries that write about [Tunables.BATCH] rows at most: the entry and one row for each of its categories. */
    private fun groups(entries: Collection<ProviderEntry>): List<List<ProviderEntry>> {
        val groups = mutableListOf<MutableList<ProviderEntry>>()
        var free = 0
        for (entry in entries) {
            val rows = 1 + entry.categories.size
            if (rows > free) {
                groups += mutableListOf<ProviderEntry>()
                free = Tunables.BATCH
            }
            groups.last() += entry
            free -= rows
        }
        return groups
    }

    private suspend fun saveGroup(account: Long, type: ListType, group: List<ProviderEntry>): SaveCount {
        val stored = dao.listings(account, type.number, group.map { it.id }).associateBy { it.providerId }
        val categories = dao.categories(account, type.number)
        val categoryNames = categories.associate { it.providerId to it.name }
        val changed = mutableListOf<ListingRow>()
        val ids = HashMap<Long, Long>()
        val outdated = mutableListOf<Long>()
        val new = mutableListOf<ListingRow>()
        // The movies that are written and were stored before. Their genres are written new.
        val rewritten = mutableListOf<Pair<Long, ListingRow>>()
        for (entry in group) {
            val old = stored[entry.id]
            val language = if (type == ListType.MOVIE) languageOf(entry, categoryNames) else MovieLanguages.NOT_STATED
            val bits = if (type == ListType.MOVIE) genresOf(entry, categoryNames) else 0
            val row = rowOf(account, type, entry, old).copy(language = language, genres = bits)
            if (old == null) {
                new += row
            } else {
                // The same fingerprint is the same entry (DEC-17). Language and genres also count, because the category or the rules may be new.
                if (old.fingerprint != entry.fingerprint || old.language != language || old.genres != bits) {
                    changed += row
                    if (type == ListType.MOVIE) rewritten += old.id to row
                }
                if (type == ListType.MOVIE && old.fingerprint != entry.fingerprint) outdated += old.id
                ids[entry.id] = old.id
            }
        }
        // One call for all, because a call for each row took most of the time of a first load.
        dao.insertListings(new).forEachIndexed { index, id -> ids[new[index].providerId] = id }
        dao.updateListings(changed)
        dao.deleteDetails(outdated)
        dao.deleteGenres(rewritten.map { it.first })
        val written = rewritten + if (type == ListType.MOVIE) new.map { ids.getValue(it.providerId) to it } else emptyList()
        dao.insertGenres(written.flatMap { (id, row) -> genreRows(id, row) })
        val relinked = saveLinks(account, type, group, ids, categories)
        saveHosts(account, group.filter { stored[it.id]?.picture != it.picture })

        val differs = changed.mapTo(mutableSetOf()) { it.providerId }
        relinked.forEach { id -> if (id in stored) differs += id }
        val channelsChanged = when (type) {
            ListType.LIVE -> new.isNotEmpty() || differs.isNotEmpty()
            // saveListState marks the channels when the first series list is complete.
            ListType.SERIES, ListType.MOVIE -> false
        }
        if (channelsChanged) dao.markChannelsChanged(account)
        return SaveCount(new.size, differs.size, group.size - new.size - differs.size)
    }

    /** By the mark of the name and the name of the first category. */
    private fun languageOf(entry: ProviderEntry, categoryNames: Map<String, String>): String =
        languages.of(titles.cut(entry.name).mark, categoryOf(entry, categoryNames))

    /** The bits of the genres that the name of the first category gives. */
    private fun genresOf(entry: ProviderEntry, categoryNames: Map<String, String>): Int =
        bitsOf(genres.of(categoryOf(entry, categoryNames)))

    /** The name of the first category. A category that only the entry names has its ID as its name. */
    private fun categoryOf(entry: ProviderEntry, categoryNames: Map<String, String>): String {
        val category = entry.categories.firstOrNull().orEmpty()
        return categoryNames[category] ?: category
    }

    private fun genreRows(id: Long, row: ListingRow): List<MovieGenreRow> =
        Genre.entries.filter { row.genres and (1 shl it.number) != 0 }
            .map { MovieGenreRow(id, it.number, row.accountId, row.language, row.added ?: 0) }

    /** The columns that the sorting fills stay. Only the two names start again as the raw name (T29 cleans them). */
    private fun rowOf(account: Long, type: ListType, entry: ProviderEntry, old: ListingRow?): ListingRow {
        val row = old ?: ListingRow(
            accountId = account, type = type.number, providerId = entry.id, fingerprint = entry.fingerprint,
            rawName = entry.name, name = entry.name, sortKey = entry.name.lowercase(),
        )
        return row.copy(
            fingerprint = entry.fingerprint, rawName = entry.name, name = entry.name, sortKey = entry.name.lowercase(),
            number = entry.number, picture = entry.picture,
            // 0 puts a movie without the time at the end of "newest first".
            added = if (type == ListType.MOVIE) entry.added ?: 0 else entry.added,
            providerAdult = if (entry.adult == AdultField.MISSING) row.providerAdult else entry.adult == AdultField.YES,
            guideId = entry.guideId, isRadio = entry.isRadio, catchUpDays = entry.catchUpDays, year = entry.year,
            tmdbId = entry.tmdbId, rating = entry.rating, genre = entry.genre, extension = entry.extension,
        )
    }

    /** Puts each entry into the categories that it names. Returns the provider IDs of the entries that got other categories. */
    private suspend fun saveLinks(
        account: Long, type: ListType, group: List<ProviderEntry>, ids: Map<Long, Long>, stored: List<CategoryRow>,
    ): Set<Long> {
        val categories = stored.associate { it.providerId to it.id }.toMutableMap()
        for (providerId in group.flatMapTo(mutableSetOf()) { it.categories } - categories.keys) {
            // A category that only an entry names gets its ID as its name.
            val row = CategoryRow(
                accountId = account, type = type.number, providerId = providerId, name = providerId, position = NOT_LISTED,
                adult = isAdult(type, providerId),
            )
            categories[providerId] = dao.insertCategory(row)
        }
        val linked = dao.links(ids.values.toList()).groupBy { it.listingId }
        val byCategory = dao.listState(account, type.number)?.byCategorySince != null
        val new = mutableListOf<ListingCategoryRow>()
        val back = mutableListOf<ListingCategoryRow>()
        val left = mutableListOf<ListingCategoryRow>()
        val relinked = mutableSetOf<Long>()
        for (entry in group) {
            val listing = ids.getValue(entry.id)
            val old = linked[listing].orEmpty()
            val named = entry.categories.mapTo(mutableSetOf()) { categories.getValue(it) }
            val added = (named - old.mapTo(mutableSetOf()) { it.categoryId }).map { ListingCategoryRow(listing, it) }
            val removed = if (byCategory) emptyList() else old.filter { it.categoryId !in named }
            new += added
            left += removed
            back += old.filter { it.categoryId in named && it.missingSince != null }.map { it.copy(missingSince = null) }
            if (added.isNotEmpty() || removed.isNotEmpty()) relinked += entry.id
        }
        dao.insertLinks(new)
        dao.updateLinks(back)
        dao.deleteLinks(left)
        return relinked
    }

    /** An address on the provider's own server has a mark in place of its host. */
    private suspend fun saveHosts(account: Long, entries: List<ProviderEntry>) {
        val hosts = entries.mapNotNullTo(mutableSetOf()) { it.picture?.toHttpUrlOrNull()?.host }
        // The mark of an own server is not a host, but it parses as one.
        hosts.remove(SERVER_MARK)
        dao.insertNewHosts(hosts.map { HostRow(it, HostPurpose.PICTURE.number, account, now()) })
    }

    override suspend fun finishRead(account: AccountId, type: ListType, category: String?, ids: LongArray): Written<Int> =
        withContext(store) {
            // An empty answer and a passed over category delete nothing (DEC-17).
            if (ids.isEmpty()) return@withContext Written.Ok(0)
            val read = ids.sortedArray()
            val time = now()
            val marks = mutableListOf<ListingCategoryRow>()
            val due = mutableListOf<ListingCategoryRow>()
            for (stored in dao.linksOfList(account.value, type.number, category, NOT_LISTED)) {
                val since = stored.link.missingSince
                if (read.binarySearch(stored.providerId) >= 0) {
                    // Also for an entry that saveEntries never got, because it has no name.
                    if (since != null) marks += stored.link.copy(missingSince = null)
                } else if (since == null) {
                    marks += stored.link.copy(missingSince = time)
                } else if (isDue(since, time)) {
                    due += stored.link
                }
            }
            for (group in marks.chunked(Tunables.BATCH)) {
                if (database.write(cleanup) { dao.updateLinks(group) } is Written.StorageFull) return@withContext Written.StorageFull
            }
            var deleted = 0
            for (group in due.chunked(Tunables.DELETE_GROUP)) {
                when (val written = database.write(cleanup) { remove(account.value, type, group) }) {
                    is Written.Ok -> deleted += written.value
                    Written.StorageFull -> return@withContext Written.StorageFull
                }
            }
            val unused = database.write(cleanup) { dao.deleteUnusedCategories(account.value, type.number, NOT_LISTED) }
            if (unused is Written.StorageFull) return@withContext Written.StorageFull
            log.debug("Read of type {} finished: {} marks changed, {} entries deleted", type, marks.size, deleted)
            Written.Ok(deleted)
        }

    /** Deletes [links], then the entries and titles that have nothing left. Returns the number of entries deleted. */
    private suspend fun remove(account: Long, type: ListType, links: List<ListingCategoryRow>): Int {
        dao.deleteLinks(links)
        val orphans = dao.withoutCategory(links.map { it.listingId })
        dao.deleteListings(orphans.map { it.id })
        dao.deleteTitlesWithoutListing(orphans.mapNotNull { it.titleId })
        if (type == ListType.LIVE) dao.markChannelsChanged(account)
        return orphans.size
    }

    private fun isDue(missingSince: Long, time: Long) = time - missingSince >= Tunables.SECOND_READ_AFTER.inWholeSeconds

    override suspend fun listState(account: AccountId, type: ListType): ListState = withContext(store) {
        dao.listState(account.value, type.number)
            ?.let { ListState(it.byCategorySince, it.failuresInARow, it.firstReadChecked, it.lastComplete, it.emptySince) }
            ?: ListState(null, 0, false, null, null)
    }

    override suspend fun saveListState(account: AccountId, type: ListType, state: ListState): Written<Unit> = withContext(store) {
        database.write(cleanup) {
            val row = ListStateRow(
                account.value, type.number, state.byCategorySince, state.failuresInARow, state.firstReadChecked,
                state.lastComplete, state.emptySince,
            )
            val old = dao.listState(account.value, type.number)
            // The 24/7 rule needs the series titles. The first sorting may run while they still arrive.
            if (type == ListType.SERIES && state.lastComplete != null && old?.lastComplete == null && dao.hasListings(account.value, type.number)) {
                dao.markChannelsChanged(account.value)
            }
            when (old) {
                null -> dao.insertListState(row)
                row -> Unit
                else -> dao.updateListState(
                    account.value, type.number, state.byCategorySince, state.failuresInARow, state.firstReadChecked,
                    state.lastComplete, state.emptySince,
                )
            }
        }
    }

    override suspend fun categoryToCheck(account: AccountId, type: ListType, ids: LongArray): String? = withContext(store) {
        val read = ids.sortedArray()
        val links = dao.linksOfList(account.value, type.number, null, NOT_LISTED)
        // Only a category of the provider's category list can be read.
        val listed = dao.categories(account.value, type.number).filter { it.position != NOT_LISTED }.map { it.providerId }
        if (!listState(account, type).firstReadChecked) {
            val entries = links.filter { read.binarySearch(it.providerId) >= 0 }.groupingBy { it.category }.eachCount()
            listed.firstOrNull { it !in entries } ?: listed.maxByOrNull { entries.getValue(it) }
        } else {
            val time = now()
            val losses = links
                .filter { link -> link.link.missingSince?.let { isDue(it, time) } == true && read.binarySearch(link.providerId) < 0 }
                .groupingBy { it.category }.eachCount()
            listed.filter { it in losses }.maxByOrNull { losses.getValue(it) }
        }
    }

    override suspend fun categories(account: AccountId, type: ListType): List<CategoryEntry> = withContext(store) {
        dao.categories(account.value, type.number).filter { it.position != NOT_LISTED }.map { CategoryEntry(it.providerId, it.name) }
    }

    override suspend fun counts(account: AccountId): Map<ListType, Int> = withContext(store) {
        val counts = dao.counts(account.value)
        ListType.entries.filter { it.number in counts }.associateWith { counts.getValue(it.number) }
    }

    private companion object {
        const val SERVER_MARK = "{server}"
        val log = LoggerFactory.getLogger("storage")
    }
}
