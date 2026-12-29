package app.suprnova.core.screens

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
        override fun overLiveTv(page: String) {
            backToLiveTv()
            pages += page
        }
        override fun backToLiveTv() {
            while (pages.isNotEmpty() && current != Page.LIVE_TV) back()
            if (pages.isEmpty()) pages += Page.LIVE_TV
        }
        override fun back() {
            pages.removeAt(pages.lastIndex)
        }
    }

    private val channel = PlayableChannel(
        ChannelCard(TitleId(1), 1, "Channel", LogoSource(AccountId(1), null, null, "CH"), Quality.HD, "", false, false, null, emptyList()),
        AccountId(1), StreamFormat.TS, null, false, false,
    )
    private val stack = Stack(Page.LIVE_TV)
    private val liveTv = FakeLiveTvViewModel(ExampleStates.placeholderLiveTv)
    private val settings = FakeSettingsViewModel(ExampleStates.placeholderSettings)
    private val list = OpenList(ChannelList.Favorites(ProfileId(1)), false)

    private fun rules(features: Set<Feature> = Feature.entries.toSet()) = FrameRules(stack, features)

    private fun assertStack(vararg expected: String) = assertEquals(expected.toList(), stack.pages)

    @Test
    fun theStartScreenOpensOnceWhenItIsKnown() = runTest {
        for ((screen, page) in listOf(
            StartScreen.SETUP to Page.SETUP, StartScreen.LIVE_TV to Page.LIVE_TV,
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
        rules.shown(Page.LOADING, app)
        rules.shown(Page.LIVE_TV, app)
        assertTrue(rules.hasAccount)
        assertEquals(listOf("firstContentShown()"), app.calls)
    }

    @Test
    fun setupAndLoadingLeaveNothingToGoBackTo() {
        stack.only(Page.SETUP)
        rules().setupFinished()
        assertStack(Page.LOADING)
        rules().loadingFinished()
        assertStack(Page.LIVE_TV)
        stack.open(Page.PLAYER)
        rules().reload()
        assertStack(Page.LOADING)
    }

    @Test
    fun thePlayerOpensByItselfOnlyFromLiveTv() {
        rules().playerOpens()
        assertStack(Page.LIVE_TV, Page.PLAYER)
        stack.only(Page.SETTINGS)
        rules().playerOpens()
        assertStack(Page.SETTINGS)
    }

    @Test
    fun theScheduleGetsItsChannelAndWatchingThereLeadsBackToLiveTv() {
        val rules = rules()
        val schedule = FakeScheduleViewModel()
        rules.loadSchedule(schedule)
        assertEquals(emptyList<String>(), schedule.calls)
        rules.openPlayer()
        rules.openSchedule(TitleId(1), list)
        assertStack(Page.LIVE_TV, Page.PLAYER, Page.SCHEDULE)
        rules.loadSchedule(schedule)
        assertEquals(listOf("open(${TitleId(1)}, $list)"), schedule.calls)
        rules.leaveSchedule()
        assertStack(Page.LIVE_TV, Page.PLAYER)
        rules.openSchedule(TitleId(1), list)
        rules.watchFromSchedule()
        assertStack(Page.LIVE_TV, Page.PLAYER)
    }

    @Test
    fun closingThePlayerStopsTheChannelOnlyWithoutPanels() {
        rules().openPlayer()
        rules().closePlayer(liveTv)
        assertStack(Page.LIVE_TV)
        assertEquals(emptyList<String>(), liveTv.calls)
        rules(emptySet()).openPlayer()
        rules(emptySet()).closePlayer(liveTv)
        assertStack(Page.LIVE_TV)
        assertEquals(listOf("leave()"), liveTv.calls)
        // No account yet, so no model: the page still changes.
        rules(emptySet()).openPlayer()
        rules(emptySet()).closePlayer(null)
        assertStack(Page.LIVE_TV)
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
        assertStack(Page.LIVE_TV, Page.MOVIES, Page.MOVIE_PAGE, Page.MOVIE_PLAYER)
        assertEquals(VideoPlace.FULL, rules.videoPlace(Page.MOVIE_PLAYER, false))
        rules.closeMoviePlayer(model)
        // Leaving makes the state Idle, which asks to close again.
        rules.closeMoviePlayer(model)
        assertStack(Page.LIVE_TV, Page.MOVIES, Page.MOVIE_PAGE)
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
        assertEquals(VideoPlace.HIDDEN, rules(emptySet()).videoPlace(Page.LIVE_TV, true))
    }

    @Test
    fun settingsStopsTheChannelAndOpensOnlyAfterThePin() {
        val rules = rules()
        val pin = FakePinViewModel()
        rules.openSettings(liveTv, atRegions = true)
        assertEquals(listOf("leave()"), liveTv.calls)
        assertStack(Page.LIVE_TV, Page.PIN)
        assertTrue(rules.startAtRegions)
        rules.askForPin(pin)
        assertEquals(listOf("open(SETTINGS)"), pin.calls)
        assertEquals(emptyList<String>(), settings.calls)
        rules.pinAccepted(settings)
        assertEquals(listOf("open()"), settings.calls)
        assertStack(Page.LIVE_TV, Page.SETTINGS)
        rules.pinAcceptedAgain(settings)
        assertEquals(listOf("open()", "open()"), settings.calls)
        assertStack(Page.LIVE_TV, Page.SETTINGS)
        rules.leaveSettings(settings)
        assertEquals("leave()", settings.calls.last())
        assertStack(Page.LIVE_TV)
        rules.openSettings(liveTv, atRegions = false)
        assertFalse(rules.startAtRegions)
        rules.pinCanceled()
        assertStack(Page.LIVE_TV)
    }

    @Test
    fun fromSettingsTheLoadingScreenLeadsBackToLiveTv() {
        stack.open(Page.SETTINGS)
        rules().reloadFromSettings(settings)
        assertEquals(listOf("leave()"), settings.calls)
        assertStack(Page.LIVE_TV, Page.LOADING)
    }

    @Test
    fun checkLoginClosesThePlayerStopsItsChannelAndOpensTheFormAfterThePin() {
        val rules = rules()
        rules.openPlayer()
        rules.checkLogin(liveTv)
        assertStack(Page.LIVE_TV, Page.PIN)
        assertEquals(listOf("leave()"), liveTv.calls)
        // The player reports its end after it has been closed.
        rules.closePlayer(liveTv)
        assertStack(Page.LIVE_TV, Page.PIN)
        rules.pinAccepted(settings)
        assertEquals(listOf("open()", "editAccount(true)"), settings.calls)
        assertStack(Page.LIVE_TV, Page.SETTINGS)
        rules.leaveSettings(settings)
        assertStack(Page.LIVE_TV)
    }

    @Test
    fun fromLiveTvAndMoviesCancelAndBackLeadToLiveTv() {
        for (page in listOf(Page.LIVE_TV, Page.MOVIES)) {
            val rules = rules()
            if (page == Page.MOVIES) stack.open(Page.MOVIES)
            rules.checkLogin(liveTv.takeIf { page == Page.LIVE_TV })
            assertStack(Page.LIVE_TV, Page.PIN)
            rules.pinCanceled()
            assertStack(Page.LIVE_TV)
            rules.checkLogin(null)
            rules.pinAccepted(settings)
            rules.leaveSettings(settings)
            assertStack(Page.LIVE_TV)
        }
    }

    /** With the loading screen as the only page, and with Live TV below it, as after Settings. */
    @Test
    fun theLoadingScreenStaysBelowThePinAndSettings() {
        for (below in listOf(arrayOf(Page.LOADING), arrayOf(Page.LIVE_TV, Page.LOADING))) {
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
    fun settingsFromTheMenuForgetTheLoadingScreenAndTheForm() {
        stack.only(Page.LOADING)
        val rules = rules()
        rules.checkLogin(null)
        stack.only(Page.LIVE_TV)
        rules.openSettings(liveTv, atRegions = false)
        rules.pinAccepted(settings)
        assertEquals(listOf("open()"), settings.calls)
        rules.leaveSettings(settings)
        assertStack(Page.LIVE_TV)
    }

    @Test
    fun theFirstPartThatIsReadyOpensItsPageOverLiveTv() {
        for ((part, pages) in listOf(
            CatalogPart.CHANNELS to listOf(Page.LIVE_TV), CatalogPart.MOVIES to listOf(Page.LIVE_TV, Page.MOVIES),
        )) {
            stack.only(Page.LOADING)
            rules().partIsReady(part)
            assertEquals(part.name, pages, stack.pages)
        }
        // The user has gone on in the meantime.
        stack.open(Page.MOVIE_PAGE)
        rules().partIsReady(CatalogPart.CHANNELS)
        assertStack(Page.LIVE_TV, Page.MOVIES, Page.MOVIE_PAGE)
    }
}
