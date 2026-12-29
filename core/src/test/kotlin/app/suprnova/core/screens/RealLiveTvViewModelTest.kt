package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.parts.FakeTuner
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class RealLiveTvViewModelTest {
    private val calls = Calls()
    private val store = ChannelsInMemory(calls)
    private val profile = MutableStateFlow(profile(lastScope = null))
    private val status = MutableStateFlow(status(PartState.Done))
    private val tunerState = MutableStateFlow<PlayerState>(PlayerState.Idle)
    private val tunerList = MutableStateFlow<OpenList?>(null)
    private val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
    private val main = StandardTestDispatcher()

    @Before fun prepare() {
        Dispatchers.setMain(main)
        calls.set("get", "1")
        calls.set("filter", filter)
        calls.set("profile", profile)
        calls.set("status", status)
        calls.set("state", tunerState)
        calls.set("list", tunerList)
        calls.set("country", "DE")
        calls.set("chips", emptyList<Chip>())
        calls.set("saveLastScope", Written.Ok(Unit))
        offer(GERMANY to 3, FRANCE to 3, Scope.Everything to 6)
        // Without a topic, All topics opens. Most tests need no other list.
        menu(listOf(GERMANY), ALL_GERMANY to 100)
        store.lists[ALL_GERMANY] = (1L..100L).toList()
        store.lists[NEWS_GERMANY] = (1L..40L).toList()
    }

    @After fun end() = Dispatchers.resetMain()

    // What opens

    @Test fun withoutFavoritesTheFirstTopicOfTheCountryOpens() {
        menu(listOf(GERMANY), RECENT to 2, ALL_GERMANY to 100, NEWS_GERMANY to 40, ChannelList.InTopic(listOf(GERMANY), Topic.LOCAL) to 5)
        test { model ->
            assertEquals(NEWS_GERMANY, model.now.list)
            assertEquals(ScopeChoice.One(GERMANY), model.now.scope)
            assertEquals(ScreenStatus.READY, model.now.status)
            assertEquals((1L..30L).toList(), model.now.ids)
            assertEquals(TitleId(1), model.now.focused)
            assertEquals(1_800L * 2, model.now.windowStart)
        }
    }

    @Test fun aRegionWithoutATopicOpensAllTopics() {
        menu(listOf(GERMANY), ALL_GERMANY to 100)
        test { model ->
            assertEquals(ALL_GERMANY, model.now.list)
            assertEquals(LiveTvState.Layout.GRID, model.now.layout)
        }
    }

    @Test fun favoritesOpenIfThereIsOne() {
        menu(listOf(GERMANY), FAVORITES to 1, ALL_GERMANY to 100)
        store.lists[FAVORITES] = listOf(7)
        test { model -> assertEquals(FAVORITES, model.now.list) }
    }

    @Test fun theListOpensAtThePlayingChannelAlsoAtPlace5000() {
        store.lists[ALL_GERMANY] = (1L..60_000L).toList()
        play(ALL_GERMANY, 5_001)
        test { model ->
            assertEquals(4_990, model.now.firstRow)
            assertEquals((4_991L..5_020L).toList(), model.now.ids)
            assertEquals(TitleId(5_001), model.now.focused)
            assertEquals(TitleId(5_001), model.now.playing)
        }
    }

    @Test fun aChannelNearTheBeginningOpensTheFirstPage() {
        play(ALL_GERMANY, 11)
        test { model ->
            assertEquals(0, model.now.firstRow)
            assertEquals(TitleId(11), model.now.focused)
        }
    }

    @Test fun theListOfThePlayingChannelOpens() {
        play(NEWS_GERMANY, 3)
        test { model -> assertEquals(NEWS_GERMANY, model.now.list) }
    }

    // Region

    @Test fun theLastRegionGoesBeforeTheCountry() {
        profile.value = profile(lastScope = "c:FR")
        menu(listOf(FRANCE), ChannelList.All(listOf(FRANCE)) to 3)
        test { model -> assertEquals(ScopeChoice.One(FRANCE), model.now.scope) }
    }

    @Test fun aChosenRegionIsThereAfterARestart() {
        val arabic = Scope.Area("Arabic")
        for (scope in listOf(FRANCE, arabic, Scope.Everything)) {
            offer(GERMANY to 3, FRANCE to 3, arabic to 3, Scope.Everything to 6)
            menu(listOf(scope), ChannelList.All(listOf(scope)) to 3)
            test { model ->
                model.chooseScope(ScopeChoice.One(scope))
                runCurrent()
            }
            val saved = calls.made.last { it.first == "saveLastScope" }.second[1] as String
            profile.value = profile(lastScope = saved)
            test { model ->
                assertEquals(ScopeChoice.One(scope), model.now.scope)
                assertEquals(ChannelList.All(listOf(scope)), model.now.list)
            }
        }
    }

    @Test fun aCountryWithoutChannelsGivesItsArea() {
        calls.set("country", "EG")
        offer(Scope.Area("Arabic") to 5, Scope.Everything to 5)
        test { model -> assertEquals(ScopeChoice.One(Scope.Area("Arabic")), model.now.scope) }
    }

    @Test fun anUnknownCountryGivesEverything() {
        calls.set("country", "")
        test { model -> assertEquals(ScopeChoice.One(Scope.Everything), model.now.scope) }
    }

    @Test fun aNewRegionIsSavedLoadsItsGuideAndKeepsTheTopic() {
        val news = ChannelList.InTopic(listOf(FRANCE), Topic.NEWS)
        menu(listOf(FRANCE), ChannelList.All(listOf(FRANCE)) to 3, news to 2)
        store.lists[news] = listOf(51, 52)
        test { model ->
            model.open(NEWS_GERMANY)
            runCurrent()
            model.chooseScope(ScopeChoice.One(FRANCE))
            runCurrent()
            assertEquals(news, model.now.list)
            assertEquals(listOf(51L, 52L), model.now.ids)
            val made = calls.made.filter { it.first == "saveLastScope" || it.first == "start" }
            assertEquals(listOf("saveLastScope" to listOf(ProfileId(1), "c:FR"), "start" to listOf(AccountId(1), SyncQueue.Reason.OPENED)), made)
        }
    }

    @Test fun aRegionWithoutTheTopicOpensAllTopics() {
        val all = ChannelList.All(listOf(FRANCE))
        menu(listOf(FRANCE), all to 1)
        store.lists[all] = listOf(51)
        test { model ->
            model.open(NEWS_GERMANY)
            runCurrent()
            model.chooseScope(ScopeChoice.One(FRANCE))
            runCurrent()
            assertEquals(all, model.now.list)
        }
    }

    @Test fun underTheNewRegionTheRowsOfTheOldOneAreGoneAtOnce() = testSlowRegions { model ->
        play(NEWS_GERMANY, 3)
        runCurrent()
        advanceTimeBy(101)
        val shown = states(model)
        model.chooseScope(ScopeChoice.One(FRANCE))
        // A tap on a row that the screen has not taken away yet.
        model.watch(TitleId(1))
        advanceTimeBy(150)
        // The topics are read, the page is not.
        model.watch(TitleId(1))
        advanceTimeBy(100)
        val inFrance = shown.filter { it.scope == ScopeChoice.One(FRANCE) }
        assertEquals(listOf(emptyList(), listOf(51L, 52L)), inFrance.map { it.ids }.distinct())
        assertEquals("no message, and the TV keeps its focus", setOf(ScreenStatus.READY), inFrance.map { it.status }.toSet())
        assertEquals("the channel goes on", setOf(TitleId(3)), inFrance.map { it.playing }.toSet())
        assertEquals(NEWS_FRANCE, model.now.list)
        assertFalse("tune" in calls.names() || "stop" in calls.names())
    }

    @Test fun aTopicChosenBeforeTheNewRegionIsReadOpensThere() = testSlowRegions { model ->
        model.chooseScope(ScopeChoice.One(FRANCE))
        advanceTimeBy(50)
        // The menu still has the topics of Germany.
        model.open(ALL_GERMANY)
        advanceTimeBy(40)
        assertEquals(emptyList<Long>(), model.now.ids)
        advanceTimeBy(200)
        assertEquals(ChannelList.All(listOf(FRANCE)), model.now.list)
        assertEquals(listOf(51L, 52L, 53L), model.now.ids)
    }

    @Test fun nothingBringsTheOldRowsBackWhileTheNewRegionIsRead() = testSlowRegions { model ->
        model.showMore(true)
        runCurrent()
        val shown = states(model)
        model.chooseScope(ScopeChoice.One(FRANCE))
        advanceTimeBy(50)
        model.showMore(true)
        store.change(this)
        status.value = status(PartState.Loading(5))
        // A channel of Germany that was tapped before.
        play(ALL_GERMANY, 1)
        advanceTimeBy(500)
        val inFrance = shown.filter { it.scope == ScopeChoice.One(FRANCE) }
        assertEquals(listOf(emptyList(), listOf(51L, 52L, 53L)), inFrance.map { it.ids }.distinct())
        assertEquals(setOf(ScreenStatus.READY), inFrance.map { it.status }.toSet())
    }

    @Test fun backToTheOldRegionBeforeTheNewOneIsReadShowsItsRowsAgain() {
        for (pause in listOf(0L, 50L, 150L)) testSlowRegions { model ->
            model.chooseScope(ScopeChoice.One(FRANCE))
            advanceTimeBy(pause)
            model.chooseScope(ScopeChoice.One(GERMANY))
            advanceTimeBy(500)
            assertEquals(NEWS_GERMANY, model.now.list)
            assertEquals((1L..30L).toList(), model.now.ids)
        }
    }

    @Test fun theRegionInUseChosenAgainKeepsItsRows() = testSlowRegions { model ->
        model.chooseScope(ScopeChoice.One(GERMANY))
        assertEquals((1L..30L).toList(), model.now.ids)
    }

    @Test fun myRegionsStandForTheSavedOnes() {
        val mine = listOf(FRANCE, GERMANY)
        profile.value = profile(lastScope = "mine", scopes = mine)
        menu(mine, ChannelList.All(mine) to 6)
        test { model ->
            assertEquals(ScopeChoice.MyRegions, model.now.scope)
            assertEquals(ChannelList.All(mine), model.now.list)
            assertEquals(listOf(FRANCE, GERMANY, Scope.Everything), model.now.scopes.map { it.scope })
        }
    }

    @Test fun aFullStorageShowsAMessageForAWhile() {
        calls.set("saveLastScope", Written.StorageFull)
        test { model ->
            model.chooseScope(ScopeChoice.One(FRANCE))
            runCurrent()
            assertEquals(R.string.common_storage_full, model.now.message?.id)
            advanceTimeBy(4_001)
            assertNull(model.now.message)
        }
    }

    // Loading

    @Test fun aRefusedLoginIsTheProblemUntilANewRoundLoads() {
        status.value = status(PartState.Failed(SyncProblem.WRONG_LOGIN))
        test { model ->
            assertEquals(SyncProblem.WRONG_LOGIN, model.now.problem)
            status.value = status(PartState.Loading(0))
            runCurrent()
            assertEquals(null, model.now.problem)
            status.value = status(PartState.Failed(SyncProblem.EMPTY))
            runCurrent()
            assertEquals(null, model.now.problem)
        }
    }

    @Test fun theListOpensWhenTheFirstLoadHasChannels() {
        val menus = store.menus.value
        val scopes = store.offered.value
        store.menus.value = emptyMap()
        store.offered.value = emptyList()
        status.value = status(PartState.Loading(5))
        test { model ->
            assertEquals(ScreenStatus.STILL_LOADING_CATALOG, model.now.status)
            store.menus.value = menus
            store.offered.value = scopes
            runCurrent()
            assertEquals(ScreenStatus.READY, model.now.status)
            assertEquals(ScopeChoice.One(GERMANY), model.now.scope)
        }
    }

    @Test fun aFinishedLoadWithoutChannelsIsEmpty() {
        store.menus.value = emptyMap()
        store.offered.value = emptyList()
        test { model -> assertEquals(ScreenStatus.EMPTY, model.now.status) }
    }

    @Test fun aSavedRegionWithoutChannelsGivesWayAndStaysSaved() {
        profile.value = profile(lastScope = "c:IT")
        test { model ->
            assertEquals(ScopeChoice.One(GERMANY), model.now.scope)
            assertEquals(ScreenStatus.READY, model.now.status)
            assertEquals(ChannelList.All(listOf(GERMANY)), model.now.list)
            assertEquals(emptyList<Any>(), calls.made.filter { it.first == "saveLastScope" })
        }
    }

    @Test fun theFocusStaysOnItsChannelWhenALoadChangesTheList() {
        store.lists[ALL_GERMANY] = (1L..1_000L).map { it * 10 }
        play(ALL_GERMANY, 5_000)
        test { model ->
            model.focus(TitleId(5_100), 0)
            // New channels before, inside and after the rows on the screen, and one is gone.
            store.lists[ALL_GERMANY] = ((1L..1_000L).map { it * 10 } + (1L..500L).map { it * 10 + 5 } - 4_950L).sorted()
            store.change(this)
            assertEquals(TitleId(5_100), model.now.focused)
            assertTrue(5_100L in model.now.ids)
            assertRowsMatch(model.now, store.lists.getValue(ALL_GERMANY))
        }
    }

    @Test fun theFocusStaysOnItsChannelWhenManyNewOnesPushItAway() = test { model ->
        model.focus(TitleId(20), 0)
        store.lists[ALL_GERMANY] = (-500L..100L).toList()
        store.change(this)
        assertEquals(TitleId(20), model.now.focused)
        assertRowsMatch(model.now, store.lists.getValue(ALL_GERMANY))
        assertTrue(20L in model.now.ids)
    }

    @Test fun theNextChannelGetsTheFocusOfOneThatIsGone() = test { model ->
        model.focus(TitleId(20), 0)
        store.lists[ALL_GERMANY] = (1L..100L) - 20L - 21L
        store.change(this)
        assertEquals(TitleId(22), model.now.focused)
    }

    @Test fun aChangeKeepsTheRowsThatWereLoaded() = test { model ->
        repeat(3) {
            model.showMore(true)
            runCurrent()
        }
        val before = model.now
        store.change(this)
        assertEquals(before.ids, model.now.ids)
        assertEquals(before.firstRow, model.now.firstRow)
    }

    // Pages

    @Test fun atMost90RowsAreInMemoryIn60000Channels() {
        val all = (1L..60_000L).toList()
        store.lists[ALL_GERMANY] = all
        test { model ->
            for (forward in listOf(true, false)) {
                var steps = 0
                do {
                    val before = model.now.firstRow to model.now.ids.size
                    model.showMore(forward)
                    runCurrent()
                    assertTrue(model.now.rows.size <= 90)
                    assertRowsMatch(model.now, all)
                    steps++
                } while (before != model.now.firstRow to model.now.ids.size)
                assertTrue("$steps steps", steps > 1_900)
                assertEquals(if (forward) 60_000L else 1L, if (forward) model.now.ids.last() else model.now.ids.first())
            }
        }
    }

    @Test fun severalStepsNearTheEndLoadOnePage() = test { model ->
        store.pageTime = 100
        val before = store.pagesRead
        repeat(5) { model.showMore(true) }
        advanceTimeBy(1_000)
        assertEquals(before + 1, store.pagesRead)
        assertEquals(60, model.now.rows.size)
    }

    @Test fun aNewListEndsThePageOfTheOldOne() = test { model ->
        store.pageTime = 100
        model.showMore(true)
        runCurrent()
        model.open(NEWS_GERMANY)
        // Only the time of its own page: it does not wait for the old one.
        advanceTimeBy(101)
        assertEquals(NEWS_GERMANY, model.now.list)
        assertEquals((1L..30L).toList(), model.now.ids)
        model.showMore(true)
        advanceTimeBy(1_000)
        assertEquals((1L..40L).toList(), model.now.ids)
    }

    // Topics and chips

    @Test fun aTopicWithFewGuidesIsAPlainList() = test { model ->
        store.withGuide = 7
        model.open(NEWS_GERMANY)
        runCurrent()
        assertEquals(LiveTvState.Layout.PLAIN_LIST, model.now.layout)
        store.withGuide = 8
        model.open(NEWS_GERMANY)
        runCurrent()
        assertEquals(LiveTvState.Layout.GRID, model.now.layout)
    }

    @Test fun theNameOfAnotherTopicComesWithItsRows() = testSlowRegions { model ->
        store.lists[ALL_GERMANY] = (101L..200L).toList()
        val shown = states(model)
        model.open(ALL_GERMANY)
        advanceTimeBy(500)
        assertEquals(listOf(NEWS_GERMANY to 1L, ALL_GERMANY to 101L), shown.map { it.list to it.ids.first() }.distinct())
    }

    @Test fun topicsWithoutChannelsAreHidden() {
        menu(listOf(GERMANY), FAVORITES to 0, ALL_GERMANY to 100)
        test { model -> assertEquals(listOf(ALL_GERMANY), model.now.topics.map { it.list }) }
    }

    @Test fun aChipNarrowsTheListAndAllClearsIt() = test { model ->
        val bavaria = Chip.State(CountryState("DE-BY", "Bavaria"))
        calls.set("chips", listOf(bavaria))
        store.lists[NEWS_GERMANY.copy(chip = bavaria)] = listOf(4, 5)
        model.open(NEWS_GERMANY)
        runCurrent()
        assertEquals(listOf(bavaria), model.now.chips)
        model.chooseChip(bavaria)
        runCurrent()
        assertEquals(bavaria, model.now.chip)
        assertEquals(listOf(4L, 5L), model.now.ids)
        model.chooseChip(null)
        runCurrent()
        assertNull(model.now.chip)
        assertEquals(30, model.now.rows.size)
    }

    // Player

    @Test fun listAndFocusFollowThePlayer() = test { model ->
        play(NEWS_GERMANY, 3)
        runCurrent()
        assertEquals(NEWS_GERMANY, model.now.list)
        assertEquals(TitleId(3), model.now.focused)
        // The next channel is outside of the rows in memory.
        play(NEWS_GERMANY, 40)
        runCurrent()
        assertEquals(TitleId(40), model.now.focused)
        assertRowsMatch(model.now, store.lists.getValue(NEWS_GERMANY))
        assertTrue(40L in model.now.ids)
    }

    @Test fun anotherListStaysOpenUntilThePlayerChangesTheChannel() = test { model ->
        play(NEWS_GERMANY, 3)
        runCurrent()
        model.open(ALL_GERMANY)
        runCurrent()
        assertEquals(ALL_GERMANY, model.now.list)
        play(NEWS_GERMANY, 4)
        runCurrent()
        assertEquals(NEWS_GERMANY, model.now.list)
        assertEquals(TitleId(4), model.now.focused)
    }

    @Test fun aStoppedPlayerLeavesTheListAlone() = test { model ->
        play(NEWS_GERMANY, 3)
        runCurrent()
        tunerList.value = null
        tunerState.value = PlayerState.Idle
        runCurrent()
        assertEquals(NEWS_GERMANY, model.now.list)
        assertEquals(TitleId(3), model.now.focused)
        assertNull(model.now.playing)
    }

    @Test fun recentlyWatchedFollowsTheHistory() {
        menu(listOf(GERMANY), RECENT to 1, ALL_GERMANY to 100)
        store.lists[RECENT] = listOf(5)
        test { model ->
            model.open(RECENT)
            runCurrent()
            store.lists[RECENT] = listOf(4, 5)
            menu(listOf(GERMANY), RECENT to 2, ALL_GERMANY to 100)
            runCurrent()
            assertEquals(listOf(4L, 5L), model.now.ids)
            assertEquals(TitleId(5), model.now.focused)
        }
    }

    @Test fun watchTunesInTheListAndOpensThePlayer() = test { model ->
        val opened = opened(model)
        model.watch(TitleId(9))
        runCurrent()
        assertEquals(listOf(filter, TitleId(9), OpenList(ALL_GERMANY, false), null), calls.made.single { it.first == "tune" }.second)
        assertEquals("the channel is still read", 0, opened.size)
        play(ALL_GERMANY, 9)
        runCurrent()
        assertEquals(1, opened.size)
        // Another channel, while this one plays.
        model.watch(TitleId(10))
        runCurrent()
        assertEquals(2, opened.size)
    }

    @Test fun afterLeavingAnEarlierTapOpensNoPlayer() = test { model ->
        val opened = opened(model)
        model.watch(TitleId(9))
        runCurrent()
        model.leave()
        play(ALL_GERMANY, 9)
        runCurrent()
        assertEquals(0, opened.size)
    }

    @Test fun twoTapsOpenThePlayerOnce() = test { model ->
        val opened = opened(model)
        model.watch(TitleId(9))
        model.watch(TitleId(10))
        runCurrent()
        play(ALL_GERMANY, 10)
        runCurrent()
        assertEquals(1, opened.size)
    }

    @Test fun aFavoriteThatIsGoneDoesNotPlay() {
        store.goneTitle = 9
        test { model ->
            model.watch(TitleId(9))
            assertFalse("tune" in calls.names())
        }
    }

    @Test fun aTypedNumberIsTunedAfterAPause() = test { model ->
        val opened = opened(model)
        calls.set("channelByNumber", TitleId(77))
        model.digit(1)
        advanceTimeBy(1_500)
        model.digit(2)
        assertEquals("12", model.now.typedNumber)
        advanceTimeBy(1_999)
        assertFalse("channelByNumber" in calls.names())
        advanceTimeBy(2)
        assertEquals(12, calls.made.single { it.first == "channelByNumber" }.second.last())
        val everything = OpenList(ChannelList.All(listOf(Scope.Everything)), false)
        assertEquals(listOf(filter, TitleId(77), everything, null), calls.made.single { it.first == "tune" }.second)
        assertNull(model.now.typedNumber)
        play(everything.list, 77)
        runCurrent()
        assertEquals(1, opened.size)
    }

    @Test fun anUnknownNumberSaysSoAndTheChannelGoesOn() = test { model ->
        val opened = opened(model)
        calls.set("channelByNumber", null)
        model.digit(9)
        advanceTimeBy(2_001)
        assertEquals(R.string.player_unknown_number, model.now.message?.id)
        repeat(12) { model.digit(9) }
        advanceTimeBy(2_001)
        assertEquals(R.string.player_unknown_number, model.now.message?.id)
        assertFalse("tune" in calls.names() || "stop" in calls.names())
        assertEquals(0, opened.size)
        advanceTimeBy(4_001)
        assertNull(model.now.message)
    }

    @Test fun leavingStopsTheChannelAndForgetsTheNumber() = test { model ->
        model.digit(1)
        model.leave()
        advanceTimeBy(5_000)
        assertTrue("stop" in calls.names())
        assertFalse("tune" in calls.names())
        assertNull(model.now.typedNumber)
    }

    // Helpers

    private fun test(block: suspend TestScope.(RealLiveTvViewModel) -> Unit) = runTest(main) {
        val model = RealLiveTvViewModel(
            FakeGate(calls), FakeSettings(calls), FakeUserStore(calls), store, FakeSyncQueue(calls), FakeDeviceFacts(calls), FakeTuner(calls),
        ) { 4_000 }
        runCurrent()
        block(model)
    }

    /** News of Germany is open, and France can be chosen. The topics of a region and each page take 100 ms. */
    private fun testSlowRegions(block: suspend TestScope.(RealLiveTvViewModel) -> Unit) {
        val allFrance = ChannelList.All(listOf(FRANCE))
        menu(listOf(GERMANY), ALL_GERMANY to 100, NEWS_GERMANY to 40)
        menu(listOf(FRANCE), allFrance to 3, NEWS_FRANCE to 2)
        store.lists[allFrance] = listOf(51, 52, 53)
        store.lists[NEWS_FRANCE] = listOf(51, 52)
        store.topicsTime = 100
        store.pageTime = 100
        test { model ->
            advanceTimeBy(500)
            assertEquals(NEWS_GERMANY, model.now.list)
            block(model)
        }
    }

    /** Every state from now on that a screen can draw. As there, two changes in one step count as one. */
    private fun TestScope.states(model: LiveTvViewModel): List<LiveTvState> {
        val seen = mutableListOf<LiveTvState>()
        backgroundScope.launch { model.state.collect { seen += it } }
        runCurrent()
        return seen
    }

    private val LiveTvViewModel.now get() = state.value
    private val LiveTvState.ids get() = rows.map { it.channel.title.value }

    /** The rows are the part of [all] that begins at `firstRow`, without a gap. */
    private fun assertRowsMatch(state: LiveTvState, all: List<Long>) =
        assertEquals(all.subList(state.firstRow, state.firstRow + state.rows.size), state.ids)

    private suspend fun ChannelsInMemory.change(scope: TestScope) {
        changes.emit(Unit)
        scope.runCurrent()
    }

    private fun TestScope.opened(model: LiveTvViewModel): List<Unit> {
        val sent = mutableListOf<Unit>()
        backgroundScope.launch { model.playerOpens.collect { sent += it } }
        runCurrent()
        return sent
    }

    private fun play(list: ChannelList, title: Long) {
        val card = ChannelCard(
            TitleId(title), null, "Channel $title", LogoSource(AccountId(1), null, null, "C"), Quality.HD, "",
            isFavorite = false, isGone = false, savedEntry = null, listings = emptyList(),
        )
        tunerList.value = OpenList(list, onlyWithGuide = false)
        tunerState.value = PlayerState.Loading(PlayableChannel(card, AccountId(1), StreamFormat.TS, null, lockedNow = false, isRadio = false))
    }

    private fun offer(vararg counts: Pair<Scope, Int>) {
        store.offered.value = counts.map { (scope, channels) -> ScopeCount(scope, channels) }
    }

    private fun menu(scopes: List<Scope>, vararg rows: Pair<ChannelList, Int>) {
        store.menus.value += scopes to rows.map { (list, channels) -> TopicRow(list, channels) }
    }

    private companion object {
        val GERMANY = Scope.Country("DE")
        val FRANCE = Scope.Country("FR")
        val ALL_GERMANY = ChannelList.All(listOf(GERMANY))
        val NEWS_GERMANY = ChannelList.InTopic(listOf(GERMANY), Topic.NEWS)
        val NEWS_FRANCE = ChannelList.InTopic(listOf(FRANCE), Topic.NEWS)
        val FAVORITES = ChannelList.Favorites(ProfileId(1))
        val RECENT = ChannelList.Recent(ProfileId(1))

        fun profile(lastScope: String?, scopes: List<Scope> = emptyList()) =
            Profile(ProfileId(1), ProfileType.OWNER, "", 0, pinLocked = false, null, lastScope, null, null, null, null, scopes)

        fun status(channels: PartState) =
            CatalogStatus(mapOf(CatalogPart.CHANNELS to channels), running = false, catalogSuccess = null, guideSuccess = null, guideMissed = false)
    }
}
