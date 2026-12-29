package app.suprnova.core.storage

import androidx.room3.withReadTransaction
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.slf4j.LoggerFactory

/**
 * Stores profiles, favorites and recently watched channels. A favorite and a history entry point to a saved entry, which
 * keeps what is known about a channel, so they outlive the channel (DEC-21).
 *
 * @param display the thread for reads and for the user's changes
 */
class RealUserStore(
    private val database: AppDatabase,
    private val cleanup: Cleanup,
    private val display: CoroutineDispatcher,
) : UserStore {
    private val dao = database.userDao()
    private val titles = database.titleDao()

    override suspend fun createOwner(): Written<ProfileId> = write {
        val id = dao.profileOfType(ProfileType.OWNER.number)
            ?: dao.insertProfile(ProfileRow(type = ProfileType.OWNER.number, name = "", avatarSeed = 0))
        ProfileId(id)
    }

    override suspend fun addFavorite(profile: ProfileId, title: TitleId): Written<Unit> = write {
        if (dao.favorites(profile.value).any { it.titleId == title.value }) return@write
        val listing = listingOf(title) ?: return@write
        val entry = save(listing)
        val position = (dao.lastPosition(profile.value) ?: -1) + 1
        dao.saveFavorite(FavoriteRow(profile.value, entry, position))
    }

    override suspend fun removeFavorite(profile: ProfileId, title: TitleId): Written<Unit> =
        write { dao.deleteFavoritesOfTitle(profile.value, title.value) }

    override suspend fun removeGoneFavorite(profile: ProfileId, savedEntry: Long): Written<Unit> =
        write { dao.deleteFavorite(profile.value, savedEntry) }

    override suspend fun moveFavorites(profile: ProfileId, moves: List<FavoriteMove>): Written<Unit> = write {
        val order = dao.favorites(profile.value).toMutableList()
        moves.forEach { order.move(it) }
        dao.updateFavorites(order.mapIndexed { position, it -> FavoriteRow(profile.value, it.savedEntryId, position) })
    }

    // Entries that show as one title move together. Otherwise a hidden one could take the place of the moved row in the list.
    private fun MutableList<SavedFavorite>.move(move: FavoriteMove) {
        val moved = find { it.savedEntryId == move.savedEntry } ?: return
        val block = filter { it == moved || (moved.titleId != null && it.titleId == moved.titleId) }
        if (block.any { it.savedEntryId == move.neighbor } || none { it.savedEntryId == move.neighbor }) return
        removeAll(block)
        val neighbor = indexOfFirst { it.savedEntryId == move.neighbor }
        addAll(if (move.above) neighbor else neighbor + 1, block)
    }

    override suspend fun watched(profile: ProfileId, title: TitleId, at: Long): Written<Unit> = write {
        val listing = listingOf(title) ?: return@write
        val old = dao.savedEntry(listing.accountId, listing.type, listing.providerId)
        // The provider gave this ID to another channel. Watching it must not change what a favorite shows.
        if (old != null && old.titleId != title.value && dao.isFavorite(old.id)) {
            log.info("Watched channel not remembered: its provider ID belongs to a favorite of another channel")
            return@write
        }
        dao.saveHistory(HistoryRow(profile.value, save(listing), watchedAt = at))
    }

    /** The listing with the lowest number. Null if the title is gone. */
    private suspend fun listingOf(title: TitleId): ListingRow? = titles.listingsOf(title.value).firstOrNull()

    /** Stores [listing] as last seen and returns the ID of its saved entry. */
    private suspend fun save(listing: ListingRow): Long {
        val old = dao.savedEntry(listing.accountId, listing.type, listing.providerId)
            ?: return dao.insertSaved(listing.asSavedEntry())
        val standIn = old.standInId.takeIf { old.titleId == listing.titleId }
        dao.updateSaved(listing.asSavedEntry(old.id).copy(standInId = standIn))
        return old.id
    }

    override fun profile(id: ProfileId): Flow<Profile> =
        database.invalidationTracker.createFlow("profile", "profile_scope").conflate().map { read(id) }.filterNotNull().flowOn(display)

    private suspend fun read(id: ProfileId): Profile? = database.withReadTransaction {
        dao.profile(id.value)?.let { row ->
            Profile(
                id = id, type = ProfileType.entries.first { it.number == row.type }, name = row.name, avatarSeed = row.avatarSeed,
                pinLocked = row.pinLocked, ageLimit = row.ageLimit, lastScope = row.lastScope, eveningMinutes = row.eveningMinutes,
                audioLanguage = row.audioLanguage, subtitleLanguage = row.subtitleLanguage, movieLanguage = row.movieLanguage,
                scopes = dao.scopes(id.value).map(::scopeOf),
            )
        }
    }

    // Only [saveScopes] writes these keys.
    private fun scopeOf(key: String): Scope = when {
        key.startsWith("c:") -> Scope.Country(key.drop(2))
        key.startsWith("a:") -> Scope.Area(key.drop(2))
        else -> Scope.Everything
    }

    override suspend fun saveScopes(profile: ProfileId, scopes: List<Scope>): Written<Unit> = write {
        dao.deleteScopes(profile.value)
        dao.insertScopes(scopes.distinct().mapIndexed { position, scope -> ProfileScopeRow(profile.value, scope.key, position) })
    }

    override suspend fun saveLastScope(profile: ProfileId, scope: String): Written<Unit> =
        write { dao.saveLastScope(profile.value, scope) }

    override suspend fun saveMovieLanguage(profile: ProfileId, language: String): Written<Unit> =
        write { dao.saveMovieLanguage(profile.value, language) }

    override suspend fun savePlayerLanguages(profile: ProfileId, audio: String?, subtitles: String?): Written<Unit> =
        write { dao.saveLanguages(profile.value, audio, subtitles) }

    override suspend fun countriesInUse(): List<CountryInUse> = withContext(display) {
        dao.countries(Topic.LOCAL.number).map { CountryInUse(it.country, it.hasLocal) }
    }

    private suspend fun <T> write(block: suspend () -> T): Written<T> = withContext(display) { database.write(cleanup, block) }

    private companion object {
        val log = LoggerFactory.getLogger("storage")
    }
}
