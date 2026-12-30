package app.suprnova.core.screens

import androidx.lifecycle.viewModelScope
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.catalog.RealMovieGenres
import app.suprnova.core.catalog.RealMovieLanguages
import app.suprnova.core.catalog.RealMovieTitles
import app.suprnova.core.catalog.sortedChannel
import app.suprnova.core.common.ListType
import app.suprnova.core.storage.RealHistoryStore
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Tunables
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeCleanup
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeTuner
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.profiles.Filter
import app.suprnova.core.screens.HomeState.Content
import app.suprnova.core.storage.ChannelData
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.ListState
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.RealCatalogStore
import app.suprnova.core.storage.RealLiveStore
import app.suprnova.core.storage.RealMovieStore
import app.suprnova.core.storage.RealUserStore
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import java.util.concurrent.Executors

/** Does Home show what is stored and nothing else, row by row, and follow the database? It runs on the real stores. */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(AndroidJUnit4::class)
class RealHomeViewModelTest {
    private val calls = Calls()
    private val data = ChannelData()
    private val profile = ProfileId(1)
    private val account = data.account
    private val users = RealUserStore(data.database, FakeCleanup(calls), Dispatchers.Default)
    private val live = RealLiveStore(data.database, Dispatchers.Default) { ZoneId.of("UTC") }
    private val catalog = RealCatalogStore(data.database, FakeCleanup(calls), RealMovieTitles(), RealMovieLanguages(), RealMovieGenres(), Dispatchers.Default) { 1 }
    private val movies = RealMovieStore(data.database, RealMovieTitles(), Dispatchers.Default)
    private val settings = SettingsInMemory(calls)
    private val places = RealHistoryStore(data.database, FakeCleanup(Calls().apply { set("freeSpace", false) }), RealMovieTitles(), Dispatchers.Default)

    /** What Home reads the places from. */
    private var history: HistoryStore = places
    private val status = MutableStateFlow(status())
    private val player = MutableStateFlow<PlayerState>(PlayerState.Idle)
    private val main = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val model by lazy {
        RealHomeViewModel(
            FakeGate(calls), settings, live, movies, history, catalog, FakeSyncQueue(calls), users, RealMovieLanguages(),
            FakeDeviceFacts(calls), FakeTuner(calls), { ChannelData.NOW },
        )
    }

    @Before
    fun prepare(): Unit = runBlocking<Unit> {
        Dispatchers.setMain(main)
        settings.values[SettingName.ACCOUNT_IN_USE] = "1"
        settings.values[SettingName.PROFILE_IN_USE] = "1"
        calls.set("filter", Filter(profile, showsAdult = false, kidsOnly = false, ageLimit = null))
        calls.set("status", status)
        calls.set("state", player)
        calls.set("country", "DE")
        calls.set("languages", listOf("en"))
        data.createAccount()
        data.execute("INSERT INTO profile (id, type, name, avatar_seed) VALUES (1, 0, '', 0)")
    }

    @After
    fun end(): Unit = runBlocking<Unit> {
        model.viewModelScope.coroutineContext.job.cancelAndJoin()
        data.database.close()
        Dispatchers.resetMain()
        main.close()
    }

    // The data

    private fun status(
        channels: PartState = PartState.Done, movies: PartState = PartState.Done, series: PartState = PartState.Done,
    ) = CatalogStatus(
        mapOf(CatalogPart.CHANNELS to channels, CatalogPart.MOVIES to movies, CatalogPart.SERIES to series),
        running = false, catalogSuccess = null, guideSuccess = null, guideMissed = false,
    )

    private suspend fun read(vararg types: ListType) = types.forEach { catalog.saveListState(account, it, ListState(null, 0, false, 1, null)) }

    /** Channels 1 to [count] in Germany: the odd ones are news, the even ones sport. */
    private suspend fun channels(count: Int, country: String = "DE") {
        val channels = (1L..count).map {
            sortedChannel(it, "Channel $it", country = country, topic = if (it % 2 == 0L) Topic.SPORTS else Topic.NEWS)
        }
        channels.forEach { data.addListing(it) }
        data.sort(channels)
    }

    private suspend fun title(listing: Long) = TitleId(data.titleOf(listing)!!)

    private suspend fun movie(id: Long, language: String = "en") = data.execute(
        "INSERT INTO listing (id, account_id, type, provider_id, fingerprint, raw_name, name, sort_key, added, language) " +
            "VALUES (?, 1, 1, ?, 0, ?, 'm', 'm', ?, ?)",
        1000 + id, id, "Movie $id", id, language,
    )

    private suspend fun goneFavorite(saved: Long, position: Int) {
        data.execute(
            "INSERT INTO saved_entry (id, account_id, type, provider_id, raw_name, name) VALUES (?, 1, 0, ?, 'r', 'n')",
            saved, saved,
        )
        data.execute("INSERT INTO favorite (profile_id, saved_entry_id, position) VALUES (1, ?, ?)", saved, position)
    }

    // The model

    private suspend fun open() = withContext(Dispatchers.Main) { model.open() }

    private suspend fun shows(what: String, condition: (HomeState) -> Boolean): HomeState =
        withTimeoutOrNull(5_000) { model.state.first(condition) } ?: throw AssertionError("Home never showed $what: ${model.state.value}")

    private suspend fun opened(): HomeState {
        open()
        return shows("its rows") { it.content != Content.READING }
    }

    private fun HomeState.movieIds() = movies.map { it.movie.value - 1000 }

    private fun HomeState.topicNames() = topics.map { (it.list as ChannelList.InTopic).topic to it.channels }

    // Rows

    @Test
    fun beforeItIsOpenedOnlyTheTitleShows() {
        assertEquals(Content.READING, model.state.value.content)
    }

    @Test
    fun nothingStoredAndAllListsReadIsNone() = runBlocking<Unit> {
        read(ListType.LIVE, ListType.MOVIE, ListType.SERIES)
        val state = opened()
        assertEquals(Content.NONE, state.content)
        assertNull(state.progress)
    }

    @Test
    fun aFirstStartShowsTheTopicsOfTheRegionAndTheNewMoviesOnly() = runBlocking<Unit> {
        channels(5)
        movie(1)
        movie(2)
        val state = opened()
        assertEquals(Content.ROWS, state.content)
        assertEquals(emptyList<Any>(), state.recent)
        assertEquals(emptyList<Any>(), state.favorites)
        assertEquals(listOf(Topic.SPORTS to 2, Topic.NEWS to 3), state.topicNames())
        assertEquals(listOf(Scope.Country("DE")), (state.topics.first().list as ChannelList.InTopic).scopes)
        assertEquals(listOf(2L, 1L), state.movieIds())
    }

    @Test
    fun moviesAloneHaveNoRowOfChannels() = runBlocking<Unit> {
        movie(1)
        val state = opened()
        assertEquals(Content.ROWS, state.content)
        assertEquals(emptyList<Any>(), state.topics)
    }

    @Test
    fun theFirstSortedChannelsShowWithoutOpen() = runBlocking<Unit> {
        status.value = status(channels = PartState.Loading(0), movies = PartState.Waiting)
        assertEquals(Content.NONE, opened().content)
        channels(3)
        assertEquals(Content.ROWS, shows("the topics") { it.topics.isNotEmpty() }.content)
    }

    @Test
    fun theTopicsGoWhenTheFirstChannelWasWatched() = runBlocking<Unit> {
        channels(4)
        opened()
        users.watched(profile, title(2), at = 10)
        val state = shows("the watched channel") { it.recent.isNotEmpty() }
        assertEquals(listOf("Channel 2"), state.recent.map { it.name })
        assertEquals(emptyList<Any>(), state.topics)
        assertEquals(profile, state.profile)
        users.watched(profile, title(3), at = 20)
        shows("the newest first") { it.recent.map { card -> card.name } == listOf("Channel 3", "Channel 2") }
    }

    @Test
    fun aFavoriteShowsInTheOrderOfTheUserAndReplacesTheTopics() = runBlocking<Unit> {
        channels(4)
        opened()
        users.addFavorite(profile, title(3))
        users.addFavorite(profile, title(1))
        val state = shows("both favorites") { it.favorites.size == 2 }
        assertEquals(listOf("Channel 3", "Channel 1"), state.favorites.map { it.name })
        assertEquals(emptyList<Any>(), state.topics)
        users.removeFavorite(profile, title(3))
        users.removeFavorite(profile, title(1))
        shows("the topics again") { it.favorites.isEmpty() && it.topics.isNotEmpty() }
    }

    @Test
    fun aGoneFavoriteDoesNotShowAndGoneOnesDoNotCountAsContent() = runBlocking<Unit> {
        channels(2)
        goneFavorite(500, position = 0)
        val state = opened()
        assertEquals(emptyList<Any>(), state.favorites)
        assertTrue(state.topics.isNotEmpty())
    }

    @Test
    fun manyGoneFavoritesDoNotHideThoseBehindThem() = runBlocking<Unit> {
        channels(2)
        repeat(Tunables.PAGE_CHANNELS + 5) { goneFavorite(500L + it, position = it) }
        users.addFavorite(profile, title(2))
        assertEquals(listOf("Channel 2"), opened().favorites.map { it.name })
    }

    @Test
    fun aRowHasNoMoreCardsThanItsLimit() = runBlocking<Unit> {
        val many = Tunables.HOME_ROW_MAX + 3
        channels(many)
        (1L..many).forEach {
            users.watched(profile, title(it), at = it)
            users.addFavorite(profile, title(it))
            movie(it)
        }
        val state = opened()
        assertEquals((many downTo 4).map { "Channel $it" }, state.recent.map { it.name })
        assertEquals((1..Tunables.HOME_ROW_MAX).map { "Channel $it" }, state.favorites.map { it.name })
        assertEquals((many.toLong() downTo 4L).toList(), state.movieIds())
    }

    @Test
    fun aSavedRegionWithoutChannelsGivesWayOnlyAfterTheLoad() = runBlocking<Unit> {
        channels(2)
        users.saveLastScope(profile, Scope.Country("AT").key)
        status.value = status(channels = PartState.Loading(2))
        movie(1)
        assertEquals(emptyList<Any>(), opened().topics)
        status.value = status()
        val state = shows("the topics") { it.topics.isNotEmpty() }
        assertEquals(listOf(Scope.Country("DE")), (state.topics.first().list as ChannelList.InTopic).scopes)
    }

    // Movies

    @Test
    fun theMoviesAreOfTheSavedLanguageElseOfTheOwnElseOfAll() = runBlocking<Unit> {
        movie(1, "en")
        movie(2, "de")
        movie(3, "fr")
        read(ListType.MOVIE)
        assertEquals("the device's", listOf(1L), opened().movieIds())
        users.saveMovieLanguage(profile, "de")
        open()
        shows("the chosen one") { it.movieIds() == listOf(2L) }
        users.saveMovieLanguage(profile, "es")
        open()
        shows("the device's, as Spanish has no movie") { it.movieIds() == listOf(1L) }
        users.saveMovieLanguage(profile, "*")
        open()
        shows("all") { it.movieIds() == listOf(3L, 2L, 1L) }
        users.saveMovieLanguage(profile, "es")
        calls.set("languages", listOf("it"))
        open()
        shows("all, as no own language has a movie") { it.movieIds() == listOf(3L, 2L, 1L) }
    }

    @Test
    fun duringTheFirstLoadTheMoviesAreReadAgainAndTheOwnLanguageMayArriveLate() = runBlocking<Unit> {
        status.value = status(movies = PartState.Loading(0))
        movie(1, "de")
        assertEquals(listOf(1L), opened().movieIds())
        movie(2, "en")
        status.value = status(movies = PartState.Loading(2))
        shows("the own language") { it.movieIds() == listOf(2L) }
    }

    @Test
    fun aListThatWasReadChangesOnlyAtTheNextOpen() = runBlocking<Unit> {
        movie(1)
        read(ListType.MOVIE)
        opened()
        movie(2)
        status.value = status(movies = PartState.Loading(2))
        delay(500)
        assertEquals(listOf(1L), model.state.value.movieIds())
        open()
        shows("the new movie") { it.movieIds() == listOf(2L, 1L) }
    }

    // Progress

    @Test
    fun theProgressNamesTheFirstPartThatLoadsThenThatFailedThenThatWaits() = runBlocking<Unit> {
        status.value = status(PartState.Waiting, PartState.Failed(SyncProblem.REFUSED), PartState.Loading(7))
        open()
        suspend fun names(part: CatalogPart, state: PartState) =
            shows("$part $state") { it.progress == HomeProgress(part, state) }
        names(CatalogPart.SERIES, PartState.Loading(7))
        status.value = status(PartState.Loading(3), PartState.Loading(5), PartState.Loading(7))
        names(CatalogPart.CHANNELS, PartState.Loading(3))
        status.value = status(PartState.Waiting, PartState.Failed(SyncProblem.REFUSED), PartState.Waiting)
        names(CatalogPart.MOVIES, PartState.Failed(SyncProblem.REFUSED))
        status.value = status(PartState.WaitingForPlayback, PartState.Waiting, PartState.Waiting)
        names(CatalogPart.CHANNELS, PartState.WaitingForPlayback)
    }

    @Test
    fun aListThatWasReadIsNotNamedAndTheProgressEndsWithTheFirstLoad() = runBlocking<Unit> {
        read(ListType.LIVE)
        status.value = status(PartState.Loading(1), PartState.Loading(2), PartState.Waiting)
        open()
        shows("the movies") { it.progress == HomeProgress(CatalogPart.MOVIES, PartState.Loading(2)) }
        read(ListType.MOVIE, ListType.SERIES)
        status.value = status(movies = PartState.Loading(3))
        shows("no progress") { it.progress == null && it.content != Content.READING }
    }

    // Continue watching

    private suspend fun watched(id: Long, minutes: Int, at: Long) =
        places.savePlace(profile, MovieId(1000 + id), Place(minutes * 60_000L, 100 * 60_000L), at)

    private fun HomeState.inProgressIds() = continueWatching.map { it.card.movie.value - 1000 }

    @Test
    fun continueWatchingHasTheMovieWatchedLastFirstAndFollowsThePlacesWithoutOpen() = runBlocking<Unit> {
        movie(1)
        movie(2)
        watched(1, minutes = 10, at = 1)
        assertEquals(listOf(1L), opened().inProgressIds())
        watched(2, minutes = 20, at = 2)
        shows("the second movie first") { it.inProgressIds() == listOf(2L, 1L) }
        watched(1, minutes = 30, at = 3)
        val state = shows("the new place") { it.inProgressIds() == listOf(1L, 2L) }
        assertEquals(30 * 60_000L, state.continueWatching.first().place.positionMs)
        // Watched to its end.
        watched(1, minutes = 95, at = 4)
        shows("only the second movie") { it.inProgressIds() == listOf(2L) }
    }

    @Test
    fun aMovieThatTheProfileMayNotSeeNeverShows() = runBlocking<Unit> {
        movie(1)
        movie(2)
        watched(1, minutes = 10, at = 1)
        data.execute("UPDATE listing SET provider_adult = 1 WHERE id = 1001")
        assertEquals(emptyList<Long>(), opened().inProgressIds())
        watched(2, minutes = 10, at = 2)
        shows("the other movie alone") { it.inProgressIds() == listOf(2L) }
    }

    @Test
    fun noRowShowsBeforeThePlacesWereRead() = runBlocking<Unit> {
        movie(1)
        val answer = MutableSharedFlow<List<MovieInProgress>>(replay = 1)
        history = object : HistoryStore by places {
            override fun continueWatching(filter: Filter, account: AccountId) = answer
        }
        open()
        shows("the movies") { it.movies.isNotEmpty() }
        assertEquals(Content.READING, model.state.value.content)
        answer.emit(emptyList())
        shows("its rows") { it.content == Content.ROWS }
    }

    // Player

    @Test
    fun aCardPlaysWithTheListOfItsRowAndThePlayerOpensWithTheChannel() = runBlocking<Unit> {
        channels(2)
        opened()
        val list = ChannelList.Favorites(profile)
        val opens = mutableListOf<Unit>()
        val collecting = launch(Dispatchers.Main) { model.playerOpens.collect { opens += it } }
        withContext(Dispatchers.Main) { model.watch(title(2), list) }
        // The model writes down its calls on the main thread.
        val tune = withContext(Dispatchers.Main) { calls.made.single { it.first == "tune" }.second }
        assertEquals(listOf(title(2), OpenList(list, onlyWithGuide = false), null), tune.drop(1))
        delay(200)
        assertTrue("not before the tuner has a channel", opens.isEmpty())
        val channel = live.channelToPlay(Filter(profile, false, false, null), title(2), ChannelData.NOW) as PlayableChannel
        player.value = PlayerState.Loading(channel)
        withTimeout(5_000) { while (opens.isEmpty()) delay(10) }
        collecting.cancel()
    }
}
