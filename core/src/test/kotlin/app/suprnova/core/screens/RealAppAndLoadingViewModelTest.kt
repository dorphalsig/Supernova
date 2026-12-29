package app.suprnova.core.screens

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.SettingName
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeAccountStore
import app.suprnova.core.parts.FakeConnections
import app.suprnova.core.parts.FakeGate
import app.suprnova.core.parts.FakeHostList
import app.suprnova.core.parts.FakeLiveStore
import app.suprnova.core.parts.FakeLogFile
import app.suprnova.core.parts.FakeSyncQueue
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.Account
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.TopicRow
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.CatalogStatus
import app.suprnova.core.sync.PartState
import app.suprnova.core.sync.SyncQueue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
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
class RealAppAndLoadingViewModelTest {
    private val calls = Calls()
    private val settings = SettingsInMemory(calls)
    private val noticeNeeded = MutableStateFlow<Boolean?>(null)
    private val pictureHosts = MutableStateFlow(listOf("pictures.example"))
    private val status = MutableStateFlow(status(emptyMap()))
    private val topics = MutableStateFlow(emptyList<TopicRow>())
    private var created = 0
    private val main = StandardTestDispatcher()

    @Before fun prepare() {
        Dispatchers.setMain(main)
        settings.values[SettingName.SETUP_FINISHED] = "1"
        settings.values[SettingName.ACCOUNT_IN_USE] = "5"
        settings.values[SettingName.PROFILE_IN_USE] = "2"
        calls.set("pictureNoticeNeeded", noticeNeeded)
        calls.set("pictureHosts", pictureHosts)
        calls.set("status", status)
        calls.set("topics", topics)
        calls.set("filter", Filter(ProfileId(2), showsAdult = false, kidsOnly = false, ageLimit = null))
        calls.set("account", flowOf(Account(AccountId(5), "Home", 0, AccountStatus.ACTIVE, null, 3, true, true, true, null, emptyList())))
    }

    @After fun end() = Dispatchers.resetMain()

    // App

    @Test fun anUnfinishedSetupIsDeletedAndTheSetupOpens() {
        settings.values.remove(SettingName.SETUP_FINISHED)
        app { model ->
            assertEquals(StartScreen.SETUP, model.start.value)
            assertTrue("deleteUnfinished" in calls.names())
        }
    }

    @Test fun aSeenNoticeOpensLiveTv() {
        settings.values[SettingName.PICTURE_NOTICE_SEEN] = "1"
        app { model ->
            assertEquals(StartScreen.LIVE_TV, model.start.value)
            assertFalse("deleteUnfinished" in calls.names() || "pictureNoticeNeeded" in calls.names())
        }
    }

    @Test fun nothingShowsUntilItIsKnownWhetherTheNoticeIsNeeded() = app { model ->
        assertEquals(StartScreen.NOTHING, model.start.value)
        noticeNeeded.value = false
        runCurrent()
        assertEquals(StartScreen.LIVE_TV, model.start.value)
    }

    @Test fun anUnseenNoticeOpensTheLoadingScreenAndTheLoadGoesOn() {
        noticeNeeded.value = true
        app { model ->
            assertEquals(StartScreen.LOADING, model.start.value)
            model.firstContentShown()
            runCurrent()
            assertEquals(listOf<Any?>(AccountId(5), SyncQueue.Reason.OPENED), calls.made.single { it.first == "start" }.second)
        }
    }

    @Test fun theStoredDebugSettingReachesTheLog() {
        settings.values[SettingName.DEBUG_LOG] = "1"
        app { assertEquals(listOf<Any?>(true), calls.made.single { it.first == "setDebug" }.second) }
    }

    @Test fun withoutTheDebugSettingDebugIsOff() =
        app { assertEquals(listOf<Any?>(false), calls.made.single { it.first == "setDebug" }.second) }

    @Test fun firstContentSetsTheStoredLimitAndCreatesTheRest() = app { model ->
        assertEquals(0, created)
        assertFalse("setLimit" in calls.names() || "start" in calls.names())
        model.firstContentShown()
        runCurrent()
        assertEquals(listOf<Any?>(AccountId(5), 3, true), calls.made.single { it.first == "setLimit" }.second)
        assertEquals(1, created)
        assertTrue(calls.names().indexOf("setLimit") < calls.names().indexOf("start"))
    }

    @Test fun withoutAnAccountNothingStarts() {
        settings.values.remove(SettingName.ACCOUNT_IN_USE)
        app { model ->
            model.firstContentShown()
            runCurrent()
            assertFalse("start" in calls.names())
        }
    }

    // Loading

    @Test fun theLinesFollowTheStatus() = loading { model ->
        val parts = mapOf(CatalogPart.CHANNELS to PartState.Done, CatalogPart.MOVIES to PartState.WaitingForPlayback)
        status.value = status(parts)
        runCurrent()
        assertEquals(parts, model.state.value.parts)
        assertTrue(model.state.value.waitsForPlayback)
        status.value = status(mapOf(CatalogPart.CHANNELS to PartState.Done))
        runCurrent()
        assertFalse(model.state.value.waitsForPlayback)
    }

    @Test fun storedChannelsCanBeOpenedAlsoAfterAFailedLoginCheck() = loading { model ->
        status.value = status(mapOf(CatalogPart.CHANNELS to PartState.Failed(SyncProblem.WRONG_LOGIN)))
        runCurrent()
        assertFalse(model.state.value.canStart)
        topics.value = listOf(TopicRow(ChannelList.All(emptyList()), 12))
        runCurrent()
        assertTrue(model.state.value.canStart)
    }

    @Test fun doneChannelsAloneDoNotOfferLiveTv() = loading { model ->
        status.value = status(mapOf(CatalogPart.CHANNELS to PartState.Done))
        runCurrent()
        assertFalse(model.state.value.canStart)
    }

    @Test fun pictureHostsShowOnlyWhileTheNoticeIsNeeded() = loading { model ->
        assertTrue(model.state.value.pictureHosts.isEmpty())
        noticeNeeded.value = true
        runCurrent()
        assertEquals(listOf("pictures.example"), model.state.value.pictureHosts)
        noticeNeeded.value = false
        runCurrent()
        assertTrue(model.state.value.pictureHosts.isEmpty())
    }

    @Test fun startingLiveTvCountsAsHavingSeenTheNotice() = loading { model ->
        model.startLiveTv()
        runCurrent()
        assertTrue("pictureNoticeSeen" in calls.names())
    }

    private fun TestScope.moviesStored(count: Int) {
        status.value = status(mapOf(CatalogPart.MOVIES to PartState.Loading(count)))
        runCurrent()
    }

    private fun TestScope.channelsSorted() {
        topics.value = listOf(TopicRow(ChannelList.All(emptyList()), 12))
        runCurrent()
    }

    @Test fun theFirstPartWithSomethingToShowOpensByItself() = loading { model ->
        moviesStored(0)
        assertNull(model.state.value.opens)
        moviesStored(500)
        assertEquals(CatalogPart.MOVIES, model.state.value.opens)
        channelsSorted()
        assertEquals("the page that opens does not change", CatalogPart.MOVIES, model.state.value.opens)
    }

    @Test fun sortedChannelsOpenIfTheyAreFirst() = loading { model ->
        channelsSorted()
        moviesStored(500)
        assertEquals(CatalogPart.CHANNELS, model.state.value.opens)
    }

    @Test fun nothingOpensByItselfForAUserWhoLooksAtTheProgress() {
        topics.value = listOf(TopicRow(ChannelList.All(emptyList()), 12))
        loading { model ->
            moviesStored(500)
            assertNull(model.state.value.opens)
        }
    }

    @Test fun whoWaitsForTheChannelsIsNotLedToMoviesThatWereThereBefore() {
        status.value = status(mapOf(CatalogPart.MOVIES to PartState.Loading(500)))
        loading { model ->
            moviesStored(1_000)
            assertNull(model.state.value.opens)
            channelsSorted()
            assertEquals(CatalogPart.CHANNELS, model.state.value.opens)
        }
    }

    @Test fun retryLoadsThePartAgain() = loading { model ->
        model.retry(CatalogPart.SERIES)
        assertEquals(listOf<Any?>(AccountId(5), CatalogPart.SERIES), calls.made.single { it.first == "retry" }.second)
    }

    // Helpers

    private fun status(parts: Map<CatalogPart, PartState>) = CatalogStatus(parts, false, null, null, false)

    private fun app(block: suspend TestScope.(AppViewModel) -> Unit) = runTest(main) {
        val model = RealAppViewModel(
            settings, FakeLogFile(calls), FakeAccountStore(calls), { FakeHostList(calls) }, FakeConnections(calls),
            FakeSyncQueue(calls),
        ) { created++ }
        runCurrent()
        block(model)
    }

    private fun loading(block: suspend TestScope.(LoadingViewModel) -> Unit) = runTest(main) {
        val model = RealLoadingViewModel(
            FakeGate(calls), settings, FakeLiveStore(calls), FakeSyncQueue(calls), FakeHostList(calls), backgroundScope,
        )
        runCurrent()
        block(model)
    }
}
