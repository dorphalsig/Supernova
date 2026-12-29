package app.suprnova.tv.frame

import androidx.activity.ComponentActivity
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Feature
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.Quality
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.OpenList
import app.suprnova.core.sync.CatalogPart
import kotlinx.coroutines.flow.update
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One test for each row of the table "Screen functions and navigation". The screens are stand-ins that keep their callbacks. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w960dp-h540dp-television-xhdpi")
@OptIn(ExperimentalTestApi::class)
class AppFrameTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private var setupDone: () -> Unit = {}
    private var loadingDone: () -> Unit = {}
    private lateinit var live: LiveTvEvents
    private var onPlayer: () -> Unit = {}
    private var scheduleBack: () -> Unit = {}
    private var playerSchedule: (TitleId, OpenList) -> Unit = { _, _ -> }
    private var playerBack: () -> Unit = {}
    private var pinCorrect: () -> Unit = {}
    private var pinCancel: () -> Unit = {}
    private var startAtRegions: Boolean? = null
    private var settingsLoading: () -> Unit = {}
    private var settingsBack: () -> Unit = {}
    private var checkLogin: () -> Unit = {}
    private var railInLiveTv = false

    private val screens = Screens(
        setup = { _, done -> setupDone = done },
        loading = { _, _, done, check -> loadingDone = done; checkLogin = check },
        liveTv = { _, _, events ->
            live = events
            if (railInLiveTv) ShowMenuRail()
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            Box(Modifier.testTag("topics").focusRequester(focus).focusable().size(10.dp))
        },
        schedule = { _, player, back -> onPlayer = player; scheduleBack = back },
        player = { _, _, schedule, check, back -> playerSchedule = schedule; checkLogin = check; playerBack = back },
        pin = { _, correct, cancel -> pinCorrect = correct; pinCancel = cancel },
        settings = { _, atRegions, loading, back ->
            startAtRegions = atRegions; settingsLoading = loading; settingsBack = back
        },
    )

    private val list = OpenList(ChannelList.Favorites(ProfileId(1)), false)

    private fun show(models: FakeModels): FakeModels {
        compose.setContent { CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models, screens) } }
        compose.waitForIdle()
        return models
    }

    private fun run(action: () -> Unit) {
        compose.runOnUiThread(action)
        compose.waitForIdle()
    }

    private fun back() = run { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun assertPage(name: String) {
        compose.onNodeWithTag("page:$name").assertExists()
    }

    /** Nothing in the frame handles Back, so Android closes the activity. */
    private fun assertBackLeaves() = assertFalse(compose.activity.onBackPressedDispatcher.hasEnabledCallbacks())

    private fun FakeModels.called(vararg expected: String) = assertEquals(expected.toList(), calls.filter { it != "app.firstContentShown" })

    private fun choose(tag: String) {
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.OnClick)
        compose.waitForIdle()
    }

    private fun openSettings(models: FakeModels) {
        run { live.onMenu() }
        choose("menu_settings")
        models.called("liveTv.leave", "pin.open")
        assertPage("pin")
        models.calls.clear()
        run { pinCorrect() }
        models.called("settings.open")
        assertPage("settings")
        models.calls.clear()
    }

    @Test
    fun nothingShowsBeforeTheStartIsKnownAndNobodyAsksForLiveTv() {
        val models = show(FakeModels(start = StartScreen.NOTHING))
        compose.onNodeWithTag("page:live_tv").assertDoesNotExist()
        assertEquals(0, models.liveTvAsked)
        run { models.start.value = StartScreen.LIVE_TV }
        assertPage("live_tv")
    }

    @Test
    fun theSetupLeadsToLoadingAndNeverAsksForLiveTv() {
        val models = show(FakeModels(start = StartScreen.SETUP))
        assertPage("setup")
        assertBackLeaves()
        assertEquals(0, models.liveTvAsked)
        assertEquals(emptyList<String>(), models.calls)
        run { setupDone() }
        assertPage("loading")
        assertBackLeaves()
        assertEquals(listOf("app.firstContentShown"), models.calls)
    }

    @Test
    fun loadingLeadsToLiveTvAsTheOnlyScreen() {
        val models = show(FakeModels(start = StartScreen.SETUP))
        run { setupDone() }
        assertPage("loading")
        assertBackLeaves()
        run { loadingDone() }
        assertPage("live_tv")
        assertBackLeaves()
        assertEquals(listOf("app.firstContentShown"), models.calls)
    }

    @Test
    fun theFirstPartThatIsReadyOpensByItself() {
        val models = show(FakeModels(start = StartScreen.SETUP))
        run { setupDone() }
        run { models.loadingState.update { it.copy(opens = CatalogPart.MOVIES) } }
        assertPage("movies")
        assertTrue("movies.open" in models.calls)
        back()
        assertPage("live_tv")
        assertBackLeaves()
    }

    @Test
    fun liveTvOpensThePlayerWhenTheModelSaysSoAndFromTheSmallPicture() {
        val models = show(FakeModels())
        run { models.playerOpens.tryEmit(Unit) }
        assertPage("player")
        run { playerBack() }
        assertPage("live_tv")
        run { live.onFullScreen() }
        assertPage("player")
    }

    @Test
    fun theScheduleOpensFromLiveTvAndReturns() {
        val models = show(FakeModels())
        run { live.onSchedule(TitleId(1), list) }
        assertPage("schedule")
        models.called("schedule.open")
        run { scheduleBack() }
        assertPage("live_tv")
    }

    @Test
    fun watchingFromTheScheduleLeadsToThePlayerAndBackToLiveTv() {
        show(FakeModels())
        run { live.onFullScreen() }
        run { playerSchedule(TitleId(1), list) }
        assertPage("schedule")
        run { onPlayer() }
        assertPage("player")
        back()
        assertPage("live_tv")
    }

    @Test
    fun liveTvLeadsToLoadingFromWhereBackLeaves() {
        show(FakeModels())
        run { live.onLoading() }
        assertPage("loading")
        assertBackLeaves()
    }

    @Test
    fun theMenuTakesTheFocusAndBackOrRightReturnIt() {
        show(FakeModels())
        compose.onNodeWithTag("side_menu").assertDoesNotExist()
        run { live.onMenu() }
        compose.onNodeWithTag("menu_live_tv").assertIsFocused()
        back()
        compose.onNodeWithTag("side_menu").assertDoesNotExist()
        compose.onNodeWithTag("topics").assertIsFocused()
        run { live.onMenu() }
        compose.onNodeWithTag("menu_live_tv").performKeyInput { pressKey(Key.DirectionRight) }
        compose.onNodeWithTag("side_menu").assertDoesNotExist()
        compose.onNodeWithTag("topics").assertIsFocused()
        run { live.onMenu() }
        choose("menu_live_tv")
        compose.onNodeWithTag("topics").assertIsFocused()
    }

    /** Compose keeps only the first tag of an element, so each of the two needs its own. */
    @Test
    fun theOpenMenuHasBothItsTagsAndTheRailOnlyOne() {
        railInLiveTv = true
        show(FakeModels())
        compose.onNodeWithTag("side_menu").assertExists()
        compose.onNodeWithTag("screen:live_menu").assertDoesNotExist()
        run { live.onMenu() }
        compose.onNodeWithTag("side_menu").assertExists()
        compose.onNode(hasTestTag("screen:live_menu") and hasAnyDescendant(isFocused())).assertExists()
    }

    @Test
    fun theOpenMenuKeepsTheFocusUpAndDownReachAllEntries() {
        railInLiveTv = true
        show(FakeModels())
        run { live.onMenu() }
        compose.onNodeWithTag("menu_live_tv").performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("menu_movies").assertIsFocused().performKeyInput { pressKey(Key.DirectionDown) }
        compose.onNodeWithTag("menu_settings").assertIsFocused().performKeyInput {
            pressKey(Key.DirectionLeft)
            pressKey(Key.DirectionDown)
        }
        compose.onNodeWithTag("menu_settings").assertIsFocused().performKeyInput { pressKey(Key.DirectionUp) }
        compose.onNodeWithTag("menu_movies").assertIsFocused()
    }

    @Test
    fun moviesLeadsBackToLiveTvByItsMenu() {
        railInLiveTv = true
        val models = show(FakeModels())
        run { live.onMenu() }
        choose("menu_movies")
        assertPage("movies")
        models.called("liveTv.leave", "movies.open")
        models.calls.clear()
        // Without movies the page still has the focus, so Left opens the menu.
        compose.onNode(isFocused()).performKeyInput { pressKey(Key.DirectionLeft) }
        compose.waitForIdle()
        choose("menu_live_tv")
        assertPage("live_tv")
        models.called()
    }

    @Test
    fun liveTvLeavesTheApp() {
        show(FakeModels())
        run { live.onLeaveApp() }
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun editingRegionsAsksForThePinAndOpensSettingsAtTheRegions() {
        val models = show(FakeModels())
        run { live.onEditRegions() }
        models.called("liveTv.leave", "pin.open")
        assertPage("pin")
        run { pinCorrect() }
        assertPage("settings")
        assertEquals(true, startAtRegions)
    }

    @Test
    fun settingsOpensAfterThePin() {
        val models = show(FakeModels())
        openSettings(models)
        assertEquals(false, startAtRegions)
    }

    @Test
    fun cancelOnThePinPromptLeadsToLiveTv() {
        show(FakeModels())
        run { live.onMenu() }
        choose("menu_settings")
        run { pinCancel() }
        assertPage("live_tv")
    }

    @Test
    fun withoutTheFeatureSettingsTheMenuHasNoSettings() {
        show(FakeModels(features = emptySet()))
        run { live.onMenu() }
        compose.onNodeWithTag("menu_live_tv").assertExists()
        compose.onNodeWithTag("menu_settings").assertDoesNotExist()
    }

    @Test
    fun settingsAsksForThePinAgain() {
        val models = show(FakeModels())
        openSettings(models)
        run { models.settingsState.value = models.settingsState.value.copy(needsPin = true) }
        models.called("pin.open")
        assertPage("pin")
        assertPage("settings")
        models.calls.clear()
        run { pinCorrect() }
        models.called("settings.open")
        run { models.settingsState.value = models.settingsState.value.copy(needsPin = false) }
        compose.onNodeWithTag("page:pin").assertDoesNotExist()
        run { models.settingsState.value = models.settingsState.value.copy(needsPin = true) }
        models.calls.clear()
        run { pinCancel() }
        models.called("settings.leave")
        assertPage("live_tv")
    }

    @Test
    fun settingsLeadsToLoadingAndBackFromThereToLiveTv() {
        val models = show(FakeModels())
        openSettings(models)
        run { settingsLoading() }
        models.called("settings.leave")
        assertPage("loading")
        back()
        assertPage("live_tv")
    }

    @Test
    fun backInSettingsLeadsToLiveTv() {
        val models = show(FakeModels())
        openSettings(models)
        run { settingsBack() }
        models.called("settings.leave")
        assertPage("live_tv")
    }

    @Test
    fun thePlayerStaysWhileIdleAfterTuneAndClosesWhenAChannelEnds() {
        val models = show(FakeModels())
        run { live.onFullScreen() }
        assertPage("player")
        run { models.player(PlayerState.Loading(channel())) }
        assertPage("player")
        run { models.player(PlayerState.Idle) }
        assertPage("live_tv")
        assertFalse("liveTv.leave" in models.calls)
        // A new visit starts fresh.
        run { live.onFullScreen() }
        assertPage("player")
    }

    @Test
    fun withoutPanelsBackFromThePlayerStopsTheChannel() {
        val models = show(FakeModels(features = emptySet()))
        run { live.onFullScreen() }
        back()
        assertPage("live_tv")
        models.called("liveTv.leave")
    }

    @Test
    fun withPanelsBackFromThePlayerKeepsTheChannel() {
        val models = show(FakeModels())
        run { live.onFullScreen() }
        back()
        assertPage("live_tv")
        models.called()
    }

    private fun channel() = PlayableChannel(
        ChannelCard(TitleId(1), 1, "Channel", LogoSource(AccountId(1), null, null, "CH"), Quality.HD, "", false, false, null, emptyList()),
        AccountId(1), StreamFormat.TS, null, false, false,
    )

    private fun videoWidth() = compose.onNodeWithTag("video").getUnclippedBoundsInRoot().let { (it.right - it.left).value }

    @Test
    fun theVideoIsFullOnThePlayerAndSmallWhereAChannelPlays() {
        val models = show(FakeModels())
        assertEquals(0f, videoWidth())
        run { live.onFullScreen() }
        assertEquals(960f, videoWidth())
        run { playerBack() }
        run { models.playing(1) }
        assertEquals(160f, videoWidth())
        val small = compose.onNodeWithTag("video").getUnclippedBoundsInRoot()
        assertEquals(752f, small.left.value)
        assertEquals(24f, small.top.value)
        run { live.onSchedule(TitleId(1), list) }
        assertEquals(160f, videoWidth())
        run { live.onLoading() }
        assertEquals(0f, videoWidth())
    }

    @Test
    fun withoutPanelsThereIsNoSmallPicture() {
        val models = show(FakeModels(features = emptySet()))
        run { models.playing(1) }
        assertEquals(0f, videoWidth())
    }

    /** Two screens that both ask for the menu: it is there in every frame of the change, and the focus stays. */
    @Test
    fun theRailStaysWhenOneScreenReplacesAnotherAndGoesWithTheLast() {
        val rail = MenuRail()
        var screen by mutableStateOf(1)
        val focus = FocusRequester()
        compose.setContent {
            CompositionLocalProvider(LocalMenuRail provides rail) {
                Box {
                    when (screen) {
                        1 -> ShowMenuRail()
                        2 -> ShowMenuRail()
                    }
                    Box(Modifier.testTag("content").focusRequester(focus).focusable().size(10.dp))
                    MainMenu(rail, false, true, onMoviesPage = false, {}, {}, {}, {})
                }
            }
        }
        run { focus.requestFocus() }
        compose.onNodeWithTag("side_menu").assertExists()
        compose.mainClock.autoAdvance = false
        compose.runOnUiThread { screen = 2 }
        repeat(5) {
            compose.mainClock.advanceTimeByFrame()
            compose.onNodeWithTag("side_menu").assertExists()
            compose.onNodeWithTag("content").assertIsFocused()
        }
        compose.mainClock.autoAdvance = true
        run { screen = 3 }
        compose.onNodeWithTag("side_menu").assertDoesNotExist()
    }

    @Test
    fun checkLoginLeadsFromTheLoadingScreenOverThePinToSettingsAndBack() {
        val models = show(FakeModels())
        run(live.onLoading)
        run(checkLogin)
        assertPage("pin")
        run(pinCancel)
        assertPage("loading")
        run(checkLogin)
        run(pinCorrect)
        assertPage("settings")
        assertTrue("settings.editAccount" in models.calls)
        back()
        assertPage("loading")
    }

    @Test
    fun checkLoginClosesThePlayerAndLiveTvStaysBelow() {
        val models = show(FakeModels())
        run(live.onFullScreen)
        run(checkLogin)
        assertPage("pin")
        assertTrue("liveTv.leave" in models.calls)
        run(pinCancel)
        assertPage("live_tv")
        run(live.onCheckLogin)
        run(pinCorrect)
        run(settingsBack)
        assertPage("live_tv")
    }
}
