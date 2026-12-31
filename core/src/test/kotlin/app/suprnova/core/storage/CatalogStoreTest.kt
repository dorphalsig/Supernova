package app.suprnova.core.storage

import androidx.room3.useWriterConnection
import androidx.room3.withWriteTransaction
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import java.lang.reflect.Proxy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val DAY = 24 * 60 * 60L

/** Are the provider's lists stored with few writes, and do entries disappear only by the rules? */
@RunWith(AndroidJUnit4::class)
class CatalogStoreTest {
    private val data = ChannelData()
    private var time = ChannelData.NOW
    private val cleanup = object : Cleanup {
        override suspend fun weekly(): Written<Unit> = Written.Ok(Unit)
        override suspend fun freeSpace() = false
    }
    private val catalog = RealCatalogStore(data.database, cleanup, RealMovieTitles(), RealMovieLanguages(), Dispatchers.Default) { time }
    private val account = AccountId(1)

    @Before
    fun create(): Unit = runBlocking {
        data.createAccount()
        categories("a", "b")
    }

    @After
    fun close() = data.database.close()

    private fun entry(id: Long, vararg categories: String = arrayOf("a"), name: String = "Name $id", adult: AdultField = AdultField.NO, picture: String? = null) =
        ProviderEntry(
            id = id, name = name, number = id.toInt(), picture = picture, added = 1, categories = categories.toList(), adult = adult,
            guideId = null, isRadio = false, catchUpDays = 0, year = null, tmdbId = null, rating = null, genre = null, extension = null,
            fingerprint = (name + adult).hashCode().toLong(),
        )

    private suspend fun categories(vararg ids: String, type: ListType = ListType.LIVE) =
        catalog.saveCategories(account, type, ids.map { CategoryEntry(it, "Category $it") })

    private suspend fun save(vararg entries: ProviderEntry, type: ListType = ListType.LIVE) =
        (catalog.saveEntries(account, type, entries.toList()) as Written.Ok).value

    private suspend fun finish(vararg ids: Long, category: String? = null) =
        (catalog.finishRead(account, ListType.LIVE, category, ids) as Written.Ok).value

    /** A finished read of the whole list that delivers [ids] in category "a". */
    private suspend fun read(vararg ids: Long): Int {
        save(*ids.map { entry(it) }.toTypedArray())
        return finish(*ids)
    }

    private suspend fun stored() = data.rows("SELECT provider_id FROM listing ORDER BY provider_id").map { it[0]!!.toLong() }

    private suspend fun links() = data.rows(
        """SELECT l.provider_id, c.provider_id FROM listing_category lc JOIN listing l ON l.id = lc.listing_id
           JOIN category c ON c.id = lc.category_id ORDER BY 1, 2""",
    ).map { "${it[0]}${it[1]}" }

    private suspend fun byCategory() = catalog.saveListState(account, ListType.LIVE, ListState(time, 0, true, null, null))

    private suspend fun channelsChanged() = data.rows("SELECT channels_changed FROM account").single()[0] == "1"

    private suspend fun sorted() = data.execute("UPDATE account SET channels_changed = 0")

    /** Counts every row that is written from now on. */
    private suspend fun countWrites() {
        data.execute("CREATE TABLE written (x INTEGER)")
        for (table in listOf("account", "category", "listing", "listing_category", "list_state", "host", "title")) {
            for (event in listOf("INSERT", "UPDATE", "DELETE")) {
                data.execute("CREATE TRIGGER w_${table}_$event AFTER $event ON $table BEGIN INSERT INTO written VALUES (1); END")
            }
        }
    }

    private suspend fun writes() = data.rows("SELECT count(*) FROM written").single()[0]!!.toInt()

    private suspend fun movieLanguages() = data.rows("SELECT language FROM listing ORDER BY provider_id").map { it[0] }

    private suspend fun movieCategory(name: String) = catalog.saveCategories(account, ListType.MOVIE, listOf(CategoryEntry("m", name)))

    @Test
    fun aMovieGetsTheLanguageOfItsMarkOrElseOfItsFirstCategory() = runBlocking<Unit> {
        movieCategory("DE - KINDER")
        save(entry(1, "m", name = "FR - Cinder Row"), entry(2, "m"), entry(3, "Türkçe Filmler"), entry(4, "a"), type = ListType.MOVIE)
        // The third one's category is not in the provider's list, so its ID is its name.
        assertEquals(listOf("fr", "de", "tr", ""), movieLanguages())
    }

    @Test
    fun channelsAndSeriesHaveNoLanguage() = runBlocking<Unit> {
        save(entry(1, name = "DE - One"))
        save(entry(2, name = "DE - Two"), type = ListType.SERIES)
        assertEquals(listOf("", ""), movieLanguages())
    }

    @Test
    fun seriesSortKeysAreAlphabeticalWithoutChangingCategoryOrder() = runBlocking<Unit> {
        categories("z", "a", type = ListType.SERIES)
        save(
            entry(1, "z", name = "Zulu"),
            entry(2, "a", name = "Éclair"),
            entry(3, "z", name = "Alpha"),
            type = ListType.SERIES,
        )

        assertEquals(
            listOf("alpha", "eclair", "zulu"),
            data.rows("SELECT sort_key FROM listing WHERE type = ${ListType.SERIES.number} ORDER BY sort_key, provider_id")
                .map { it.single() },
        )
        assertEquals(listOf("z", "a"), catalog.categories(account, ListType.SERIES).map { it.providerId })

        movieCategory("DE - Kino")
        save(
            entry(4, "m", name = "DE - Zulu"),
            entry(5, "m", name = "DE - Éclair"),
            entry(6, "m", name = "DE - Alpha"),
            type = ListType.MOVIE,
        )
        assertEquals(
            listOf("alpha", "eclair", "zulu"),
            data.rows("SELECT sort_key FROM listing WHERE type = ${ListType.MOVIE.number} ORDER BY sort_key, provider_id")
                .map { it.single() },
        )
    }

    @Test
    fun aRenamedCategoryGivesItsMoviesTheNewLanguageAtTheNextRead() = runBlocking<Unit> {
        movieCategory("DE - KINO")
        val list = arrayOf(entry(1, "m"), entry(2, "m", name = "EN - Kept"))
        save(*list, type = ListType.MOVIE)
        movieCategory("PL - KINO")
        assertEquals(SaveCount(0, 1, 1), save(*list, type = ListType.MOVIE))
        assertEquals(listOf("pl", "en"), movieLanguages())
    }

    @Test
    fun aMovieStoredWithoutALanguageGetsItAtTheNextRead() = runBlocking<Unit> {
        movieCategory("DE - KINO")
        save(entry(1, "m"), type = ListType.MOVIE)
        // As the version before the languages stored it: the same fingerprint, and no language.
        data.execute("UPDATE listing SET language = ''")
        assertEquals(SaveCount(0, 1, 0), save(entry(1, "m"), type = ListType.MOVIE))
        assertEquals(listOf("de"), movieLanguages())
        countWrites()
        assertEquals(SaveCount(0, 0, 1), save(entry(1, "m"), type = ListType.MOVIE))
        assertEquals(0, writes())
    }

    /** A call for each row made a first load several times as long. */
    @Test
    fun aLargeBatchNeedsAsManyDatabaseCallsAsASmallOne() = runBlocking<Unit> {
        var calls = 0
        val dao = data.database.catalogDao()
        val counting = Proxy.newProxyInstance(CatalogDao::class.java.classLoader, arrayOf(CatalogDao::class.java)) { _, method, values ->
            calls++
            method.invoke(dao, *values.orEmpty())
        }
        RealCatalogStore::class.java.getDeclaredField("dao").apply { isAccessible = true }.set(catalog, counting)
        suspend fun callsFor(ids: LongRange, name: String): Int {
            calls = 0
            save(*ids.map { entry(it, name = "$name $it") }.toTypedArray())
            return calls
        }
        val small = callsFor(1L..2L, "New")
        assertTrue("the calls are counted", small > 0)
        assertEquals("new entries", small, callsFor(3L..302L, "New"))
        assertEquals("changed entries", small, callsFor(3L..302L, "Changed"))
        assertEquals(302, stored().size)
        assertEquals((1L..302L).map { "${it}a" }.toSet(), links().toSet())
    }

    @Test
    fun theSameListTwiceWritesNoRow() = runBlocking<Unit> {
        val list = arrayOf(entry(1, "a", "b", picture = "http://pictures.example/1.png"), entry(2, ""), entry(3, "new"))
        assertEquals(SaveCount(3, 0, 0), save(*list))
        finish(1, 2, 3)
        sorted()
        countWrites()

        categories("a", "b")
        assertEquals(SaveCount(0, 0, 3), save(*list))
        assertEquals(0, finish(1, 2, 3))
        assertEquals(0, writes())
    }

    @Test
    fun aChangedEntryKeepsWhatTheSortingWrote() = runBlocking<Unit> {
        save(entry(1, adult = AdultField.YES))
        data.execute("UPDATE listing SET quality = 3, name = 'Clean'")
        sorted()

        assertEquals(SaveCount(0, 1, 0), save(entry(1, name = "Other", adult = AdultField.MISSING)))

        assertEquals(listOf("Other", "other", "3", "1"), data.rows("SELECT name, sort_key, quality, provider_adult FROM listing").single())
        assertEquals(true, channelsChanged())
    }

    @Test
    fun aMissingEntryLeavesAfterTwoReadsADayApart() = runBlocking<Unit> {
        assertEquals(0, read(1, 2))
        sorted()
        assertEquals(0, read(1))
        time += DAY - 1
        assertEquals(0, read(1))
        assertEquals(listOf(1L, 2L), stored())
        assertEquals(false, channelsChanged())

        time += 1
        assertEquals(1, read(1))

        assertEquals(listOf(1L), stored())
        assertEquals(true, channelsChanged())
    }

    @Test
    fun anEntryThatComesBackStartsAgain() = runBlocking<Unit> {
        read(1, 2)
        read(1)
        read(1, 2)
        time += DAY
        assertEquals(0, read(1))
        assertEquals(listOf(1L, 2L), stored())
    }

    @Test
    fun anEntryWithoutANameCountsAsSeen() = runBlocking<Unit> {
        read(1, 2)
        read(1)
        time += DAY
        save(entry(1))
        assertEquals(0, finish(1, 2))
        assertNull(data.rows("SELECT max(missing_since) FROM listing_category").single()[0])
    }

    @Test
    fun aStoppedReadAndAnEmptyAnswerDeleteNothing() = runBlocking<Unit> {
        read(1, 2)
        read(1)
        time += DAY

        // A stopped read and one with an unreadable ID save their entries and finish nothing.
        save(entry(1))
        // An empty answer, and an empty or passed over category.
        assertEquals(0, finish())
        assertEquals(0, finish(category = "a"))
        categories()

        assertEquals(listOf(1L, 2L), stored())
        assertEquals(listOf("1a", "2a"), links())
        assertEquals(listOf("a", "b"), catalog.categories(account, ListType.LIVE).map { it.providerId })
    }

    @Test
    fun finishingACategoryLeavesTheRefusedOnesAlone() = runBlocking<Unit> {
        byCategory()
        save(entry(1, "a"), entry(2, "a"), entry(3, "b"), entry(4, "a", "b"))
        finish(1, category = "a")
        time += DAY
        // Category b is refused. An entry that names only the category it was asked in keeps its other link.
        save(entry(1, "a"))
        assertEquals(1, finish(1, category = "a"))

        assertEquals(listOf(1L, 3L, 4L), stored())
        assertEquals(listOf("1a", "3b", "4b"), links())
        assertNull(data.rows("SELECT missing_since FROM listing_category lc JOIN listing l ON l.id = listing_id WHERE provider_id = 3").single()[0])
    }

    @Test
    fun aWholeReadMovesAnEntryToItsNewCategory() = runBlocking<Unit> {
        save(entry(1, "a"))
        sorted()
        assertEquals(SaveCount(0, 1, 0), save(entry(1, "b")))
        assertEquals(listOf("1b"), links())
        assertEquals(true, channelsChanged())
    }

    @Test
    fun aCategoryThatLeftTheListGoesWithItsEntries() = runBlocking<Unit> {
        byCategory()
        save(entry(1, "a"), entry(2, "b"))
        categories("a")
        assertEquals(listOf("a"), catalog.categories(account, ListType.LIVE).map { it.providerId })

        finish(1, category = "a")
        time += DAY
        assertEquals(1, finish(1, category = "a"))

        assertEquals(listOf(1L), stored())
        assertEquals(listOf("a"), data.rows("SELECT provider_id FROM category").map { it[0] })
    }

    @Test
    fun aTitleGoesWithItsLastEntry() = runBlocking<Unit> {
        read(1, 2, 3)
        data.execute("INSERT INTO title (id, account_id, type, name, sort_key) VALUES (7, 1, 0, 'A', 'a'), (8, 1, 0, 'B', 'b')")
        data.execute("UPDATE listing SET title_id = CASE provider_id WHEN 2 THEN 7 ELSE 8 END")
        read(1)
        time += DAY

        assertEquals(2, read(1))

        assertEquals(listOf("8"), data.rows("SELECT id FROM title").map { it[0] })
    }

    @Test
    fun aListLargerThanOneGroupIsStoredAndDeleted() = runBlocking<Unit> {
        val ids = LongArray(Tunables.BATCH + 2) { it + 1L }
        assertEquals(ids.size, read(*ids).let { stored().size })
        read(1)
        time += DAY
        assertEquals(ids.size - 1, read(1))
        assertEquals(listOf(1L), stored())
    }

    @Test
    fun onlyNewPictureHostsAreStored() = runBlocking<Unit> {
        save(entry(1, picture = "http://pictures.example/1.png"), entry(2, picture = "http://{server}/2.png"))
        assertEquals(listOf(listOf("pictures.example", "0")), data.rows("SELECT name, purpose FROM host"))
    }

    @Test
    fun theFirstCompleteSeriesListAsksForASorting() = runBlocking<Unit> {
        sorted()
        save(entry(1), type = ListType.MOVIE)
        assertEquals(false, channelsChanged())
        save(entry(2), type = ListType.SERIES)
        // The first sorting may still run, and its end would take the wish for another one back.
        assertEquals("the list is not complete", false, channelsChanged())
        catalog.saveListState(account, ListType.SERIES, ListState(null, 0, true, time, null))
        assertEquals(true, channelsChanged())
        sorted()
        save(entry(3), type = ListType.SERIES)
        assertEquals(false, channelsChanged())
        assertEquals(mapOf(ListType.MOVIE to 1, ListType.SERIES to 2), catalog.counts(account))
    }

    @Test
    fun theFirstCheckTakesACategoryWithoutEntriesThenTheLargest() = runBlocking<Unit> {
        save(entry(1, "a"), entry(2, "a"))
        assertEquals("b", catalog.categoryToCheck(account, ListType.LIVE, longArrayOf(1, 2)))
        save(entry(3, "b"))
        assertEquals("a", catalog.categoryToCheck(account, ListType.LIVE, longArrayOf(1, 2, 3)))
    }

    @Test
    fun laterTheCategoryThatWouldLoseTheMostIsChecked() = runBlocking<Unit> {
        save(entry(1, "a"), entry(2, "b"), entry(3, "b"), entry(4, "a"))
        catalog.saveListState(account, ListType.LIVE, ListState(null, 0, true, null, null))
        finish(4)
        assertNull(catalog.categoryToCheck(account, ListType.LIVE, longArrayOf(4)))
        time += DAY
        assertEquals("b", catalog.categoryToCheck(account, ListType.LIVE, longArrayOf(4)))
        assertNull(catalog.categoryToCheck(account, ListType.LIVE, longArrayOf(1, 2, 3, 4)))
    }

    @Test
    fun theStateOfAListIsKept() = runBlocking<Unit> {
        assertEquals(ListState(null, 0, false, null, null), catalog.listState(account, ListType.LIVE))
        val state = ListState(5, 2, true, 7, 9)
        catalog.saveListState(account, ListType.LIVE, ListState(null, 1, false, null, null))
        catalog.saveListState(account, ListType.LIVE, state)
        assertEquals(state, catalog.listState(account, ListType.LIVE))
    }

    @Test
    fun aFullStorageIsReported() = runBlocking<Unit> {
        // The limit belongs to a connection, so it is set inside a transaction, which uses the connection that writes.
        data.database.withWriteTransaction {
            val pages = data.database.useWriterConnection { connection -> connection.usePrepared("PRAGMA page_count") { it.step(); it.getLong(0) } }
            data.execute("PRAGMA max_page_count = ${pages + 5}")
        }
        val entries = List(200) { entry(it + 1L, name = "x".repeat(1_000)) }
        assertEquals(Written.StorageFull, catalog.saveEntries(account, ListType.LIVE, entries))
    }

    @Test
    fun aMovieWithoutATimeIsStoredAs0() = runBlocking {
        categories("a", type = ListType.MOVIE)
        save(entry(1).copy(added = null), type = ListType.MOVIE)
        save(entry(2).copy(added = null))
        assertEquals(listOf(listOf("0"), listOf(null)), data.rows("SELECT added FROM listing ORDER BY type DESC"))
    }

    @Test
    fun adultCategoriesOfMoviesAndSeriesAreMarkedAndThoseOfChannelsNot() = runBlocking {
        for (type in ListType.entries) {
            catalog.saveCategories(account, type, listOf(CategoryEntry("x", "XXX"), CategoryEntry("s", "Adult Swim")))
            // A category that only an entry names.
            save(entry(10, "18+"), type = type)
        }
        val adult = data.rows("SELECT type, provider_id FROM category WHERE adult = 1 ORDER BY type, provider_id")
        assertEquals(listOf(listOf("1", "18+"), listOf("1", "x"), listOf("2", "18+"), listOf("2", "x")), adult)
        catalog.saveCategories(account, ListType.MOVIE, listOf(CategoryEntry("x", "Drama")))
        assertEquals(listOf(listOf("0")), data.rows("SELECT adult FROM category WHERE type = 1 AND provider_id = 'x'"))
    }
}
