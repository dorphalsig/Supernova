package app.suprnova.core.screens

import app.suprnova.core.catalog.MovieName
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListType
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Written
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.SyncStep
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCatalogStore
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeHistoryStore
import app.suprnova.core.parts.FakeJobStore
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.profiles.Filter
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.storage.DueStep
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.ListState
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieAlphaKey
import app.suprnova.core.storage.MovieAlphaRows
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.MovieKey
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.MovieRows
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.Profile
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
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
    private val inProgress = MutableStateFlow(emptyList<MovieInProgress>())
    private val owner = Profile(ProfileId(2), ProfileType.OWNER, "", 0, false, null, null, null, null, null, null, emptyList())

    @Before fun prepare() {
        Dispatchers.setMain(main)
        settings.values[SettingName.ACCOUNT_IN_USE] = "5"
        settings.values[SettingName.PROFILE_IN_USE] = "2"
        calls.set("filter", Filter(ProfileId(2), showsAdult = false, kidsOnly = false, ageLimit = null))
        calls.set("status", status)
        calls.set("jobs", jobs)
        calls.set("continueWatching", inProgress)
        calls.set("saveMovieLanguage", Written.Ok(Unit))
        stored(choice = null)
        deviceSpeaks("en")
        listIsRead(false)
    }

    @After fun end() = Dispatchers.resetMain()

    private fun stored(choice: String?) = calls.set("profile", flowOf(owner.copy(movieLanguage = choice)))

    private fun deviceSpeaks(vararg languages: String) = calls.set("languages", languages.toList())

    /** In-memory movie store for the recency and alphabetical queries used by the view models. */
    private class Movies : MovieStore {
        override suspend fun movieToPlay(filter: Filter, movie: MovieId) = error("Movies plays nothing")

        var count = 0
        var reads = 0
        var languageOf: (Long) -> String = { "en" }

        /** Set to hold back the next read of a page until it completes. */
        var gate: CompletableDeferred<Unit>? = null

        override suspend fun newest(filter: Filter, account: AccountId, language: String?, after: MovieKey?, limit: Int): MovieRows {
            reads++
            gate?.also { gate = null }?.await()
            val from = after?.movie?.minus(1) ?: count.toLong()
            val wanted = (from downTo 1).filter { language == null || languageOf(it) == language }
            val page = wanted.take(limit).map(::card)
            val next = page.lastOrNull()?.takeIf { wanted.size > limit }?.let { MovieKey(it.movie.value, it.movie.value) }
            return MovieRows(page, next)
        }

        override suspend fun alphabetical(
            filter: Filter, account: AccountId, language: String?, after: MovieAlphaKey?, limit: Int,
        ): MovieAlphaRows {
            reads++
            gate?.also { gate = null }?.await()
            val wanted = (1L..count)
                .filter { language == null || languageOf(it) == language }
                .map(::card)
                .sortedWith(compareBy({ it.name.title.lowercase() }, { it.movie.value }))
            val from = after?.let { key ->
                wanted.indexOfFirst { it.movie.value == key.movie && it.name.title.lowercase() == key.sortKey } + 1
            } ?: 0
            val page = wanted.drop(from).take(limit)
            val next = page.lastOrNull()?.takeIf { wanted.size > from + limit }
                ?.let { MovieAlphaKey(it.name.title.lowercase(), it.movie.value) }
            return MovieAlphaRows(page, next)
        }

        override suspend fun languages(filter: Filter, account: AccountId) = (1L..count).map(languageOf).distinct()

        override suspend fun movie(filter: Filter, movie: MovieId) = card(movie.value)

        fun card(id: Long) =
            MovieCard(MovieId(id), MovieName("Movie $id", null, null, null), null, null, null, PosterSource(AccountId(5), null, "Movie $id"))
    }

    private fun status(movies: PartState, channels: PartState = PartState.Done) = CatalogStatus(
        mapOf(CatalogPart.CHANNELS to channels, CatalogPart.MOVIES to movies), running = true, catalogSuccess = null,
        guideSuccess = null, guideMissed = false,
    )

    private fun listIsRead(read: Boolean) = calls.set("listState", ListState(null, 0, false, if (read) 100L else null, null))

    private fun job(problem: SyncProblem?) =
        JobState(DueStep(AccountId(5), SyncStep.MOVIES), lastTry = 1, lastSuccess = null, failedRounds = 1, lastProblem = problem)

    private fun model(block: suspend TestScope.(RealMoviesViewModel) -> Unit) = runTest(main) {
        block(newModel())
    }

    private fun newModel() = RealMoviesViewModel(
        FakeGate(calls), settings, movies, FakeHistoryStore(calls), FakeCatalogStore(calls), FakeJobStore(calls), FakeSyncQueue(calls), FakeUserStore(calls),
        RealMovieLanguages(), FakeDeviceFacts(calls),
    )

    private fun TestScope.chosen(model: RealMoviesViewModel, language: String?): MoviesState {
        model.chooseLanguage(language)
        testScheduler.advanceUntilIdle()
        return model.state.value
    }

    /** Movies 1 to 10: the even ones German, the others French. */
    private fun germanAndFrench() {
        movies.count = 10
        movies.languageOf = { if (it % 2 == 0L) "de" else "fr" }
        listIsRead(true)
    }

    private fun TestScope.opened(model: RealMoviesViewModel): MoviesState {
        model.open()
        testScheduler.advanceUntilIdle()
        return model.state.value
    }

    private fun RealMoviesViewModel.ids() = state.value.movies.map { it.movie.value }
    private fun alphabeticalIds(ids: Iterable<Long>) = ids.sortedBy { "movie $it" }

    @Test fun beforeTheFirstReadOnlyTheTitleShows() = model {
        assertEquals(Content.READING, it.state.value.content)
    }

    @Test fun storedMoviesShowWithoutContinueWatching() = model {
        movies.count = 3
        listIsRead(true)
        val state = opened(it)
        assertEquals(Content.MOVIES, state.content)
        assertEquals(alphabeticalIds(1L..3L), it.ids())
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

    @Test fun aRefusedLoginFailsTheMoviesAlthoughTheirLineOnlyWaits() = model {
        opened(it)
        status.value = status(PartState.Waiting, channels = PartState.Failed(SyncProblem.WRONG_LOGIN))
        testScheduler.advanceUntilIdle()
        assertEquals(Content.FAILED, it.state.value.content)
        assertEquals(SyncProblem.WRONG_LOGIN, it.state.value.problem)
        assertEquals("also at the next open", SyncProblem.WRONG_LOGIN, opened(it).problem)
        status.value = status(PartState.Waiting, channels = PartState.Loading(0))
        testScheduler.advanceUntilIdle()
        assertEquals(Content.LOADING, it.state.value.content)
        assertEquals(null, it.state.value.problem)
    }

    @Test fun anotherProblemOfTheChannelsDoesNotFailTheMovies() = model {
        status.value = status(PartState.Waiting, channels = PartState.Failed(SyncProblem.TOO_MANY_REQUESTS))
        val state = opened(it)
        assertEquals(Content.LOADING, state.content)
        assertEquals(null, state.problem)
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
        assertEquals(alphabeticalIds(1L..5L), it.ids())
    }

    @Test fun theEndOfTheFirstReadIsReadOnceMoreAndLaterChangesAreNot() = model {
        movies.count = 2
        status.value = status(PartState.Loading(2))
        opened(it)
        movies.count = 3
        listIsRead(true)
        status.value = status(PartState.Done)
        testScheduler.advanceUntilIdle()
        assertEquals(alphabeticalIds(1L..3L), it.ids())
        // A daily sync adds a movie. It shows at the next open.
        movies.count = 4
        status.value = status(PartState.Loading(4))
        testScheduler.advanceUntilIdle()
        assertEquals(alphabeticalIds(1L..3L), it.ids())
        opened(it)
        assertEquals(alphabeticalIds(1L..4L), it.ids())
    }

    @Test fun showMoreAddsPagesAndTheListThenStandsStill() = model {
        movies.count = 150
        opened(it)
        assertEquals(60, it.state.value.movies.size)
        assertEquals(true, it.state.value.hasMore)
        it.showMore()
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals(alphabeticalIds(1L..150L).take(120), it.ids())
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals(alphabeticalIds(1L..150L), it.ids())
        assertEquals(false, it.state.value.hasMore)
        val reads = movies.reads
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals(reads, movies.reads)
    }

    @Test fun theFirstOpenShowsTheMoviesOfTheDevicesLanguage() = model {
        germanAndFrench()
        deviceSpeaks("de")
        val state = opened(it)
        assertEquals("de", state.language)
        assertEquals(alphabeticalIds(2L..10L step 2), it.ids())
        assertEquals(setOf("de", "fr"), state.languages.toSet())
        assertEquals(listOf("de"), state.own)
    }

    @Test fun theSecondLanguageOfTheDeviceCountsIfTheFirstHasNoMovie() = model {
        germanAndFrench()
        deviceSpeaks("pl", "fr", "de")
        val state = opened(it)
        assertEquals("fr", state.language)
        assertEquals(listOf("fr", "de"), state.own)
    }

    @Test fun withoutAMovieInAnOwnLanguageAllShow() = model {
        germanAndFrench()
        deviceSpeaks("it")
        val state = opened(it)
        assertEquals(null, state.language)
        assertEquals(10, state.movies.size)
        assertEquals(emptyList<String>(), state.own)
    }

    @Test fun aSwedishDeviceWithoutSwedishMoviesShowsNordic() = model {
        movies.count = 4
        movies.languageOf = { id -> if (id < 3) "nordic" else "en" }
        deviceSpeaks("sv")
        assertEquals("nordic", opened(it).language)
        assertEquals(alphabeticalIds(1L..2L), it.ids())
    }

    @Test fun aChoiceIsSavedAndIsThereAfterARestart() = model {
        germanAndFrench()
        deviceSpeaks("de")
        opened(it)
        assertEquals("fr", chosen(it, "fr").language)
        assertEquals(alphabeticalIds(1L..10L step 2), it.ids())
        assertEquals("saveMovieLanguage" to listOf(ProfileId(2), "fr"), calls.made.last { made -> made.first == "saveMovieLanguage" })
        stored(choice = "fr")
        assertEquals("fr", opened(newModel()).language)
    }

    @Test fun allLanguagesAndNotStatedAreChoicesToo() = model {
        movies.count = 4
        movies.languageOf = { id -> if (id == 1L) "" else "de" }
        deviceSpeaks("de")
        opened(it)
        assertEquals(null, chosen(it, null).language)
        assertEquals("saveMovieLanguage" to listOf(ProfileId(2), "*"), calls.made.last { made -> made.first == "saveMovieLanguage" })
        assertEquals("", chosen(it, "").language)
        assertEquals(listOf(1L), it.ids())
        assertEquals("saveMovieLanguage" to listOf(ProfileId(2), ""), calls.made.last { made -> made.first == "saveMovieLanguage" })
        stored(choice = "*")
        assertEquals(null, opened(newModel()).language)
        stored(choice = "")
        assertEquals("", opened(newModel()).language)
    }

    @Test fun aChoiceWhoseLastMovieIsGoneGivesWayToTheRuleOfTheFirstOpen() = model {
        germanAndFrench()
        deviceSpeaks("de")
        stored(choice = "pl")
        assertEquals("de", opened(it).language)
    }

    @Test fun duringTheFirstLoadTheOwnLanguageMayArriveLateButAChoiceStays() = model {
        deviceSpeaks("de")
        movies.count = 2
        movies.languageOf = { id -> if (id <= 2) "fr" else "de" }
        status.value = status(PartState.Loading(2))
        assertEquals(null, opened(it).language)
        movies.count = 4
        status.value = status(PartState.Loading(4))
        testScheduler.advanceUntilIdle()
        assertEquals("de", it.state.value.language)
        assertEquals(alphabeticalIds(3L..4L), it.ids())
        chosen(it, "fr")
        movies.count = 6
        status.value = status(PartState.Loading(6))
        testScheduler.advanceUntilIdle()
        assertEquals("fr", it.state.value.language)
        assertEquals(alphabeticalIds(1L..2L), it.ids())
    }

    @Test fun theOldMoviesStayUntilTheNewOnesAreThereAndALaterChoiceWins() = model {
        germanAndFrench()
        deviceSpeaks("de")
        opened(it)
        val held = CompletableDeferred<Unit>()
        movies.gate = held
        assertEquals("de", chosen(it, "fr").language)
        assertEquals(alphabeticalIds(2L..10L step 2), it.ids())
        assertEquals(null, chosen(it, null).language)
        held.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(null, it.state.value.language)
        assertEquals(10, it.state.value.movies.size)
    }

    @Test fun furtherPagesAreOfTheChosenLanguage() = model {
        movies.count = 300
        movies.languageOf = { id -> if (id % 2 == 0L) "de" else "fr" }
        listIsRead(true)
        opened(it)
        chosen(it, "fr")
        it.showMore()
        testScheduler.advanceUntilIdle()
        assertEquals(alphabeticalIds(1L..299L step 2).take(120), it.ids())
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

    @Test fun continueWatchingIsThereBeforeTheMoviesAndFollowsThePlaces() = model { model ->
        movies.count = 3
        listIsRead(true)
        inProgress.value = listOf(MovieInProgress(movies.card(2), Place(90_000, 0)))
        val gate = CompletableDeferred<Unit>()
        movies.gate = gate
        assertEquals(inProgress.value, opened(model).continueWatching)
        assertEquals(Content.READING, model.state.value.content)
        gate.complete(Unit)
        testScheduler.advanceUntilIdle()
        assertEquals(inProgress.value, model.state.value.continueWatching)
        // After watching another movie, without a new open.
        inProgress.value = listOf(MovieInProgress(movies.card(1), Place(120_000, 0))) + inProgress.value
        testScheduler.advanceUntilIdle()
        assertEquals(listOf(1L, 2L), model.state.value.continueWatching.map { it.card.movie.value })
        assertEquals("the wall stands still", 1, movies.reads)
    }
}
