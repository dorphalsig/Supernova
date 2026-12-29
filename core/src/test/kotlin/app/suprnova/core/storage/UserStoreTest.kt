package app.suprnova.core.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.catalog.sortedChannel
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Are favorites and watched channels kept, in the user's order and also when their channel is gone? */
@RunWith(AndroidJUnit4::class)
class UserStoreTest {
    private val data = ChannelData()
    private val store = RealUserStore(data.database, FakeCleanup(Calls().apply { set("freeSpace", false) }), Dispatchers.Default)
    private var owner = ProfileId(0)

    /** Channels 1 to 4, each with a title of its own. */
    private val channels = listOf("Hill TV", "Lake TV", "Wood TV", "Moor TV").mapIndexed { index, name -> sortedChannel(index + 1L, name) }

    @Before
    fun create(): Unit = runBlocking {
        data.createAccount()
        add(*channels.toTypedArray())
        data.sort(channels)
        owner = store.createOwner().value()
    }

    @After
    fun close() = data.database.close()

    private fun <T> Written<T>.value() = (this as Written.Ok).value

    private suspend fun add(vararg added: SortedChannel) = added.forEach { data.addListing(it) }

    private suspend fun title(listing: Long) = TitleId(data.titleOf(listing)!!)

    private suspend fun favorite(vararg listings: Long) = listings.forEach { store.addFavorite(owner, title(it)) }

    /** The names of the favorites in their order. */
    private suspend fun favorites() = data.rows(
        "SELECT s.name FROM favorite f JOIN saved_entry s ON s.id = f.saved_entry_id ORDER BY f.position",
    ).map { it.single()!!.removeSuffix(" TV") }

    private suspend fun entry(name: String) = data.rows("SELECT id FROM saved_entry WHERE name = '$name TV'").single().single()!!.toLong()

    private suspend fun history() = data.rows(
        "SELECT s.name, h.watched_at FROM history h JOIN saved_entry s ON s.id = h.saved_entry_id ORDER BY h.watched_at",
    ).map { "${it[0]} ${it[1]}" }

    private suspend fun profile() = withTimeout(5_000) { store.profile(owner).first() }

    @Test
    fun thereIsOnlyOneOwner(): Unit = runBlocking {
        assertEquals(owner, store.createOwner().value())
        val profile = profile()
        assertEquals(listOf(ProfileType.OWNER, "", false, emptyList<Scope>()), profile.run { listOf(type, name, pinLocked, scopes) })
        assertEquals("1", data.rows("SELECT count(*) FROM profile").single().single())
    }

    @Test
    fun theProfileSendsEveryChange(): Unit = runBlocking {
        val seen = Channel<Profile>(Channel.UNLIMITED)
        val job = launch { store.profile(owner).onEach { seen.send(it) }.collect() }
        suspend fun until(wanted: (Profile) -> Boolean) = withTimeout(5_000) {
            var next = seen.receive()
            while (!wanted(next)) next = seen.receive()
        }
        until { it.scopes.isEmpty() }
        val scopes = listOf(Scope.Area("Alps"), Scope.Country("DE"), Scope.Everything)
        // The scopes are in another table.
        store.saveScopes(owner, scopes + Scope.Country("DE"))
        until { it.scopes == scopes }
        store.saveScopes(owner, listOf(Scope.Country("AT")))
        until { it.scopes == listOf(Scope.Country("AT")) }
        store.saveLastScope(owner, "mine")
        until { it.lastScope == "mine" }
        // A code, "" for "Not stated" and "*" for all. Never chosen stays apart from all of them.
        for (language in listOf("de", "", "*")) {
            store.saveMovieLanguage(owner, language)
            until { it.movieLanguage == language }
        }
        store.savePlayerLanguages(owner, "de", "en")
        until { it.audioLanguage == "de" && it.subtitleLanguage == "en" }
        store.savePlayerLanguages(owner, null, null)
        until { it.audioLanguage == null && it.subtitleLanguage == null }
        job.cancel()
    }

    @Test
    fun aNewFavoriteGoesToTheEndAndKeepsWhatIsKnownOfTheChannel(): Unit = runBlocking {
        favorite(2, 1, 2)
        assertEquals(listOf("Lake", "Hill"), favorites())
        assertEquals(
            listOf(listOf("2", "Lake TV", "Lake TV", data.titleOf(2).toString())),
            data.rows("SELECT provider_id, raw_name, name, title_id FROM saved_entry WHERE name = 'Lake TV'"),
        )
    }

    @Test
    fun aChannelWithTwoListingsIsSavedWithTheLowestNumberAndIsOneFavorite(): Unit = runBlocking {
        val second = sortedChannel(5, "Hill TV", number = 0)
        add(second)
        data.sort(channels + second)
        favorite(1)
        favorite(5)
        assertEquals("5", data.rows("SELECT provider_id FROM saved_entry").single().single())
        store.removeFavorite(owner, title(1))
        assertEquals(emptyList<String>(), favorites())
    }

    @Test
    fun aRemovedFavoriteLeavesTheOthers(): Unit = runBlocking {
        favorite(1, 2, 3)
        store.removeFavorite(owner, title(2))
        favorite(4)
        assertEquals(listOf("Hill", "Wood", "Moor"), favorites())
    }

    @Test
    fun aTitleThatIsGoneIsNotAdded(): Unit = runBlocking {
        store.addFavorite(owner, TitleId(999))
        store.watched(owner, TitleId(999), 1)
        assertEquals(emptyList<String>(), favorites() + history())
    }

    @Test
    fun aFavoriteWhoseChannelIsGoneStaysAndCanBeRemoved(): Unit = runBlocking {
        favorite(1, 2)
        data.removeListing(1)
        data.sort(channels.drop(1))
        assertEquals(listOf("Hill", "Lake"), favorites())
        store.removeGoneFavorite(owner, entry("Hill"))
        assertEquals(listOf("Lake"), favorites())
    }

    /** The provider drops channel 1 and gives its ID to a new one, which is listing 9. */
    private suspend fun reuseTheFirstId() {
        data.removeListing(1)
        val new = sortedChannel(9, "Peak TV")
        data.addListing(new, 1)
        data.sort(channels.drop(1) + new)
    }

    @Test
    fun watchingAChannelThatGotTheIdOfAGoneFavoriteKeepsTheFavorite(): Unit = runBlocking {
        favorite(1, 2)
        reuseTheFirstId()
        store.watched(owner, title(9), 5)
        assertEquals(listOf("Hill", "Lake"), favorites())
        assertEquals(emptyList<String>(), history())
    }

    @Test
    fun aNewFavoriteWithTheIdOfAGoneOneReplacesItAtTheEnd(): Unit = runBlocking {
        favorite(1, 2)
        reuseTheFirstId()
        favorite(9)
        assertEquals(listOf("Lake", "Peak"), favorites())
    }

    private suspend fun move(moved: String, neighbor: String, above: Boolean) = FavoriteMove(entry(moved), entry(neighbor), above)

    @Test
    fun aMovedFavoriteStandsAboveOrBelowItsNeighborAndPositionsStartAtZero(): Unit = runBlocking {
        favorite(1, 2, 3, 4)
        store.moveFavorites(owner, listOf(move("Moor", "Lake", above = true)))
        assertEquals(listOf("Hill", "Moor", "Lake", "Wood"), favorites())
        store.moveFavorites(owner, listOf(move("Hill", "Lake", above = false)))
        assertEquals(listOf("Moor", "Lake", "Hill", "Wood"), favorites())
        assertEquals(listOf("0", "1", "2", "3"), data.rows("SELECT position FROM favorite ORDER BY position").map { it.single() })
    }

    @Test
    fun severalMovesAreMadeInTheirOrder(): Unit = runBlocking {
        favorite(1, 2, 3, 4)
        store.moveFavorites(owner, listOf(move("Moor", "Hill", above = true), move("Wood", "Moor", above = false)))
        assertEquals(listOf("Moor", "Wood", "Hill", "Lake"), favorites())
    }

    @Test
    fun favoritesThatTheListDoesNotShowKeepTheirOrder(): Unit = runBlocking {
        favorite(1, 2, 3, 4)
        data.removeListing(2)
        data.removeListing(3)
        data.sort(channels[0], channels[3])
        store.moveFavorites(owner, listOf(move("Moor", "Hill", above = true)))
        assertEquals(listOf("Moor", "Hill", "Lake", "Wood"), favorites())
    }

    @Test
    fun entriesThatShowAsOneChannelMoveTogether(): Unit = runBlocking {
        favorite(1, 2, 3)
        // Lake now shows as the same title as Hill, so the list has one row for both.
        data.execute("UPDATE saved_entry SET title_id = ? WHERE name = 'Lake TV'", data.titleOf(1))
        store.moveFavorites(owner, listOf(move("Hill", "Wood", above = false)))
        assertEquals(listOf("Wood", "Hill", "Lake"), favorites())
    }

    @Test
    fun aMoveWithAFavoriteThatIsNoLongerThereDoesNothing(): Unit = runBlocking {
        favorite(1, 2)
        val lake = entry("Lake")
        store.moveFavorites(owner, listOf(FavoriteMove(lake, 999, above = true), FavoriteMove(999, lake, above = true)))
        assertEquals(listOf("Hill", "Lake"), favorites())
    }

    @Test
    fun aWatchedChannelIsKeptOnceWithItsLastTime(): Unit = runBlocking {
        store.watched(owner, title(1), 10)
        store.watched(owner, title(2), 20)
        store.watched(owner, title(1), 30)
        assertEquals(listOf("Lake TV 20", "Hill TV 30"), history())
        assertEquals("2", data.rows("SELECT count(*) FROM saved_entry").single().single())
    }

    @Test
    fun theCountriesOfFavoritesAndHistorySayWhetherALocalChannelIsAmongThem(): Unit = runBlocking {
        val local = sortedChannel(5, "Town TV", country = "AT", topic = Topic.NEWS, isLocal = true)
        val other = sortedChannel(6, "Peak TV", country = "AT")
        val unused = sortedChannel(7, "Cliff TV", country = "CH")
        add(local, other, unused)
        data.sort(channels + listOf(local, other, unused))
        favorite(6, 1)
        store.watched(owner, title(5), 1)
        assertEquals(listOf(CountryInUse("AT", true), CountryInUse("DE", false)), store.countriesInUse())
    }
}
