package app.suprnova.core.screens

import androidx.lifecycle.ViewModelStore
import app.suprnova.core.R
import app.suprnova.core.catalog.MovieName
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.MovieDetails
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.PosterSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Permit
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeJobStore
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeTitlePlayer
import app.suprnova.core.parts.FakeXcApi
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.JobState
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieAlphaKey
import app.suprnova.core.storage.MovieAlphaRows
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.PlayableMovie
import app.suprnova.core.storage.StoredDetails
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import app.suprnova.core.testing.FakeClock
import app.suprnova.core.xc.ListResult
import app.suprnova.core.xc.XcApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Call
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Does the page show the list's facts, then the stored details, then the answer, and does its request end with it? */
@OptIn(ExperimentalCoroutinesApi::class)
class RealMoviePageViewModelTest {
    private val calls = Calls()

    /** What the player was told. */
    private val player = Calls()
    private val settings = SettingsInMemory(calls)
    private val movies = Movies()
    private val details = Details()
    private val history = Places()
    private val api = Api()
    private val status = MutableStateFlow(status(PartState.Waiting))
    private val jobs = MutableStateFlow(emptyList<JobState>())
    private val connections = FakeConnections(calls)
    private val clock = FakeClock(1_000_000_000)
    private val main = StandardTestDispatcher()
    private val permit = OpenPermit()
    private val kept = Tunables.DETAILS_KEPT.inWholeSeconds
    private val filter = Filter(ProfileId(2), showsAdult = false, kidsOnly = false, ageLimit = null)
    private val movie = MovieId(1)
    private val card = MovieCard(movie, MovieName("Paper Harbor", null, 2024, null), 2024, "Drama", 7.0, PosterSource(AccountId(5), null, "Paper Harbor"))
    private val told = MovieDetails("Plot", "Cast", "Drama", 2024, 7.4, 6600, null, null, "mkv")

    @Before fun prepare() {
        Dispatchers.setMain(main)
        settings.values[SettingName.PROFILE_IN_USE] = "2"
        calls.set("filter", filter)
        calls.set("status", status)
        calls.set("jobs", jobs)
        calls.set("openForSync", permit)
        movies.there = PlayableMovie(card, AccountId(5), 1015, "mkv")
        api.answer.complete(ListResult.Complete(told))
    }

    @After fun end() = Dispatchers.resetMain()

    private class Movies : MovieStore {
        var there: PlayableMovie? = null
        override suspend fun movieToPlay(filter: Filter, movie: MovieId): PlayableMovie? = there
        override suspend fun movie(filter: Filter, movie: MovieId): MovieCard? = there?.card
        override suspend fun newest(filter: Filter, account: AccountId, language: String?, after: app.suprnova.core.storage.MovieKey?, limit: Int) =
            error("The page lists nothing")
        override suspend fun alphabetical(filter: Filter, account: AccountId, language: String?, after: MovieAlphaKey?, limit: Int): MovieAlphaRows =
            error("The page lists nothing")
        override suspend fun languages(filter: Filter, account: AccountId) = error("The page lists nothing")
    }

    private class Details : DetailsStore {
        var stored: StoredDetails? = null
        override suspend fun details(movie: MovieId): StoredDetails? = stored
        override suspend fun saveDetails(movie: MovieId, details: MovieDetails, at: Long): Written<Unit> {
            stored = StoredDetails(details, at)
            return Written.Ok(Unit)
        }
    }

    private class Places : HistoryStore {
        val there = MutableStateFlow<Place?>(null)
        override suspend fun place(profile: ProfileId, movie: MovieId): Place? = there.value.also { check(profile == ProfileId(2)) }
        override fun continueWatching(filter: Filter, account: AccountId) = there.map { emptyList<MovieInProgress>() }
        override suspend fun savePlace(profile: ProfileId, movie: MovieId, place: Place, at: Long) = error("The page saves no place")
    }

    /** Answers when [answer] is completed, and counts the requests and those that were canceled. */
    private class Api(private val other: XcApi = FakeXcApi()) : XcApi by other {
        var answer = CompletableDeferred<ListResult<MovieDetails>>()
        val asked = mutableListOf<Long>()
        var canceled = 0

        override suspend fun movieDetails(permit: Permit, account: AccountId, movie: Long): ListResult<MovieDetails> {
            asked += movie
            val asking = answer
            var answered = false
            return try {
                asking.await().also { answered = true }
            } finally {
                if (!answered) canceled++
            }
        }
    }

    private class OpenPermit : Permit {
        override val wasBesideOthers = false
        var closed = 0
        override val isOpen: Boolean get() = closed == 0
        override fun requests(client: OkHttpClient): Call.Factory = error("No request is sent")
        override fun close() { closed++ }
    }

    private fun model() = RealMoviePageViewModel(
        FakeGate(calls), settings, movies, details, history, api, connections, FakeJobStore(calls), FakeSyncQueue(calls), FakeTitlePlayer(player), clock,
    )

    /** Also ends the models, so that no test leaves a collector behind. */
    private fun pageTest(test: suspend TestScope.(ViewModelStore, RealMoviePageViewModel) -> Unit) = runTest(main) {
        val store = ViewModelStore()
        val model = model().also { store.put("page", it) }
        test(store, model)
        store.clear()
    }

    private fun TestScope.opened(model: RealMoviePageViewModel): MoviePageState {
        model.open(movie)
        advanceUntilIdle()
        return model.state.value
    }

    @Test
    fun theListShowsFirstThenTheAnswerAndItIsStored() = pageTest { _, model ->
        api.answer = CompletableDeferred()
        assertNull(model.state.value.card)
        assertTrue(model.state.value.reading)
        assertEquals(MoviePageState(card, null, reading = true, problem = null), opened(model))
        assertEquals(listOf(1015L), api.asked)
        assertTrue("openForSync" to listOf(AccountId(5), true) in calls.made)
        api.answer.complete(ListResult.Complete(told))
        advanceUntilIdle()
        assertEquals(MoviePageState(card, told, reading = false, problem = null), model.state.value)
        assertEquals(StoredDetails(told, clock.seconds), details.stored)
        assertEquals(1, permit.closed)
    }

    @Test
    fun storedDetailsAreAskedAgainOnlyAfterTheirTime() = pageTest { _, model ->
        val old = told.copy(plot = "Old")
        details.stored = StoredDetails(old, clock.seconds - kept + 1)
        assertEquals(MoviePageState(card, old, reading = false, problem = null), opened(model))
        assertEquals(emptyList<Long>(), api.asked)

        details.stored = StoredDetails(old, clock.seconds - kept)
        api.answer = CompletableDeferred()
        assertEquals(MoviePageState(card, old, reading = true, problem = null), opened(model))
        api.answer.complete(ListResult.Complete(told))
        advanceUntilIdle()
        assertEquals(told, model.state.value.details)
    }

    @Test
    fun aFailureKeepsStoredDetails() = pageTest { _, model ->
        details.stored = StoredDetails(told, 0)
        api.answer = CompletableDeferred(ListResult.Failed(SyncProblem.NO_ANSWER))
        assertEquals(MoviePageState(card, told, reading = false, problem = null), opened(model))
        assertEquals(0L, details.stored?.askedAt)
    }

    @Test
    fun aFailureWithoutDetailsSaysSoAndTheNextOpenTriesAgain() = pageTest { _, model ->
        api.answer = CompletableDeferred(ListResult.Failed(SyncProblem.NOT_A_LIST))
        assertEquals(R.string.movie_page_failed, opened(model).problem?.id)
        assertEquals(card, model.state.value.card)
        assertNull(details.stored)
        api.answer = CompletableDeferred(ListResult.Complete(told))
        assertEquals(MoviePageState(card, told, reading = false, problem = null), opened(model))
    }

    @Test
    fun withoutAConnectionNothingIsAsked() = pageTest { _, model ->
        calls.set("openForSync", null)
        assertEquals(R.string.movie_page_failed, opened(model).problem?.id)
        assertEquals(emptyList<Long>(), api.asked)
    }

    @Test
    fun theRequestEndsWhenThePageIsLeft() = pageTest { store, model ->
        api.answer = CompletableDeferred()
        opened(model)
        store.clear()
        advanceUntilIdle()
        assertEquals(1, api.canceled)
        assertEquals(1, permit.closed)
        assertNull(details.stored)
    }

    @Test
    fun aMovieThatIsNotThereSaysSo() = pageTest { _, model ->
        movies.there = null
        assertEquals(MoviePageState(null, null, reading = false, problem = null), opened(model))
        assertEquals(emptyList<Long>(), api.asked)
    }

    @Test
    fun aMovieThatLeavesTheCatalogSaysSoAndItsRequestEnds() = pageTest { _, model ->
        api.answer = CompletableDeferred()
        opened(model)
        // A step of the list that changes nothing for this movie.
        status.value = status(PartState.Loading(10))
        advanceUntilIdle()
        assertEquals(card, model.state.value.card)
        movies.there = null
        status.value = status(PartState.Done)
        advanceUntilIdle()
        assertEquals(MoviePageState(null, null, reading = false, problem = null), model.state.value)
        assertEquals(1, api.canceled)
        assertEquals(1, permit.closed)
    }

    private fun status(movies: PartState) = CatalogStatus(mapOf(CatalogPart.MOVIES to movies), running = true, catalogSuccess = null, guideSuccess = null, guideMissed = false)

    @Test
    fun playStartsTheMovieFromItsBeginningAndEndsTheRequest() = pageTest { _, model ->
        model.play()
        assertEquals("nothing is shown yet", emptyList<Any>(), player.made)
        api.answer = CompletableDeferred()
        opened(model)
        model.play()
        advanceUntilIdle()
        assertEquals(listOf("play" to listOf(filter, movie, 0L)), player.made)
        assertEquals(1, api.canceled)
        assertEquals(1, permit.closed)
    }

    @Test
    fun aMovieThatIsGoneDoesNotPlay() = pageTest { _, model ->
        opened(model)
        movies.there = null
        status.value = status(PartState.Done)
        advanceUntilIdle()
        assertNull(model.state.value.card)
        model.play()
        assertEquals(emptyList<Any>(), player.made)
    }

    private fun starts() = player.made.filter { it.first == "play" }.map { it.second.last() }

    @Test
    fun thePlaceShowsWithTheMovieAndPlayGoesOnThere() = pageTest { _, model ->
        history.there.value = Place(1_500_000, 6_600_000)
        assertEquals(Place(1_500_000, 6_600_000), opened(model).place)
        model.play()
        opened(model)
        model.playFromStart()
        history.there.value = null
        assertNull(opened(model).place)
        model.play()
        assertEquals(listOf<Any?>(1_500_000L, 0L, 0L), starts())
    }

    @Test
    fun aPlaceThatIsSavedAfterThePageWasReadShowsToo() = pageTest { _, model ->
        opened(model)
        history.there.value = Place(90_000, 0)
        advanceUntilIdle()
        assertEquals(Place(90_000, 0), model.state.value.place)
        model.play()
        assertEquals(listOf<Any?>(90_000L), starts())
    }

    @Test
    fun aNumberThatGetsAnotherMovieShowsThatOneWithItsOwnPlace() = pageTest { _, model ->
        history.there.value = Place(1_500_000, 6_600_000)
        opened(model)
        val other = card.copy(name = card.name.copy(title = "Glass Orchard"))
        movies.there = PlayableMovie(other, AccountId(5), 1015, "mkv")
        history.there.value = null
        status.value = status(PartState.Loading(10))
        advanceUntilIdle()
        assertEquals(other, model.state.value.card)
        assertNull(model.state.value.place)
        model.play()
        assertEquals(listOf<Any?>(0L), starts())
    }
}
