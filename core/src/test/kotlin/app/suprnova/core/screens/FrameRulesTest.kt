package app.suprnova.core.screens

import app.suprnova.core.catalog.Genre
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Feature
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.TitleState
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.sync.CatalogPart
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Where does each event lead, and what do the view models hear of it? */
@OptIn(ExperimentalCoroutinesApi::class)
class FrameRulesTest {
    /** A back stack as a list, with the meaning that [Pages] describes. */
    internal class Stack(vararg pages: String) : Pages {
        val pages = pages.toMutableList()
        override val current get() = pages.lastOrNull()
        override fun open(page: String) {
            if (current != page) pages += page
        }
        override fun only(page: String) {
            pages.clear()
            pages += page
        }
        override fun overHome(page: String) {
            while (pages.size > 0 && Page.HOME in pages && current != Page.HOME) back()
            pages += page
        }
        override fun backToHome() {
            while (pages.isNotEmpty() && current != Page.HOME) back()
            if (pages.isEmpty()) pages += Page.HOME
        }
        override fun back() {
            pages.removeAt(pages.lastIndex)
        }
    }

    private val channel = PlayableChannel(
        ChannelCard(TitleId(1), 1, "Channel", LogoSource(AccountId(1), null, null, "CH"), Quality.HD, "", false, false, null, emptyList()),
        AccountId(1), StreamFormat.TS, null, false, false,
    )
    private val stack = Stack(Page.HOME, Page.LIVE_TV)
    private val liveTv = FakeLiveTvViewModel(ExampleStates.placeholderLiveTv)
    private val settings = FakeSettingsViewModel(ExampleStates.placeholderSettings)
    private val list = OpenList(ChannelList.Favorites(ProfileId(1)), false)

    private fun rules(features: Set<Feature> = Feature.entries.toSet()) = FrameRules(stack, features)

    private fun assertStack(vararg expected: String) = assertEquals(expected.toList(), stack.pages)

    @Test
    fun theStartScreenOpensOnceWhenItIsKnown() = runTest {
        for ((screen, page) in listOf(
            StartScreen.SETUP to Page.SETUP, StartScreen.HOME to Page.HOME,
        )) {
            val stack = Stack()
            val rules = FrameRules(stack, emptySet())
            val start = MutableStateFlow(StartScreen.NOTHING)
            val opening = launch { rules.openStart(start) }
            runCurrent()
            assertEquals(emptyList<String>(), stack.pages)
            start.value = screen
            opening.join()
            assertEquals(listOf(page), stack.pages)
            stack.only(Page.SETTINGS)
            rules.openStart(start)
            assertEquals(listOf(Page.SETTINGS), stack.pages)
        }
    }

    @Test
    fun thereIsAnAccountFromTheFirstContentOnAndItIsReportedOnce() {
        val app = FakeAppViewModel()
        val rules = rules()
        rules.shown(null, app)
        rules.shown(Page.SETUP, app)
        assertFalse(rules.hasAccount)
        assertEquals(emptyList<String>(), app.calls)
        rules.shown(Page.HOME, app)
        rules.shown(Page.HOME, app)
        assertTrue(rules.hasAccount)
        assertEquals(listOf("firstContentShown()"), app.calls)
    }

    @Test
    fun theSetupLeadsToHomeAsTheOnlyPage() {
        stack.only(Page.SETUP)
        rules().setupFinished()
        assertStack(Page.HOME)
    }

    @Test
    fun theLoadingScreenLiesOnThePageThatAskedForItAndLeadsToLiveTvOnHome() {
        for (from in listOf(arrayOf(Page.HOME), arrayOf(Page.HOME, Page.LIVE_TV))) {
            stack.pages.clear()
            stack.pages += from
            rules().openLoading()
            assertStack(*from, Page.LOADING)
            rules().loadingFinished()
            assertStack(Page.HOME, Page.LIVE_TV)
        }
    }

    @Test
    fun theMenuPutsEveryMainPageDirectlyOnHome() {
        val rules = rules()
        rules.openMovies(liveTv)
        assertStack(Page.HOME, Page.MOVIES)
        rules.openLiveTv()
        rules.openLiveTv()
        assertStack(Page.HOME, Page.LIVE_TV)
        rules.openHome(liveTv)
        rules.openHome(liveTv)
        assertStack(Page.HOME)
        assertEquals(listOf("leave()", "leave()"), liveTv.calls)
        rules.openLiveTv()
        assertStack(Page.HOME, Page.LIVE_TV)
        // From Movies and Settings no channel plays.
        rules.openMovies(null)
        rules.openHome(null)
        assertStack(Page.HOME)
    }

    @Test
    fun aTopicOfHomeOpensLiveTvWithItsList() {
        stack.only(Page.HOME)
        rules().openTopic(liveTv, list.list)
        assertEquals(listOf("open(${list.list})"), liveTv.calls)
        assertStack(Page.HOME, Page.LIVE_TV)
    }

    @Test
    fun showAllOpensTheMovieListOfItsRowAndReadsItOnce() {
        val rules = rules()
        val list = FakeMovieListViewModel()
        rules.openHome(liveTv)
        rules.openMovies(null)
        rules.openMovieList(Genre.THRILLER, "de")
        assertStack(Page.HOME, Page.MOVIES, Page.MOVIE_LIST)
        rules.loadMovieList(list)
        rules.openMovie(MovieId(1))
        assertStack(Page.HOME, Page.MOVIES, Page.MOVIE_LIST, Page.MOVIE_PAGE)
        stack.back()
        // Back from the movie, the list is not read again.
        rules.loadMovieList(list)
        assertEquals(listOf("open(THRILLER, de)"), list.calls)
        rules.leaveMovieList()
        rules.leaveMovieList()
        assertStack(Page.HOME, Page.MOVIES)
    }

    @Test
    fun aMovieOfHomeOpensItsPage() {
        stack.only(Page.HOME)
        val rules = rules()
        val page = FakeMoviePageViewModel()
        rules.openMovie(MovieId(7))
        rules.loadMoviePage(page)
        assertStack(Page.HOME, Page.MOVIE_PAGE)
        assertEquals(listOf("open(${MovieId(7)})"), page.calls)
    }

    @Test
    fun thePlayerOpensByItselfOnlyFromLiveTv() {
        rules().playerOpens()
        assertStack(Page.HOME, Page.LIVE_TV, Page.PLAYER)
        stack.only(Page.SETTINGS)
        rules().playerOpens()
        assertStack(Page.SETTINGS)
    }

    @Test
    fun theScheduleGetsItsChannelAndWatchingThereLeadsBackToThePageBelow() {
        val rules = rules()
        val schedule = FakeScheduleViewModel()
        rules.loadSchedule(schedule)
        assertEquals(emptyList<String>(), schedule.calls)
        // Opened from the player.
        rules.openPlayer()
        rules.openSchedule(TitleId(1), list)
        assertStack(Page.HOME, Page.LIVE_TV, Page.PLAYER, Page.SCHEDULE)
        rules.loadSchedule(schedule)
        assertEquals(listOf("open(${TitleId(1)}, $list)"), schedule.calls)
        rules.leaveSchedule()
        assertStack(Page.HOME, Page.LIVE_TV, Page.PLAYER)
        rules.openSchedule(TitleId(1), list)
        rules.watchFromSchedule()
        assertStack(Page.HOME, Page.LIVE_TV, Page.PLAYER)
        rules.closePlayer(liveTv)
        // Opened from Live TV.
        rules.openSchedule(TitleId(1), list)
        rules.watchFromSchedule()
        assertStack(Page.HOME, Page.LIVE_TV, Page.PLAYER)
    }

    @Test
    fun closingThePlayerToLiveTvStopsTheChannelOnlyWithoutPanels() {
        rules().openPlayer()
        rules().closePlayer(liveTv)
        assertStack(Page.HOME, Page.LIVE_TV)
        assertEquals(emptyList<String>(), liveTv.calls)
        rules(emptySet()).openPlayer()
        rules(emptySet()).closePlayer(liveTv)
        assertStack(Page.HOME, Page.LIVE_TV)
        assertEquals(listOf("leave()"), liveTv.calls)
        // No account yet, so no model: the page still changes.
        rules(emptySet()).openPlayer()
        rules(emptySet()).closePlayer(null)
        assertStack(Page.HOME, Page.LIVE_TV)
    }

    @Test
    fun closingThePlayerToHomeAlwaysStopsTheChannel() {
        stack.only(Page.HOME)
        rules().openPlayer()
        rules().closePlayer(liveTv)
        assertStack(Page.HOME)
        assertEquals(listOf("leave()"), liveTv.calls)
        // The player reports its end after it has been closed.
        rules().closePlayer(liveTv)
        assertStack(Page.HOME)
        assertEquals(listOf("leave()"), liveTv.calls)
    }

    @Test
    fun thePlayerEndsAtIdleOnlyAfterAnotherState() = runTest {
        val state = MutableStateFlow<PlayerState>(PlayerState.Idle)
        val end = launch { rules().awaitPlayerEnd(state) }
        runCurrent()
        assertTrue(end.isActive)
        state.value = PlayerState.Loading(channel)
        runCurrent()
        assertTrue(end.isActive)
        state.value = PlayerState.Idle
        runCurrent()
        assertTrue(end.isCompleted)
    }

    @Test
    fun theMoviePlayerLiesOverThePageOfTheMovieAndClosesOnce() {
        val rules = rules()
        val model = FakeMoviePlayerViewModel()
        rules.openMovies(null)
        rules.openMovie(MovieId(1))
        rules.openMoviePlayer()
        assertStack(Page.HOME, Page.MOVIES, Page.MOVIE_PAGE, Page.MOVIE_PLAYER)
        assertEquals(VideoPlace.FULL, rules.videoPlace(Page.MOVIE_PLAYER, false))
        rules.closeMoviePlayer(model)
        // Leaving makes the state Idle, which asks to close again.
        rules.closeMoviePlayer(model)
        assertStack(Page.HOME, Page.MOVIES, Page.MOVIE_PAGE)
        assertEquals(listOf("leave()"), model.calls)
    }

    @Test
    fun theMoviePlayerEndsAtEndedAndAtAnIdleThatIsNotTheFirst() = runTest {
        val movie = ExampleStates.playedMovie
        for (last in listOf(TitleState.Idle, TitleState.Ended(movie))) {
            val state = MutableStateFlow<TitleState>(TitleState.Idle)
            val end = launch { rules().awaitMoviePlayerEnd(state) }
            runCurrent()
            assertTrue(end.isActive)
            state.value = TitleState.Loading(movie)
            runCurrent()
            assertTrue(end.isActive)
            state.value = last
            runCurrent()
            assertTrue(end.isCompleted)
        }
    }

    @Test
    fun theVideoIsFullOnThePlayerAndSmallWhereAChannelPlays() {
        val rules = rules()
        assertEquals(VideoPlace.FULL, rules.videoPlace(Page.PLAYER, false))
        assertEquals(VideoPlace.SMALL, rules.videoPlace(Page.LIVE_TV, true))
        assertEquals(VideoPlace.SMALL, rules.videoPlace(Page.SCHEDULE, true))
        assertEquals(VideoPlace.HIDDEN, rules.videoPlace(Page.LIVE_TV, false))
        assertEquals(VideoPlace.HIDDEN, rules.videoPlace(Page.SETTINGS, true))
        assertEquals(VideoPlace.HIDDEN, rules.videoPlace(Page.HOME, true))
        assertEquals(VideoPlace.HIDDEN, rules(emptySet()).videoPlace(Page.LIVE_TV, true))
    }

    @Test
    fun settingsStopsTheChannelOpensOnlyAfterThePinAndStandsOnHome() {
        val rules = rules()
        val pin = FakePinViewModel()
        rules.openSettings(liveTv, atRegions = false)
        assertEquals(listOf("leave()"), liveTv.calls)
        assertStack(Page.HOME, Page.LIVE_TV, Page.PIN)
        assertFalse(rules.startAtRegions)
        rules.askForPin(pin)
        assertEquals(listOf("open(SETTINGS)"), pin.calls)
        assertEquals(emptyList<String>(), settings.calls)
        rules.pinAccepted(settings)
        assertEquals(listOf("open()"), settings.calls)
        assertStack(Page.HOME, Page.SETTINGS)
        rules.pinAcceptedAgain(settings)
        assertEquals(listOf("open()", "open()"), settings.calls)
        assertStack(Page.HOME, Page.SETTINGS)
        rules.leaveSettings(settings)
        assertEquals("leave()", settings.calls.last())
        assertStack(Page.HOME)
    }

    @Test
    fun cancelOnThePinPromptLeadsToThePageBelow() {
        for (below in listOf(arrayOf(Page.HOME), arrayOf(Page.HOME, Page.LIVE_TV), arrayOf(Page.HOME, Page.MOVIES))) {
            stack.pages.clear()
            stack.pages += below
            val rules = rules()
            rules.openSettings(null, atRegions = false)
            rules.pinCanceled()
            rules.pinCanceled()
            assertStack(*below)
        }
    }

    @Test
    fun settingsForTheRegionsLeadBackToLiveTv() {
        val rules = rules()
        rules.openSettings(liveTv, atRegions = true)
        assertTrue(rules.startAtRegions)
        rules.pinAccepted(settings)
        assertStack(Page.HOME, Page.LIVE_TV, Page.SETTINGS)
        rules.leaveSettings(settings)
        assertStack(Page.HOME, Page.LIVE_TV)
    }

    @Test
    fun fromSettingsTheLoadingScreenLeadsBackToHome() {
        for (below in listOf(arrayOf(Page.HOME), arrayOf(Page.HOME, Page.LIVE_TV))) {
            stack.pages.clear()
            stack.pages += below
            stack.open(Page.SETTINGS)
            rules().reloadFromSettings(settings)
            assertStack(Page.HOME, Page.LOADING)
        }
        assertEquals(listOf("leave()", "leave()"), settings.calls)
    }

    @Test
    fun checkLoginClosesThePlayerStopsItsChannelAndOpensTheFormAfterThePin() {
        val rules = rules()
        rules.openPlayer()
        rules.checkLogin(liveTv)
        assertStack(Page.HOME, Page.LIVE_TV, Page.PIN)
        assertEquals(listOf("leave()"), liveTv.calls)
        // The player reports its end after it has been closed.
        rules.closePlayer(liveTv)
        assertStack(Page.HOME, Page.LIVE_TV, Page.PIN)
        rules.pinAccepted(settings)
        assertEquals(listOf("open()", "editAccount(true)"), settings.calls)
        assertStack(Page.HOME, Page.SETTINGS)
        rules.leaveSettings(settings)
        assertStack(Page.HOME)
    }

    @Test
    fun checkLoginClosesLiveTvAndMoviesToHome() {
        for (page in listOf(Page.LIVE_TV, Page.MOVIES)) {
            stack.pages.clear()
            stack.pages += listOf(Page.HOME, page)
            val rules = rules()
            rules.checkLogin(liveTv.takeIf { page == Page.LIVE_TV })
            assertStack(Page.HOME, Page.PIN)
            rules.pinCanceled()
            assertStack(Page.HOME)
        }
    }

    /** With the loading screen over Home, and over Live TV. */
    @Test
    fun theLoadingScreenStaysBelowThePinAndSettings() {
        for (below in listOf(arrayOf(Page.HOME, Page.LOADING), arrayOf(Page.HOME, Page.LIVE_TV, Page.LOADING))) {
            stack.pages.clear()
            stack.pages += below
            val rules = rules()
            rules.checkLogin(null)
            assertStack(*below, Page.PIN)
            rules.pinCanceled()
            rules.pinCanceled()
            assertStack(*below)
            rules.checkLogin(null)
            rules.pinAccepted(settings)
            assertStack(*below, Page.SETTINGS)
            rules.leaveSettings(settings)
            rules.leaveSettings(settings)
            assertStack(*below)
            rules.checkLogin(null)
            rules.pinAccepted(settings)
            rules.reloadFromSettings(settings)
            assertStack(*below)
        }
    }

    @Test
    fun checkLoginOnTheMoviePlayerClosesItToThePageOfTheMovie() {
        stack.only(Page.HOME)
        val rules = rules()
        rules.openMovie(MovieId(1))
        rules.openMoviePlayer()
        rules.checkLogin(null)
        assertStack(Page.HOME, Page.MOVIE_PAGE, Page.PIN)
        rules.pinCanceled()
        assertStack(Page.HOME, Page.MOVIE_PAGE)
    }

    @Test
    fun settingsFromTheMenuForgetTheLoadingScreenAndTheForm() {
        stack.only(Page.LOADING)
        val rules = rules()
        rules.checkLogin(null)
        stack.only(Page.HOME)
        rules.openSettings(null, atRegions = false)
        rules.pinAccepted(settings)
        assertEquals(listOf("open()"), settings.calls)
        rules.leaveSettings(settings)
        assertStack(Page.HOME)
    }
}
