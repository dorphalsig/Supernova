package app.suprnova.core.storage

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

private const val COUNT = 1_000

/** Does every visible movie come exactly once, newest first, with its name cut? */
@RunWith(AndroidJUnit4::class)
class MovieStoreTest {
    private val data = ChannelData()
    private val store = RealMovieStore(data.database, RealMovieTitles(), Dispatchers.Default)
    private val account = AccountId(1)
    private val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)

    @Before
    fun fill(): Unit = runBlocking { MovieCatalog.statements(COUNT).forEach { data.execute(it) } }

    @After
    fun close() = data.database.close()

    private suspend fun pages(filter: Filter, limit: Int, language: String? = null): List<MovieCard> {
        val all = mutableListOf<MovieCard>()
        var after: MovieKey? = null
        do {
            val rows = store.newest(filter, account, language, after, limit)
            all += rows.movies
            after = rows.next
        } while (after != null)
        return all
    }

    private suspend fun alphabeticalPages(filter: Filter, limit: Int, language: String? = null): List<MovieCard> {
        val all = mutableListOf<MovieCard>()
        var after: MovieAlphaKey? = null
        do {
            val rows = store.alphabetical(filter, account, language, after, limit)
            all += rows.movies
            after = rows.next
        } while (after != null)
        return all
    }

    private fun newestFirst(ids: List<Long>) = ids.sortedWith(compareByDescending<Long> { MovieCatalog.addedOf(it) }.thenByDescending { it })

    @Test
    fun everyMovieComesOnceAndNewestFirst() = runBlocking {
        val visible = (1L..COUNT).filter { it % MovieCatalog.ADULT_EVERY != 0L }
        // A limit that ends inside a group of equal times, one inside those without time, and one that divides the count.
        for (limit in listOf(3, 60, 98)) {
            assertEquals(newestFirst(visible), pages(filter, limit).map { it.movie.value })
        }
    }

    @Test
    fun alphabeticalPagesUseDisplayedTitleAndKeepLanguageBoundaries() = runBlocking {
        data.execute("UPDATE listing SET raw_name = 'Zulu', sort_key = 'zulu', language = 'de' WHERE id = 1")
        data.execute("UPDATE listing SET raw_name = 'Éclair', sort_key = 'eclair', language = 'de' WHERE id = 2")
        data.execute("UPDATE listing SET raw_name = 'alpha', sort_key = 'alpha', language = 'de' WHERE id = 3")
        data.execute("UPDATE listing SET raw_name = 'Other', sort_key = 'other', language = 'fr' WHERE id = 4")

        assertEquals(listOf(3L, 2L, 1L), alphabeticalPages(filter, 1, "de").map { it.movie.value })
        val all = alphabeticalPages(filter, 2).map { it.movie.value }
        assertEquals(listOf(3L, 2L), all.take(2))
        assertEquals(1L, all.last())
    }

    @Test
    fun aProfileThatShowsAdultSeesAll() = runBlocking {
        val adult = Filter(ProfileId(1), showsAdult = true, kidsOnly = false, ageLimit = null)
        assertEquals(newestFirst((1L..COUNT).toList()), pages(adult, 60).map { it.movie.value })
    }

    @Test
    fun aMovieThatTheProviderMarkedDoesNotShow() = runBlocking {
        data.execute("UPDATE listing SET provider_adult = 1 WHERE id = 1")
        assertNull(store.movie(filter, MovieId(1)))
        assertEquals(false, pages(filter, 60).any { it.movie.value == 1L })
    }

    @Test
    fun aMovieOfAnAdultCategoryAndAnotherOneDoesNotShow() = runBlocking {
        data.execute("INSERT INTO listing_category (listing_id, category_id) VALUES (1, 2)")
        assertNull(store.movie(filter, MovieId(1)))
    }

    @Test
    fun aCardHasTheCutNameAndTheYearOfTheColumnFirst() = runBlocking {
        data.execute("UPDATE listing SET picture = 'https://images.example/1.jpg', genre = 'Drama', rating = 7.5 WHERE id = 1")
        val card = checkNotNull(store.movie(filter, MovieId(1)))
        assertEquals("Movie 1", card.name.title)
        assertEquals("EN", card.name.mark)
        assertEquals(2015, card.year)
        assertEquals("Drama", card.genre)
        assertEquals(PosterSource(account, "https://images.example/1.jpg", "Movie 1"), card.poster)
        data.execute("UPDATE listing SET year = 1999 WHERE id = 1")
        assertEquals(1999, store.movie(filter, MovieId(1))?.year)
    }

    @Test
    fun aMovieToPlayHasTheNumberOfTheProviderAndAUsableExtension() = runBlocking {
        data.execute("UPDATE listing SET provider_id = 7001, extension = 'mkv' WHERE id = 1")
        val movie = checkNotNull(store.movieToPlay(filter, MovieId(1)))
        assertEquals(PlayableMovie(checkNotNull(store.movie(filter, MovieId(1))), account, 7001, "mkv"), movie)
        data.execute("UPDATE listing SET extension = '../x' WHERE id = 1")
        assertNull(store.movieToPlay(filter, MovieId(1))?.extension)
        data.execute("UPDATE listing SET provider_adult = 1 WHERE id = 1")
        assertNull(store.movieToPlay(filter, MovieId(1)))
    }

    @Test
    fun aLanguageGivesOnlyItsMoviesNewestFirst() = runBlocking {
        data.execute("UPDATE listing SET language = 'de' WHERE id % 3 = 0")
        val german = (1L..COUNT).filter { it % 3 == 0L && it % MovieCatalog.ADULT_EVERY != 0L }
        assertEquals(newestFirst(german), pages(filter, 60, "de").map { it.movie.value })
        // "" is "Not stated", not all.
        val without = (1L..COUNT).filter { it % 3 != 0L && it % MovieCatalog.ADULT_EVERY != 0L }
        assertEquals(newestFirst(without), pages(filter, 60, "").map { it.movie.value })
    }

    @Test
    fun aLanguageWhoseMoviesAreAllHiddenIsNotInTheList() = runBlocking {
        data.execute("UPDATE listing SET language = 'de' WHERE id = 1")
        data.execute("UPDATE listing SET language = 'fr' WHERE id % ${MovieCatalog.ADULT_EVERY} = 0")
        data.execute("UPDATE listing SET language = 'pl', provider_adult = 1 WHERE id = 2")
        data.execute("UPDATE listing SET language = 'sv', type = 0 WHERE id = 3")
        data.execute("UPDATE listing SET language = 'zh' WHERE id = 4")
        assertEquals(listOf("", "de", "zh"), store.languages(filter, account).sorted())
        val adult = Filter(ProfileId(1), showsAdult = true, kidsOnly = false, ageLimit = null)
        assertEquals(listOf("", "de", "fr", "pl", "zh"), store.languages(adult, account).sorted())
        assertEquals(emptyList<String>(), store.languages(filter, AccountId(2)))
    }

    @Test
    fun anotherAccountAndAChannelAreNoMovies() = runBlocking {
        assertNotNull(store.movie(filter, MovieId(1)))
        data.execute("UPDATE listing SET type = 0 WHERE id = 1")
        assertNull(store.movie(filter, MovieId(1)))
        assertEquals(emptyList<MovieCard>(), store.newest(filter, AccountId(2), null, null, 60).movies)
    }
}
