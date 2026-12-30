package app.suprnova.core.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.Genre
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.catalog.parseCsv
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val DAY = 24 * 60 * 60L

/** Do the stored movies stand in the genres of their categories, and only there? */
@RunWith(AndroidJUnit4::class)
class MovieGenreStoreTest {
    private val data = ChannelData()
    private var time = ChannelData.NOW
    private val catalog = RealCatalogStore(
        data.database, FakeCleanup(Calls()), RealMovieTitles(), RealMovieLanguages(), RealMovieGenres(), Dispatchers.Default,
    ) { time }
    private val movies = RealMovieStore(data.database, RealMovieTitles(), Dispatchers.Default)
    private val account = AccountId(1)
    private val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)

    @Before
    fun create(): Unit = runBlocking { data.createAccount() }

    @After
    fun close() = data.database.close()

    /** A movie as the list of the provider names it. Its number is [id]. */
    private fun movie(id: Long, category: String, added: Long = id, name: String = "Movie $id") = ProviderEntry(
        id = id, name = name, number = null, picture = null, added = added, categories = listOf(category), adult = AdultField.NO,
        guideId = null, isRadio = false, catchUpDays = 0, year = null, tmdbId = null, rating = null, genre = null, extension = null,
        fingerprint = name.hashCode() + added,
    )

    /** The category list: IDs and names. */
    private suspend fun categories(vararg categories: Pair<String, String>) =
        catalog.saveCategories(account, ListType.MOVIE, categories.map { CategoryEntry(it.first, it.second) })

    private suspend fun save(entries: List<ProviderEntry>) =
        (catalog.saveEntries(account, ListType.MOVIE, entries) as Written.Ok).value

    /** The provider's numbers of all movies of [genre], or of "Recently added" for null, read page by page. */
    private suspend fun numbers(genre: Genre?, language: String? = null, limit: Int = 4): List<Long> {
        val all = mutableListOf<Long>()
        var after: MovieKey? = null
        do {
            val rows = if (genre == null) {
                movies.newest(filter, account, language, after, limit)
            } else {
                movies.newestOf(filter, account, language, genre, after, limit)
            }
            all += rows.movies.map { movies.movieToPlay(filter, it.movie)!!.providerId }
            after = rows.next
        } while (after != null)
        return all
    }

    private suspend fun genreRows() = data.rows("SELECT count(*) FROM movie_genre").single()[0]!!.toInt()

    @Test
    fun everyExampleOfTheBuildSpecStandsInItsGenres() = runBlocking<Unit> {
        val rows = javaClass.getResource("/movie-genres.csv")!!.openStream().bufferedReader().use { parseCsv(it).rows.toList() }
        assertEquals(56, rows.size)
        categories(*rows.mapIndexed { index, row -> "c$index" to row["category"].orEmpty() }.toTypedArray())
        save(rows.indices.map { movie(it + 1L, "c$it") })

        val stored = data.rows(
            """SELECT l.provider_id, g.genre FROM listing l LEFT JOIN movie_genre g ON g.listing_id = l.id
               ORDER BY l.provider_id, g.genre""",
        ).groupBy({ it[0]!!.toInt() }, { it[1]?.toInt() })
        val wrong = rows.indices.filter { index ->
            val expected = rows[index]["genres"].orEmpty().split(' ').filter { it.isNotEmpty() }.map { Genre.valueOf(it).number }
            stored.getValue(index + 1).filterNotNull() != expected.sorted()
        }
        assertEquals(emptyList<String>(), wrong.map { "${rows[it]["category"]}: ${stored[it + 1]}" })
    }

    @Test
    fun aMovieInTwoGenresStandsInBoth() = runBlocking<Unit> {
        categories("h" to "HORROR/THRILLER")
        save(listOf(movie(1, "h")))

        assertEquals(listOf(1L), numbers(Genre.HORROR))
        assertEquals(listOf(1L), numbers(Genre.THRILLER))
        assertEquals(emptyList<Long>(), numbers(Genre.DRAMA))
        assertEquals(listOf(1L), numbers(null))
    }

    @Test
    fun aRenamedCategoryMovesItsMoviesAtTheNextRead() = runBlocking<Unit> {
        categories("m" to "DE - ACTION")
        val list = listOf(movie(1, "m"), movie(2, "m"))
        save(list)
        assertEquals(listOf(2L, 1L), numbers(Genre.ACTION, "de"))

        categories("m" to "DE - DRAMA")
        assertEquals(SaveCount(0, 2, 0), save(list))

        assertEquals(emptyList<Long>(), numbers(Genre.ACTION))
        assertEquals(listOf(2L, 1L), numbers(Genre.DRAMA, "de"))
        assertEquals(2, genreRows())
        assertEquals(SaveCount(0, 0, 2), save(list))

        // The new language goes into the rows of the genres too.
        categories("m" to "FR - DRAMA")
        save(list)
        assertEquals(emptyList<Long>(), numbers(Genre.DRAMA, "de"))
        assertEquals(listOf(2L, 1L), numbers(Genre.DRAMA, "fr"))
    }

    @Test
    fun aDeletedMovieLeavesNoRow() = runBlocking<Unit> {
        categories("h" to "HORROR/THRILLER")
        save(listOf(movie(1, "h"), movie(2, "h")))
        assertEquals(4, genreRows())
        // Two finished reads lack the first movie, a day apart.
        catalog.finishRead(account, ListType.MOVIE, null, longArrayOf(2))
        time += DAY
        assertEquals(Written.Ok(1), catalog.finishRead(account, ListType.MOVIE, null, longArrayOf(2)))

        assertEquals(2, genreRows())
        assertEquals(listOf(2L), numbers(Genre.HORROR))
    }

    @Test
    fun recentlyAddedLeavesOutOnlyWhatIsNothingButSports() = runBlocking<Unit> {
        categories("s" to "DE - SPORT", "d" to "DE - SPORT DOKU", "n" to "DE - 2024")
        save(listOf(movie(1, "s"), movie(2, "d"), movie(3, "n")))

        assertEquals(listOf(3L, 2L), numbers(null))
        assertEquals(listOf(3L, 2L), numbers(null, "de"))
        assertEquals(listOf(2L, 1L), numbers(Genre.SPORTS))
        assertEquals(listOf(2L), numbers(Genre.DOCUMENTARY))
    }

    @Test
    fun thePagesOfAGenreGiveEveryVisibleMovieOnce() = runBlocking<Unit> {
        categories("g" to "DE - KOMÖDIE", "e" to "EN - COMEDY", "x" to "XXX COMEDY", "o" to "DE - DRAMA")
        // Three movies share each time, so that pages end inside such a group.
        val german = (1L..30).map { movie(it, "g", added = it / 3) }
        val english = (31L..40).map { movie(it, "e", added = it / 3) }
        save(german + english + movie(41, "x") + movie(42, "o"))
        val newestFirst = { ids: LongRange -> ids.sortedWith(compareByDescending<Long> { it / 3 }.thenByDescending { it }) }

        for (limit in listOf(4, 10, 100)) {
            assertEquals(newestFirst(1L..40), numbers(Genre.COMEDY, limit = limit))
            assertEquals(newestFirst(1L..30), numbers(Genre.COMEDY, "de", limit))
        }
        assertEquals(emptyList<Long>(), movies.newestOf(filter, AccountId(2), null, Genre.COMEDY, null, 10).movies.map { it.movie.value })
    }
}
