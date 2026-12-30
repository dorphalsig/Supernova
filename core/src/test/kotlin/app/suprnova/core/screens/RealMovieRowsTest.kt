package app.suprnova.core.screens

import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.Genre
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AdultField
import app.suprnova.core.common.CategoryEntry
import app.suprnova.core.common.ListType
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.ProviderEntry
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeHistoryStore
import app.suprnova.core.parts.FakeJobStore
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelData
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.RealCatalogStore
import app.suprnova.core.storage.RealMovieStore
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The rows of Movies and the movie list on the real database. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RealMovieRowsTest {
    private val calls = Calls()
    private val settings = SettingsInMemory(calls)
    private val data = ChannelData()
    private val catalog = RealCatalogStore(
        data.database, FakeCleanup(Calls()), RealMovieTitles(), RealMovieLanguages(), RealMovieGenres(), Dispatchers.Default,
    ) { ChannelData.NOW }
    private val movies = RealMovieStore(data.database, RealMovieTitles(), Dispatchers.Default)
    private val status = MutableStateFlow(status(PartState.Loading(0)))
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val account = AccountId(1)
    private val saved = mutableListOf<Long>()

    @Before fun prepare(): Unit = runBlocking {
        Dispatchers.setMain(main)
        data.createAccount()
        settings.values[SettingName.ACCOUNT_IN_USE] = "1"
        settings.values[SettingName.PROFILE_IN_USE] = "1"
        calls.set("filter", Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null))
        calls.set("status", status)
        calls.set("jobs", MutableStateFlow(emptyList<JobState>()))
        calls.set("continueWatching", MutableStateFlow(emptyList<MovieInProgress>()))
        calls.set("saveMovieLanguage", Written.Ok(Unit))
        calls.set("profile", flowOf(Profile(ProfileId(1), ProfileType.OWNER, "", 0, false, null, null, null, null, null, null, emptyList())))
        calls.set("languages", listOf("de"))
    }

    @After fun end() {
        Dispatchers.resetMain()
        main.close()
        data.database.close()
    }

    private fun status(movies: PartState, channels: PartState = PartState.Done) = CatalogStatus(
        mapOf(CatalogPart.CHANNELS to channels, CatalogPart.MOVIES to movies), running = true, catalogSuccess = null,
        guideSuccess = null, guideMissed = false,
    )

    private suspend fun categories(vararg names: String) =
        catalog.saveCategories(account, ListType.MOVIE, names.map { CategoryEntry(it, it) })

    /** Movies named "Movie [id]" in [category], the higher [id] the newer, unless [added] says otherwise. */
    private suspend fun save(category: String, ids: Iterable<Long>, added: (Long) -> Long = { it }) {
        catalog.saveEntries(
            account, ListType.MOVIE,
            ids.map { id ->
                ProviderEntry(
                    id = id, name = "Movie $id", number = null, picture = null, added = added(id), categories = listOf(category),
                    adult = AdultField.NO, guideId = null, isRadio = false, catchUpDays = 0, year = null, tmdbId = null,
                    rating = null, genre = null, extension = null, fingerprint = id,
                )
            },
        ) as Written.Ok
        saved += ids
    }

    private fun model() = RealMoviesViewModel(
        FakeGate(calls), settings, movies, FakeHistoryStore(calls), catalog, FakeJobStore(calls), FakeSyncQueue(calls),
        FakeUserStore(calls), RealMovieLanguages(), FakeDeviceFacts(calls),
    )

    private suspend fun <T> StateFlow<T>.await(wanted: (T) -> Boolean): T = withTimeout(20_000) { first(wanted) }

    private suspend fun onMain(action: () -> Unit) = withContext(Dispatchers.Main) { action() }

    private fun numbers(row: MovieRow) = row.movies.map { it.name.title.removePrefix("Movie ").toLong() }

    private fun MoviesState.shown() = rows.associate { it.genre to numbers(it) }

    private suspend fun RealMoviesViewModel.opened(): MoviesState {
        onMain { open() }
        return state.await { it.content == MoviesState.Content.MOVIES }
    }

    @Test
    fun theRowsStandInTheirOrderAndARowWithoutAMovieIsLeftOut() = runBlocking<Unit> {
        categories("DE - SPORT", "DE - HORROR/THRILLER", "DE - 2024", "DE - DRAMA", "DE - ACTION")
        save("DE - SPORT", listOf(1))
        save("DE - HORROR/THRILLER", listOf(2))
        save("DE - 2024", listOf(3))
        save("DE - DRAMA", listOf(4))
        save("DE - ACTION", listOf(5))

        val rows = model().opened().rows

        assertEquals(listOf(null, Genre.ACTION, Genre.DRAMA, Genre.THRILLER, Genre.HORROR, Genre.SPORTS), rows.map { it.genre })
        assertEquals(listOf(listOf(5L, 4L, 3L, 2L), listOf(5L), listOf(4L), listOf(2L), listOf(2L), listOf(1L)), rows.map(::numbers))
    }

    @Test
    fun aRowSaysThatThereIsMoreOnlyFromTheMovieAfterItsLength() = runBlocking<Unit> {
        val length = Tunables.MOVIE_ROW_MAX.toLong()
        categories("DE - COMEDY")
        save("DE - COMEDY", 1..length)
        val model = model()

        assertEquals(listOf(false, false), model.opened().rows.map { it.hasMore })

        save("DE - COMEDY", listOf(length + 1))
        onMain { model.open() }
        val rows = model.state.await { numbers(it.rows.first()).first() == length + 1 }.rows
        assertEquals(listOf(true, true), rows.map { it.hasMore })
        assertEquals(listOf(Tunables.MOVIE_ROW_MAX, Tunables.MOVIE_ROW_MAX), rows.map { it.movies.size })
    }

    @Test
    fun whileTheListLoadsNewMoviesAppearUntilTheUserMoves() = runBlocking<Unit> {
        categories("DE - COMEDY", "DE - DRAMA")
        save("DE - COMEDY", listOf(1))
        val model = model()
        model.opened()
        save("DE - DRAMA", listOf(2))
        status.value = status(PartState.Loading(2))
        val before = model.state.await { it.rows.size == 3 }.rows

        onMain { model.userMoved() }
        save("DE - DRAMA", listOf(3))
        // Two further changes of the load. The second one is heard only after all that the first one started.
        status.value = status(PartState.Waiting, channels = PartState.Failed(SyncProblem.WRONG_LOGIN))
        model.state.await { it.problem != null }
        status.value = status(PartState.Loading(3))
        model.state.await { it.problem == null }
        assertEquals(before, model.state.value.rows)

        onMain { model.open() }
        val after = model.state.await { it.rows != before }
        assertEquals(listOf(3L, 2L, 1L), numbers(after.rows.first()))
    }

    @Test
    fun anotherLanguageChangesEveryRow() = runBlocking<Unit> {
        categories("DE - COMEDY", "DE - DRAMA", "FR - COMEDY", "FR - SPORT")
        save("DE - COMEDY", listOf(1))
        save("DE - DRAMA", listOf(2))
        save("FR - COMEDY", listOf(3))
        save("FR - SPORT", listOf(4))
        val model = model()
        val german = model.opened()
        assertEquals("de", german.language)
        assertEquals(mapOf(null to listOf(2L, 1L), Genre.COMEDY to listOf(1L), Genre.DRAMA to listOf(2L)), german.shown())

        // The user had moved, which does not keep the old rows.
        onMain {
            model.userMoved()
            model.chooseLanguage("fr")
        }

        val french = model.state.await { it.language == "fr" }
        assertEquals(mapOf(null to listOf(3L), Genre.COMEDY to listOf(3L), Genre.SPORTS to listOf(4L)), french.shown())
    }

    @Test
    fun theMovieListGivesEveryMovieOfItsRowOnce() = runBlocking<Unit> {
        val count = Tunables.PAGE_MOVIES * 2L + 5
        categories("DE - COMEDY", "FR - COMEDY", "DE - SPORT")
        // Three movies share each time, so that pages end inside such a group.
        save("DE - COMEDY", 1..count) { it / 3 }
        save("FR - COMEDY", listOf(500))
        save("DE - SPORT", listOf(600))
        val list = RealMovieListViewModel(FakeGate(calls), settings, movies)
        val newestFirst = (1..count).sortedWith(compareByDescending<Long> { it / 3 }.thenByDescending { it })

        suspend fun all(genre: Genre?, language: String?): List<Long> {
            onMain { list.open(genre, language) }
            var state = list.state.await { !it.reading && it.genre == genre && it.language == language }
            while (state.hasMore) {
                val size = state.movies.size
                onMain {
                    list.showMore()
                    list.showMore()
                }
                state = list.state.await { it.movies.size > size }
            }
            return state.movies.map { it.name.title.removePrefix("Movie ").toLong() }
        }

        assertEquals(newestFirst, all(Genre.COMEDY, "de"))
        assertEquals(listOf(500L) + newestFirst, all(Genre.COMEDY, null))
        // "Recently added" is without the recorded match, which stands in Sports.
        assertEquals(newestFirst, all(null, "de"))
        assertEquals(listOf(600L), all(Genre.SPORTS, "de"))
    }
}
