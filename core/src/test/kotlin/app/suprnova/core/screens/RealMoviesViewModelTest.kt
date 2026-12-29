package app.suprnova.core.screens

import app.suprnova.core.catalog.MovieName
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCatalogStore
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeJobStore
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.profiles.Filter
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.ListState
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieKey
import app.suprnova.core.storage.MovieRows
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** Does Movies show what is stored, fill itself during the first load, and otherwise stand still? */
@OptIn(ExperimentalCoroutinesApi::class)
class RealMoviesViewModelTest {
    private val calls = Calls()
    private val settings = SettingsInMemory(calls)
    private val movies = Movies()
    private val status = MutableStateFlow(status(PartState.Waiting))
    private val jobs = MutableStateFlow(emptyList<JobState>())
    private val main = StandardTestDispatcher()

    @Before fun prepare() {
        Dispatchers.setMain(main)
        settings.values[SettingName.ACCOUNT_IN_USE] = "5"
        settings.values[SettingName.PROFILE_IN_USE] = "2"
        calls.set("filter", Filter(ProfileId(2), showsAdult = false, kidsOnly = false, ageLimit = null))
        calls.set("status", status)
        calls.set("jobs", jobs)
        listIsRead(false)
    }

    @After fun end() = Dispatchers.resetMain()

    /** The stored movies, newest first: the higher the number, the newer. */
    private class Movies : MovieStore {
        var count = 0
        var reads = 0

        override suspend fun newest(filter: Filter, account: AccountId, after: MovieKey?, limit: Int): MovieRows {
            reads++
            val from = after?.movie?.minus(1) ?: count.toLong()
            val page = (from downTo 1).take(limit).map(::card)
            val next = page.lastOrNull()?.takeIf { it.movie.value > 1 }?.let { MovieKey(it.movie.value, it.movie.value) }
            return MovieRows(page, next)
        }

        override suspend fun movie(filter: Filter, movie: MovieId) = card(movie.value)

        fun card(id: Long) =
            MovieCard(MovieId(id), MovieName("Movie $id", null, null, null), null, null, null, PosterSource(AccountId(5), null, "Movie $id"))
    }

    private fun status(movies: PartState) =
        CatalogStatus(mapOf(CatalogPart.MOVIES to movies), running = true, catalogSuccess = null, guideSuccess = null, guideMissed = false)

    private fun listIsRead(read: Boolean) = calls.set("listState", ListState(null, 0, false, if (read) 100L else null, null))

    private fun job(problem: SyncProblem?) =
        JobState(DueStep(AccountId(5), SyncStep.MOVIES), lastTry = 1, lastSuccess = null, failedRounds = 1, lastProblem = problem)

    private fun model(block: suspend TestScope.(RealMoviesViewModel) -> Unit) = runTest(main) {
        val model = RealMoviesViewModel(FakeGate(calls), settings, movies, FakeCatalogStore(calls), FakeJobStore(calls), FakeSyncQueue(calls))
        block(model)
    }

    private fun TestScope.opened(model: RealMoviesViewModel): MoviesState {
        model.open()
        testScheduler.advanceUntilIdle()
        return model.state.value
    }

    private fun RealMoviesViewModel.ids() = state.value.movies.map { it.movie.value }

    @Test fun beforeTheFirstReadOnlyTheTitleShows() = model {
        assertEquals(Content.READING, it.state.value.content)
    }

    @Test fun storedMoviesShowWithoutContinueWatching() = model {
        movies.count = 3
        listIsRead(true)
        val state = opened(it)
        assertEquals(Content.MOVIES, state.content)
        assertEquals(listOf(3L, 2L, 1L), it.ids())
        assertEquals(emptyList<Any>(), state.continueWatching)
        assertEquals(false, state.hasMore)
        assertEquals("listState" to listOf(AccountId(5), ListType.MOVIE), calls.made.first { made -> made.first == "listState" })
    }

    @Test fun aListReadToItsEndWithoutAMovieIsNone() = model {
        listIsRead(true)
        assertEquals(Content.NONE, opened(it).content)
    }

    @Test fun aListThatWasNeverReadIsLoading() = model {
        assertEquals(Content.LOADING, opened(it).content)
    }

    @Test fun aFailedLastTryIsFailed() = model {
        jobs.value = listOf(job(SyncProblem.REFUSED))
        assertEquals(Content.FAILED, opened(it).content)
    }

    @Test fun loadingFailsAndRecoversByItself() = model {
        opened(it)
        jobs.value = listOf(job(SyncProblem.NO_ANSWER))
        testScheduler.advanceUntilIdle()
        assertEquals(Content.FAILED, it.state.value.content)
        movies.count = 2
        status.value = status(PartState.Loading(2))
        testScheduler.advanceUntilIdle()
        assertEquals(Content.MOVIES, it.state.value.content)
    }

    @Test fun loadingChangesToMoviesByItselfAndTheFirstPageFillsWhileTheListIsRead() = model {
        assertEquals(Content.LOADING, opened(it).content)
        movies.count = 2
        status.value = status(PartState.Loading(2))
        testScheduler.advanceUntilIdle()
        assertEquals(Content.MOVIES, it.state.value.content)
        movies.count = 5
        status.value = status(PartState.Loading(5))
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(5L, 4L, 3L, 2L, 1L), it.ids())
    }

    @Test fun theEndOfTheFirstReadIsReadOnceMoreAndLaterChangesAreNot() = model {
        movies.count = 2
        status.value = status(PartState.Loading(2))
        opened(it)
        movies.count = 3
        listIsRead(true)
        status.value = status(PartState.Done)
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(3L, 2L, 1L), it.ids())
        // A daily sync adds a movie. It shows at the next open.
        movies.count = 4
        status.value = status(PartState.Loading(4))
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(3L, 2L, 1L), it.ids())
        opened(it)
        assertEquals(listOf(4L, 3L, 2L, 1L), it.ids())
    }

    @Test fun showMoreAddsPagesAndTheListThenStandsStill() = model {
        movies.count = 150
        opened(it)
        assertEquals(60, it.state.value.movies.size)
        assertEquals(true, it.state.value.hasMore)
        it.showMore()
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals((150L downTo 31L).toList(), it.ids())
        // Still being read, but the user moved down.
        movies.count = 160
        status.value = status(PartState.Loading(160))
        testScheduler.advanceUntilIdle()
        assertEquals((150L downTo 31L).toList(), it.ids())
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals((150L downTo 1L).toList(), it.ids())
        assertEquals(false, it.state.value.hasMore)
        val reads = movies.reads
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals(reads, movies.reads)
    }

    @Test fun aNewOpenStartsAtTheFirstPageAgain() = model {
        movies.count = 100
        listIsRead(true)
        opened(it)
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals(100, it.state.value.movies.size)
        assertEquals(60, opened(it).movies.size)
    }
}
