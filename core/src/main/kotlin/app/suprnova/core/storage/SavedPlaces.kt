package app.suprnova.core.storage

import app.suprnova.core.catalog.sortKey

/** What a mark of the user keeps of a listing. */
internal fun ListingRow.asSavedEntry(id: Long = 0) = SavedEntryRow(
    id = id, accountId = accountId, type = type, providerId = providerId, rawName = rawName, name = name, year = year,
    country = country, feed = feed, guideId = guideId, iptvOrgChannel = iptvOrgChannel, tmdbId = tmdbId, added = added,
    picture = picture, titleId = titleId,
)

/**
 * Finds the title of each saved channel after the titles have changed (DEC-21). It reads titles and listings from the
 * database, so they must be written before. A wrong title is worse than none: whatever is not clear leaves the entry without one.
 */
internal class SavedPlaces(private val dao: TitleDao) {
    /** Returns how many entries have no title. */
    suspend fun update(account: Long): Int = dao.savedChannels(account).count { saved ->
        val placed = place(saved)
        if (placed != saved) dao.updateSaved(placed)
        placed.titleId == null
    }

    private suspend fun place(saved: SavedEntryRow): SavedEntryRow {
        listingOf(saved)?.let { return it.asSavedEntry(saved.id) }
        titleOfChannel(saved)?.let { return withStandIn(saved, it) }
        titleOfStandIn(saved)?.let { return saved.copy(titleId = it.id) }
        titleOfName(saved)?.let { return withStandIn(saved, it) }
        return saved.copy(titleId = null)
    }

    // Step 1. Providers also give the ID of an old channel to a new one, so the listing must still be the same channel.
    private suspend fun listingOf(saved: SavedEntryRow): ListingRow? =
        dao.listingWithTitle(saved.accountId, saved.providerId)?.takeIf { now ->
            now.rawName == saved.rawName ||
                (now.name == saved.name && now.country == saved.country) ||
                (!saved.guideId.isNullOrEmpty() && now.guideId == saved.guideId && now.feed == saved.feed)
        }

    // Step 2.
    private suspend fun titleOfChannel(saved: SavedEntryRow): TitleRow? =
        saved.iptvOrgChannel?.let { dao.titlesOfChannel(saved.accountId, it, saved.feed).singleOrNull() }

    // Step 3.
    private suspend fun titleOfStandIn(saved: SavedEntryRow): TitleRow? =
        saved.standInId?.let { dao.savedEntry(it) }?.let { listingOf(it)?.titleId }?.let { dao.title(it) }?.takeIf { mayBe(saved, it) }

    // Step 4.
    private suspend fun titleOfName(saved: SavedEntryRow): TitleRow? =
        dao.titlesOfName(saved.accountId, sortKey(saved.name), saved.name, saved.country, saved.feed).singleOrNull()?.takeIf { mayBe(saved, it) }

    /** False if the title is known to be another channel. */
    private fun mayBe(saved: SavedEntryRow, title: TitleRow): Boolean =
        saved.iptvOrgChannel == null || title.iptvOrgChannel == null || saved.iptvOrgChannel == title.iptvOrgChannel

    /** The stand-in finds [title] again when nothing else of [saved] fits any more. */
    private suspend fun withStandIn(saved: SavedEntryRow, title: TitleRow): SavedEntryRow {
        val listings = dao.listingsOf(title.id)
        // The own listing got a new name but is in this title, so it is still the same channel and needs no stand-in.
        listings.find { it.providerId == saved.providerId }?.let { return it.asSavedEntry(saved.id) }
        val standIn = listings.first()
        val id = dao.savedEntryOf(saved.accountId, standIn.providerId) ?: dao.insertSaved(standIn.asSavedEntry())
        return saved.copy(titleId = title.id, standInId = id)
    }
}
