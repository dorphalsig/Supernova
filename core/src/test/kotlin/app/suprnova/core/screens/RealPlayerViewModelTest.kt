package app.suprnova.core.screens

import app.suprnova.core.R
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Written
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeDeviceFacts
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeProgramStore
import app.suprnova.core.parts.FakeSettings
import app.suprnova.core.parts.FakeTuner
import app.suprnova.core.parts.FakeUserStore
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.playback.StreamFacts
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.GridProgram
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import app.suprnova.core.storage.Profile
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.TopicRow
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
class RealPlayerViewModelTest {
    private val calls = Calls()
    private val settings = HintSettings(FakeSettings(calls))
    private val store = ChannelsInMemory(calls)
    private val tunerState = MutableStateFlow<PlayerState>(PlayerState.Idle)
    private val tunerList = MutableStateFlow<OpenList?>(null)
    private val stream = MutableStateFlow<StreamFacts?>(null)
    private val profile = MutableStateFlow(
        Profile(ProfileId(1), ProfileType.ADULT, "", 0, false, null, null, null, null, null, null, listOf(GERMANY)),
    )
    private val filter = Filter(ProfileId(1), showsAdult = false, kidsOnly = false, ageLimit = null)
    private val main = StandardTestDispatcher()
    private val nowNext = NowNext(GridProgram(0, 10, "Cup", null, null, false, false), null)
    private val listing = PlayableListing(ListingId(20), 20, Quality.HD, "Arena One HD")

    @Before fun prepare() {
        Dispatchers.setMain(main)
        calls.set("get", "1")
        calls.set("filter", filter)
        calls.set("profile", profile)
        calls.set("state", tunerState)
        calls.set("list", tunerList)
        calls.set("stream", stream)
        calls.set("country", "FR")
        calls.set("nowAndNext", nowNext)
        calls.set("channelToPlay", channel(5))
        store.offered.value = listOf(ScopeCount(FRANCE, 3), ScopeCount(GERMANY, 3))
        store.menus.value = mapOf(
            listOf(GERMANY) to listOf(TopicRow(NEWS_GERMANY, 3), TopicRow(ChannelList.Recent(ProfileId(1)), 0)),
            listOf(FRANCE) to listOf(TopicRow(ALL_FRANCE, 2)),
        )
        store.lists[NEWS_GERMANY] = (1L..100L).toList()
        store.lists[ALL_FRANCE] = (1L..2L).toList()
    }

    @After fun end() = Dispatchers.resetMain()

    // Info bar

    @Test fun theBarStaysWhileLoadingAndThenForItsTime() = test { model ->
        tunerState.value = PlayerState.Loading(channel(5))
        advanceTimeBy(60_000)
        assertTrue(model.now.infoVisible)
        assertEquals(nowNext, model.now.nowNext)
        play(5)
        advanceTimeBy(3_999)
        assertTrue(model.now.infoVisible)
        advanceTimeBy(2)
        assertFalse(model.now.infoVisible)
    }

    @Test fun aRecoveredStreamShowsNoBar() = test { model ->
        start(5)
        advanceTimeBy(5_000)
        tunerState.value = PlayerState.Reconnecting(channel(5), 1)
        runCurrent()
        assertFalse(model.now.infoVisible)
        play(5)
        runCurrent()
        assertFalse(model.now.infoVisible)
    }

    @Test fun aProblemHidesTheBar() = test { model ->
        start(5)
        tunerState.value = PlayerState.Stopped(channel(5), StopCause.NoNetwork, null)
        runCurrent()
        assertFalse(model.now.infoVisible)
        model.touch()
        assertFalse(model.now.infoVisible)
    }

    @Test fun touchShowsAndHidesTheBar() = test { model ->
        start(5)
        model.touch()
        assertFalse(model.now.infoVisible)
        model.touch()
        assertTrue(model.now.infoVisible)
        advanceTimeBy(4_001)
        assertFalse(model.now.infoVisible)
    }

    // The hint

    @Test fun theHintShowsWhileNothingIsStored() = withNewHint { model ->
        assertTrue(model.now.showHint)
    }

    @Test fun theHintDoesNotShowOnceItWasSeen() = test { model ->
        assertFalse(model.now.showHint)
        model.touch()
        model.step(up = true)
        runCurrent()
        assertEquals(emptyList<String>(), settings.written)
    }

    @Test fun theHintStaysAfterTheControlsAreHidden() = withNewHint { model ->
        start(5)
        advanceTimeBy(5_000)
        assertFalse(model.now.infoVisible)
        assertTrue(model.now.showHint)
        assertEquals(emptyList<String>(), settings.written)
    }

    @Test fun theFirstTouchRemovesTheHintAndShowsTheControls() = withNewHint { model ->
        start(5)
        model.touch()
        runCurrent()
        assertFalse(model.now.showHint)
        // The controls were still there: they stay for their time again.
        assertTrue(model.now.infoVisible)
        assertEquals(listOf("1"), settings.written)
        advanceTimeBy(4_001)
        assertFalse(model.now.infoVisible)
        // From then on a touch shows and hides them.
        model.touch()
        model.touch()
        assertFalse(model.now.infoVisible)
        assertEquals(listOf("1"), settings.written)
    }

    @Test fun aTouchWhileLoadingAlsoRemovesTheHint() = withNewHint { model ->
        tunerState.value = PlayerState.Loading(channel(5))
        runCurrent()
        model.touch()
        runCurrent()
        assertFalse(model.now.showHint)
        assertTrue(model.now.infoVisible)
        assertEquals(listOf("1"), settings.written)
    }

    @Test fun aStepRemovesTheHintAndItDoesNotComeBack() = withNewHint { model ->
        start(5)
        model.step(up = false)
        runCurrent()
        assertFalse(model.now.showHint)
        assertTrue("step" in calls.names())
        assertEquals(listOf("1"), settings.written)
        val next = newModel()
        runCurrent()
        assertFalse(next.state.value.showHint)
    }

    @Test fun aTouchBeforeTheSettingIsReadCounts() = runTest(main) {
        settings.hintSeen = "0"
        val model = newModel()
        assertFalse(model.state.value.showHint)
        model.touch()
        runCurrent()
        assertFalse(model.state.value.showHint)
        assertEquals(listOf("1"), settings.written)
    }

    @Test fun theStreamFactsAreThoseOfTheTuner() = test { model ->
        val facts = StreamFacts(emptyList(), emptyList(), listOf(listing), listing.listing, soundNotSupported = true, hasVideo = true)
        stream.value = facts
        runCurrent()
        assertEquals(facts, model.now.stream)
    }

    @Test fun aNewModelBeginsWithTheStateOfTheTuner() = runTest(main) {
        tunerState.value = PlayerState.Loading(channel(5))
        val model = newModel()
        assertEquals(tunerState.value, model.now.player)
        // The user leaves before the model has read its settings.
        tunerState.value = PlayerState.Idle
        runCurrent()
        assertEquals(PlayerState.Idle, model.now.player)
    }

    // Channel list

    @Test fun theChannelListOpensAtThePlayingChannelAndPages() = test { model ->
        start(50)
        model.showChannelList()
        runCurrent()
        assertEquals(PlayerScreenState.Panel.CHANNELS, model.now.panel)
        assertFalse(model.now.infoVisible)
        assertEquals((40L..69L).toList(), model.now.ids)
        model.showMore(forward = true)
        model.showMore(forward = true)
        runCurrent()
        assertEquals((40L..99L).toList(), model.now.ids)
    }

    @Test fun aChannelOutsideItsListOpensTheBeginning() = test { model ->
        start(500)
        model.showChannelList()
        runCurrent()
        assertEquals((1L..30L).toList(), model.now.ids)
    }

    @Test fun theChannelListFollowsTheDatabase() = test { model ->
        start(1)
        model.showChannelList()
        runCurrent()
        store.lists[NEWS_GERMANY] = listOf(1L, 2L)
        store.changes.emit(Unit)
        runCurrent()
        assertEquals(listOf(1L, 2L), model.now.ids)
    }

    @Test fun watchTunesInTheListAndClosesThePanel() = test { model ->
        start(1)
        model.showChannelList()
        runCurrent()
        model.watch(TitleId(2))
        assertEquals(listOf(filter, TitleId(2), NEWS_LIST, null), lastCall("tune"))
        assertEquals(PlayerScreenState.Panel.NONE, model.now.panel)
    }

    @Test fun aGoneChannelIsNotTuned() = test { model ->
        store.goneTitle = 2
        start(1)
        model.showChannelList()
        runCurrent()
        model.watch(TitleId(2))
        assertFalse("tune" in calls.names())
    }

    // Other lists

    @Test fun theOtherListsBeginWithTheRegionOfTheList() = test { model ->
        start(1)
        model.showLists()
        runCurrent()
        assertEquals(PlayerScreenState.Panel.LISTS, model.now.panel)
        assertEquals(ScopeChoice.One(GERMANY), model.now.scope)
        assertEquals(listOf(TopicRow(NEWS_GERMANY, 3)), model.now.lists)
        // The saved region comes first.
        assertEquals(listOf(GERMANY, FRANCE), model.now.scopes.map { it.scope })
    }

    @Test fun favoritesHaveTheRegionOfLiveTv() = test { model ->
        tunerList.value = OpenList(ChannelList.Favorites(ProfileId(1)), onlyWithGuide = false)
        start(1, list = null)
        model.showLists()
        runCurrent()
        assertEquals(ScopeChoice.One(FRANCE), model.now.scope)
        assertEquals(listOf(TopicRow(ALL_FRANCE, 2)), model.now.lists)
    }

    @Test fun anotherRegionIsNotSavedAndDoesNotStay() = test { model ->
        start(1)
        model.showLists()
        runCurrent()
        model.chooseScope(ScopeChoice.One(FRANCE))
        runCurrent()
        assertEquals(listOf(TopicRow(ALL_FRANCE, 2)), model.now.lists)
        assertFalse("saveLastScope" in calls.names())
        model.showChannelList()
        model.showLists()
        runCurrent()
        assertEquals(ScopeChoice.One(GERMANY), model.now.scope)
    }

    @Test fun anotherListGoesToTheTunerAndShowsItsChannels() = test { model ->
        start(1)
        model.showLists()
        model.useList(ALL_FRANCE)
        runCurrent()
        // A short list without a guide is not plain here, only a topic can be.
        val chosen = OpenList(ALL_FRANCE, onlyWithGuide = true)
        assertEquals(listOf(chosen), lastCall("useList"))
        tunerList.value = chosen
        runCurrent()
        assertEquals(PlayerScreenState.Panel.CHANNELS, model.now.panel)
        assertEquals(listOf(1L, 2L), model.now.ids)
        assertEquals(chosen, model.now.list)
    }

    @Test fun aPlainListIgnoresOnlyWithGuide() = test { model ->
        start(1)
        model.useList(NEWS_GERMANY)
        runCurrent()
        assertEquals(listOf(OpenList(NEWS_GERMANY, onlyWithGuide = false)), lastCall("useList"))
    }

    @Test fun anotherListLastsUntilPlaybackStops() = test { model ->
        start(1)
        val chosen = OpenList(ALL_FRANCE, onlyWithGuide = false)
        tunerList.value = chosen
        model.showChannelList()
        runCurrent()
        model.closePanel()
        play(2)
        model.showChannelList()
        runCurrent()
        assertEquals(chosen, model.now.list)
        assertEquals(listOf(1L, 2L), model.now.ids)

        tunerState.value = PlayerState.Idle
        tunerList.value = null
        runCurrent()
        assertEquals(PlayerScreenState.Panel.NONE, model.now.panel)
        assertTrue(model.now.channels.isEmpty())
        assertNull(model.now.list)
        start(1)
        model.showChannelList()
        runCurrent()
        assertEquals(NEWS_LIST, model.now.list)
        assertEquals((1L..30L).toList(), model.now.ids)
    }

    // Commands

    @Test fun commandsGoToTheTuner() = test { model ->
        model.step(up = false)
        model.retry()
        model.stopTrying()
        model.chooseAudio("de")
        model.chooseSubtitles(null)
        assertEquals(listOf(false), lastCall("step"))
        assertEquals(listOf("de"), lastCall("selectAudio"))
        assertEquals(listOf(null), lastCall("selectSubtitles"))
        assertTrue(calls.names().containsAll(listOf("retry", "stopTrying")))
    }

    @Test fun aQualityAndTheOtherListingTuneTheSameChannel() = test { model ->
        start(1)
        model.chooseQuality(ListingId(20))
        assertEquals(listOf(filter, TitleId(1), NEWS_LIST, ListingId(20)), lastCall("tune"))
        model.otherListing()
        assertEquals(1, calls.names().count { it == "tune" })
        tunerState.value = PlayerState.Stopped(channel(1), StopCause.ChannelNotResponding, listing.copy(listing = ListingId(21)))
        runCurrent()
        model.otherListing()
        assertEquals(listOf(filter, TitleId(1), NEWS_LIST, ListingId(21)), lastCall("tune"))
    }

    @Test fun theHeartFollowsTheFavorite() = test { model ->
        calls.set("addFavorite", Written.Ok(Unit))
        calls.set("removeFavorite", Written.Ok(Unit))
        start(5)
        model.toggleFavorite()
        runCurrent()
        assertTrue(model.isFavorite)
        // The tuner still holds the channel as it was.
        tunerState.value = PlayerState.Reconnecting(channel(5), 1)
        runCurrent()
        assertTrue(model.isFavorite)
        model.toggleFavorite()
        runCurrent()
        assertFalse(model.isFavorite)
        assertEquals(listOf(ProfileId(1), TitleId(5)), lastCall("removeFavorite"))
    }

    @Test fun aFavoriteThatIsNotSavedLeavesTheHeart() = test { model ->
        calls.set("addFavorite", Written.StorageFull)
        start(5)
        model.toggleFavorite()
        runCurrent()
        assertFalse(model.isFavorite)
        assertNull(model.now.message)
    }

    // Sound, subtitles and quality

    @Test fun theOptionsStayWhileTheChannelLoadsAndPlays() = test { model ->
        start(5)
        model.showOptions()
        // As after the choice of another quality.
        tunerState.value = PlayerState.Loading(channel(5))
        runCurrent()
        assertEquals(PlayerScreenState.Panel.OPTIONS, model.now.panel)
        assertFalse(model.now.infoVisible)
        play(5)
        runCurrent()
        assertEquals(PlayerScreenState.Panel.OPTIONS, model.now.panel)
    }

    @Test fun theOptionsCloseWhenTheChannelChanges() = test { model ->
        start(5)
        model.showOptions()
        tunerState.value = PlayerState.Loading(channel(6))
        runCurrent()
        assertEquals(PlayerScreenState.Panel.NONE, model.now.panel)
    }

    /** A list of one channel: the channel key leads to the same channel. */
    @Test fun aChannelKeyClosesTheOptions() = test { model ->
        start(5)
        model.showOptions()
        model.step(true)
        assertEquals(PlayerScreenState.Panel.NONE, model.now.panel)
        assertTrue("step" in calls.names())
    }

    @Test fun theOptionsCloseWithAProblem() = test { model ->
        start(5)
        val problems = listOf(
            PlayerState.Reconnecting(channel(5), 1), PlayerState.Stopped(channel(5), StopCause.NoNetwork, null), PlayerState.Locked(channel(5)),
        )
        for (problem in problems) {
            play(5)
            runCurrent()
            model.showOptions()
            tunerState.value = problem
            runCurrent()
            assertEquals("$problem", PlayerScreenState.Panel.NONE, model.now.panel)
        }
    }

    // Typed numbers

    @Test fun aTypedNumberTunesInAllTopics() = test { model ->
        calls.set("channelByNumber", TitleId(7))
        start(1)
        model.digit(1)
        model.digit(2)
        assertEquals("12", model.now.typedNumber)
        advanceTimeBy(2_001)
        assertEquals(12, lastCall("channelByNumber")[2])
        val everything = OpenList(ChannelList.All(listOf(Scope.Everything)), onlyWithGuide = false)
        assertEquals(listOf(filter, TitleId(7), everything, null), lastCall("tune"))
        assertNull(model.now.typedNumber)
    }

    @Test fun anUnknownNumberSaysSoForAWhile() = test { model ->
        calls.set("channelByNumber", null)
        model.digit(9)
        advanceTimeBy(2_001)
        assertNull(model.now.typedNumber)
        assertEquals(R.string.player_unknown_number, model.now.message?.id)
        advanceTimeBy(2_000)
        assertNull(model.now.message)
        assertFalse("tune" in calls.names())
    }

    private fun newModel() = RealPlayerViewModel(
        FakeGate(calls), settings, FakeUserStore(calls), store, FakeProgramStore(calls), FakeDeviceFacts(calls), FakeTuner(calls),
    ) { 3_700 }

    private fun test(body: suspend TestScope.(RealPlayerViewModel) -> Unit) = runTest(main) {
        val model = newModel()
        val watching = backgroundScope.launch { model.state.collect {} }
        runCurrent()
        body(model)
        watching.cancel()
    }

    /** A test of a user who has not seen the hint yet. */
    private fun withNewHint(body: suspend TestScope.(RealPlayerViewModel) -> Unit) {
        settings.hintSeen = "0"
        test(body)
    }

    /** Puts a channel on, the way the tuner does: the list, then loading and playing. */
    private fun TestScope.start(id: Long, list: OpenList? = NEWS_LIST) {
        if (list != null) tunerList.value = list
        tunerState.value = PlayerState.Loading(channel(id))
        runCurrent()
        play(id)
        runCurrent()
    }

    private fun play(id: Long) {
        tunerState.value = PlayerState.Playing(channel(id), listing)
    }

    private fun channel(id: Long) = PlayableChannel(
        ChannelCard(
            TitleId(id), number = null, name = "Channel $id", logo = LogoSource(AccountId(1), null, null, "C"), quality = Quality.HD,
            category = "", isFavorite = false, isGone = false, savedEntry = null, listings = emptyList(),
        ),
        AccountId(1), StreamFormat.HLS, null, lockedNow = false, isRadio = false,
    )

    private fun lastCall(name: String) = calls.made.last { it.first == name }.second

    private val RealPlayerViewModel.now get() = state.value
    private val RealPlayerViewModel.isFavorite get() = now.player.card().isFavorite
    private fun PlayerState.card() = when (this) {
        is PlayerState.Playing -> channel.card
        is PlayerState.Reconnecting -> channel.card
        else -> error("no channel")
    }
    private val PlayerScreenState.ids get() = channels.map { it.channel.title.value }

    private companion object {
        val GERMANY = Scope.Country("DE")
        val FRANCE = Scope.Country("FR")
        val NEWS_GERMANY = ChannelList.InTopic(listOf(GERMANY), Topic.NEWS)
        val ALL_FRANCE = ChannelList.All(listOf(FRANCE))
        val NEWS_LIST = OpenList(NEWS_GERMANY, onlyWithGuide = false)
    }
}

/** The fake settings, but player_hint_seen is kept, as the other settings have one answer for all. */
private class HintSettings(private val others: Settings) : Settings by others {
    /** Seen, unless a test is about the hint. */
    var hintSeen = "1"
    val written = mutableListOf<String>()

    override suspend fun get(name: SettingName): String? = if (name == SettingName.PLAYER_HINT_SEEN) hintSeen else others.get(name)

    override suspend fun set(name: SettingName, value: String): Written<Unit> {
        if (name != SettingName.PLAYER_HINT_SEEN) return others.set(name, value)
        hintSeen = value
        written += value
        return Written.Ok(Unit)
    }
}
