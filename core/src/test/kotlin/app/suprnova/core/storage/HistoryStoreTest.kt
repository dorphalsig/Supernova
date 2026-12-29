package app.suprnova.core.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room3.withWriteTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.cash.turbine.test
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Does each movie keep its own place, and does "Continue watching" show exactly those in progress? */
@RunWith(AndroidJUnit4::class)
class HistoryStoreTest {
    private var data = ChannelData()
    private var store = storeOf(data)
    private val account = AccountId(1)
    private val owner = ProfileId(1)
    private val filter = Filter(owner, showsAdult = false, kidsOnly = false, ageLimit = null)
    private val from = Tunables.PLACE_FROM.inWholeMilliseconds
    private val half = Place(3_000_000, 6_000_000)

    private fun storeOf(data: ChannelData) =
        RealHistoryStore(data.database, FakeCleanup(Calls().apply { set("freeSpace", false) }), RealMovieTitles(), Dispatchers.Default)

    @Before
    fun fill(): Unit = runBlocking {
        MovieCatalog.statements(200).forEach { data.execute(it) }
        data.execute("INSERT INTO profile (id, type, name, avatar_seed) VALUES (2, 1, 'Second', 0)")
    }

    @After
    fun close() = data.database.close()

    private suspend fun save(movie: Long, place: Place = half, at: Long = 100, profile: ProfileId = owner) =
        assertEquals(Written.Ok(Unit), store.savePlace(profile, MovieId(movie), place, at))

    private suspend fun place(movie: Long, profile: ProfileId = owner) = store.place(profile, MovieId(movie))
    private suspend fun inProgress(filter: Filter = this.filter) = store.continueWatching(filter, account).first()
    private suspend fun ids(filter: Filter = this.filter) = inProgress(filter).map { it.card.movie.value }

    /** Saves [place] for a movie, and checks that the page and "Continue watching" say the same about it. */
    private suspend fun offered(place: Place): Place? {
        save(1, place)
        val offered = place(1)
        assertEquals(listOfNotNull(offered), inProgress().map { it.place })
        return offered
    }

    @Test
    fun onlyAPlaceInTheMiddleIsOffered() = runBlocking {
        val length = 6_000_000L
        assertNull(place(1))
        assertNull("below PLACE_FROM", offered(Place(from - 1, length)))
        assertEquals(Place(from, length), offered(Place(from, length)))
        assertEquals(Place(length * 9 / 10 - 1, length), offered(Place(length * 9 / 10 - 1, length)))
        assertNull("90%", offered(Place(length * 9 / 10, length)))
        assertNull("ended", offered(Place(length, length)))
        assertEquals("watched again", Place(from, length), offered(Place(from, length)))
        assertEquals("no length", Place(50_000_000, 0), offered(Place(50_000_000, 0)))
    }

    @Test
    fun thePlaceIsThereAfterTheFileWasOpenedAgain() = runBlocking {
        save(1)
        data.database.close()
        data = ChannelData()
        store = storeOf(data)
        assertEquals(half, place(1))
        assertEquals(listOf(1L), ids())
    }

    @Test
    fun aNumberThatGoesToAnotherMovieDoesNotTakeThePlaceWithIt() = runBlocking {
        data.execute("UPDATE listing SET tmdb_id = 77 WHERE id = 1")
        save(1)
        save(1, profile = ProfileId(2))
        data.execute("UPDATE listing SET raw_name = 'EN - Another (1999)', tmdb_id = 78 WHERE id = 1")
        assertNull(place(1))
        assertEquals(emptyList<Long>(), ids())
        // The new movie gets its own place, and the other profile gets none of it.
        save(1, Place(from, 0))
        assertEquals(Place(from, 0), place(1))
        assertNull(place(1, ProfileId(2)))
        // The old movie comes back to its number.
        data.execute("UPDATE listing SET raw_name = 'EN - Movie 1 (2015)', tmdb_id = 77 WHERE id = 1")
        assertNull(place(1))
    }

    @Test
    fun aNewNameWithTheSameTmdbIdAndANewTmdbIdWithTheSameNameAreTheSameMovie() = runBlocking {
        data.execute("UPDATE listing SET tmdb_id = 77 WHERE id = 1")
        save(1)
        data.execute("UPDATE listing SET raw_name = 'EN - Movie One 4K' WHERE id = 1")
        assertEquals(half, place(1))
        save(1)
        data.execute("UPDATE listing SET tmdb_id = NULL WHERE id = 1")
        assertEquals(half, place(1))
        assertEquals(listOf(1L), ids())
    }

    @Test
    fun twoMoviesWithoutATmdbIdAreNotTheSame() = runBlocking {
        save(1)
        data.execute("UPDATE listing SET raw_name = 'EN - Another (1999)' WHERE id = 1")
        assertNull(place(1))
    }

    @Test
    fun aMovieThatIsGoneStoresNothingAndComesBackWithItsPlace() = runBlocking {
        save(1)
        data.execute("DELETE FROM listing WHERE id = 1")
        save(1, Place(from, 0))
        assertNull(place(1))
        assertEquals(emptyList<Long>(), ids())
        // The provider lists it again, so it gets a new ID in the app.
        data.execute(
            """INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key, added)
               VALUES (900, 1, 1, 1, 0, 'EN - Movie 1 (2015)', 'm', 'm', 0)""",
        )
        assertEquals(half, place(900))
        assertEquals(listOf(900L), ids())
    }

    @Test
    fun theLastWatchedComesFirstAndNotMoreThanTheLimit() = runBlocking {
        // Movie 50 is for adults, so it does not count towards the limit.
        val watched = (31L..60L).toList()
        watched.forEach { save(it, at = 1_000 + it) }
        val expected = (watched - 50L).reversed().take(Tunables.CONTINUE_MAX)
        assertEquals(expected, ids())
        save(31, at = 5_000)
        assertEquals(listOf(31L) + expected.dropLast(1), ids())
    }

    @Test
    fun onlyWhatThisProfileWatchedAndMaySee() = runBlocking {
        save(1, at = 1)
        save(2, at = 2, profile = ProfileId(2))
        save(MovieCatalog.ADULT_EVERY.toLong(), at = 3)
        save(3, at = 4)
        data.execute("UPDATE listing SET provider_adult = 1 WHERE id = 3")
        assertEquals(listOf(1L), ids())
        assertEquals(listOf(3L, 50L, 1L), ids(Filter(owner, showsAdult = true, kidsOnly = false, ageLimit = null)))
        assertEquals(listOf(2L), ids(Filter(ProfileId(2), showsAdult = false, kidsOnly = false, ageLimit = null)))
        assertEquals(emptyList<MovieInProgress>(), store.continueWatching(filter, AccountId(2)).first())
    }

    @Test
    fun aWatchedChannelIsNoMovie() = runBlocking {
        data.execute("UPDATE listing SET type = 0 WHERE id = 1")
        save(1)
        assertNull(place(1))
        data.execute("INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name) VALUES (9, 1, 0, 1, 'c', 'c')")
        data.execute("INSERT INTO history (profile_id, saved_entry_id, position_ms, watched_at) VALUES (1, 9, 900000, 100)")
        assertEquals(emptyList<Long>(), ids())
    }

    @Test
    fun theListFollowsEachPlace() = runBlocking {
        store.continueWatching(filter, account).test {
            assertEquals(emptyList<MovieInProgress>(), awaitItem())
            save(1)
            val shown = awaitItem().single()
            assertEquals("Movie 1", shown.card.name.title)
            assertEquals(half, shown.place)
            save(1, Place(6_000_000, 6_000_000))
            assertEquals(emptyList<MovieInProgress>(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun theWidePictureIsTheBackdropOfTheDetailsAndFollowsThem() = runBlocking {
        save(1)
        store.continueWatching(filter, account).test {
            assertNull(awaitItem().single().backdrop)
            val details = "INSERT OR REPLACE INTO movie_details (listing_id, asked_at, backdrop) VALUES"
            // Written through Room, so that the flow hears of it.
            data.database.withWriteTransaction { data.execute("$details (1, 100, 'https://pictures.example/wide.jpg')") }
            val shown = awaitItem().single()
            assertEquals(PosterSource(account, "https://pictures.example/wide.jpg", "Movie 1"), shown.backdrop)
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun aFullStorageKeepsTheOldPlaceAndTheNextTrySaves() = runBlocking {
        save(1)
        // Each of these saved entries needs a page of its own.
        data.execute("UPDATE listing SET raw_name = raw_name || hex(zeroblob(2000)) WHERE id > 1")
        val pages = data.rows("PRAGMA page_count").single().single()!!.toLong()
        // The limit belongs to the connection that writes.
        data.database.withWriteTransaction { data.execute("PRAGMA max_page_count = $pages") }
        val results = (2L..60L).map { store.savePlace(owner, MovieId(it), half, 200) }
        assertEquals(Written.StorageFull, results.last())
        assertEquals(half, place(1))
        data.database.withWriteTransaction { data.execute("PRAGMA max_page_count = 1000000") }
        save(1, Place(from, 0))
        assertEquals(Place(from, 0), place(1))
    }

    @Test
    fun theQueriesUseTheirIndexes() = runBlocking {
        data.database.close()
        val driver = RecordingDriver()
        data = ChannelData(driver = driver)
        store = storeOf(data)
        ids()
        place(1)
        val own = driver.statements.filter { "FROM history h" in it || "JOIN history h" in it }
        assertEquals(2, own.size)
        // Android's driver cannot run EXPLAIN, so Android's own class reads the plans.
        val file = ApplicationProvider.getApplicationContext<Context>().getDatabasePath(AppDatabase.NAME)
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            for (sql in own) {
                val plan = database.rawQuery("EXPLAIN QUERY PLAN $sql", null).use { rows ->
                    buildList { while (rows.moveToNext()) add(rows.getString(rows.getColumnIndexOrThrow("detail"))) }
                }
                assertTrue("$plan", plan.none { it.startsWith("SCAN") })
                if ("ORDER BY" in sql) assertTrue("$plan", plan.any { "index_history_profile_id_watched_at" in it })
            }
        }
    }
}
