package app.suprnova.tablet.frame

import androidx.compose.ui.test.performClick
import app.suprnova.core.common.MovieId
import androidx.activity.ComponentActivity
import app.suprnova.core.playback.VideoArea
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.test.WindowSize
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.Modifier
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.Feature
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.screens.FakeVideoArea
import app.suprnova.core.screens.FakeViewModels
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** One test for each way of the table "Screen functions and navigation". The screens are stand-ins that keep their callbacks. */
@RunWith(AndroidJUnit4::class)
@Config(qualifiers = "w1280dp-h772dp-land-xhdpi")
@OptIn(ExperimentalTestApi::class)
class AppFrameTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private val models = FakeViewModels()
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

    private val screens = Screens(
        setup = { _, done -> setupDone = done },
        loading = { _, _, done, check -> loadingDone = done; checkLogin = check },
        liveTv = { _, _, events -> live = events },
        schedule = { _, player, back -> onPlayer = player; scheduleBack = back },
        player = { _, _, schedule, check, back -> playerSchedule = schedule; checkLogin = check; playerBack = back },
        pin = { _, correct, cancel -> pinCorrect = correct; pinCancel = cancel },
        settings = { _, atRegions, loading, back -> startAtRegions = atRegions; settingsLoading = loading; settingsBack = back },
    )

    private val list = OpenList(ChannelList.Favorites(ProfileId(1)), onlyWithGuide = false)

    /** Starts the app. [toLive] goes from Home on to Live TV. */
    private fun show(start: StartScreen = StartScreen.HOME, screens: Screens = this.screens, toLive: Boolean = true) {
        models.appModel.start.value = start
        compose.setContent { CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(models, screens) } }
        compose.waitForIdle()
        if (start == StartScreen.HOME && toLive) tap("menu_live_tv")
    }

    private fun tap(tag: String) {
        compose.onNodeWithTag(tag).performClick()
        compose.waitForIdle()
    }

    private fun run(event: () -> Unit) {
        compose.runOnUiThread(event)
        compose.waitForIdle()
    }

    private fun back() = run { compose.activity.onBackPressedDispatcher.onBackPressed() }

    private fun assertPage(page: String) = compose.onNodeWithTag("page:$page").assertExists()

    private fun player(state: PlayerState) = run { models.playerModel.state.value = models.playerModel.state.value.copy(player = state) }

    private fun channel() = PlayerState.Loading(
        PlayableChannel(
            ChannelCard(
                TitleId(1), 1, "Norda News", LogoSource(AccountId(1), null, null, "NN"), Quality.HD, "News",
                isFavorite = false, isGone = false, savedEntry = null, listings = emptyList(),
            ),
            AccountId(1), StreamFormat.HLS, null, lockedNow = false, isRadio = false,
        ),
    )

    @Test
    fun theSetupLeadsToHome() {
        show(StartScreen.SETUP)
        assertPage("setup")
        run(setupDone)
        assertPage("home")
        assertEquals(listOf("firstContentShown()"), models.appModel.calls)
        assertEquals(listOf("open()"), models.homeModel.calls)
    }

    @Test
    fun everyMainPageLeadsHomeOverTheMenuAndOverBack() {
        show(toLive = false)
        for (entry in listOf("menu_live_tv", "menu_movies")) {
            tap(entry)
            tap("menu_home")
            assertPage("home")
            tap(entry)
            back()
            // Back on Live TV is the screen's, which this stand-in does not have.
            if (entry == "menu_live_tv") run(live.onBack)
            assertPage("home")
        }
        tap("menu_settings")
        run(pinCorrect)
        tap("menu_home")
        assertPage("home")
        tap("menu_settings")
        run(pinCorrect)
        tap("menu_live_tv")
        assertPage("live_tv")
        run(live.onBack)
        assertPage("home")
    }

    @Test
    fun homeOpensATopicAMovieTheLoadingScreenAndThePlayer() {
        lateinit var home: HomeEvents
        show(screens = Screens(home = { _, events -> home = events }, liveTv = screens.liveTv), toLive = false)
        run { home.onTopic(list.list) }
        assertPage("live_tv")
        assertEquals(listOf("open(${list.list})"), models.liveTvModel.calls)
        run(live.onBack)
        run { home.onMovie(MovieId(1)) }
        assertPage("movie_page")
        back()
        assertPage("home")
        run { home.onLoading() }
        assertPage("loading")
        back()
        assertPage("home")
        models.liveTvModel.calls.clear()
        run { home.onPlayer() }
        assertPage("player")
        back()
        assertPage("home")
        assertEquals(listOf("leave()"), models.liveTvModel.calls)
    }

    @Test
    fun liveTvLeadsToThePlayerAndTheScheduleAndBack() {
        show()
        run(live.onFullScreen)
        assertPage("player")
        run { playerSchedule(TitleId(1), list) }
        assertPage("schedule")
        run(scheduleBack)
        assertPage("player")
        run(playerBack)
        assertPage("live_tv")
        run { live.onSchedule(TitleId(2), list) }
        assertPage("schedule")
        assertTrue(models.scheduleModel.calls.any { it.startsWith("open(") })
        run(onPlayer)
        assertPage("player")
        back()
        assertPage("live_tv")
    }

    @Test
    fun aChannelThatStartsOpensThePlayerWhichClosesWhenItEnds() {
        show()
        run { models.liveTvModel.playerOpens.tryEmit(Unit) }
        assertPage("player")
        player(channel())
        player(PlayerState.Idle)
        assertPage("live_tv")
    }

    @Test
    fun theLastRowOfTheRegionsLeadsToSettingsAfterThePin() {
        show()
        run(live.onEditRegions)
        assertPage("pin")
        assertEquals(listOf("leave()"), models.liveTvModel.calls)
        run(pinCancel)
        assertPage("live_tv")
        run(live.onEditRegions)
        run(pinCorrect)
        assertPage("settings")
        assertEquals(true, startAtRegions)
        run(settingsBack)
        assertPage("live_tv")
        run(live.onEditRegions)
        run(pinCorrect)
        run(settingsLoading)
        assertPage("loading")
        back()
        assertPage("home")
    }

    @Test
    fun settingsAsksForThePinAgainAboveItsScreen() {
        show()
        run(live.onEditRegions)
        run(pinCorrect)
        run { models.settingsModel.state.value = models.settingsModel.state.value.copy(needsPin = true) }
        assertPage("settings")
        assertPage("pin")
        run(pinCorrect)
        assertTrue(models.settingsModel.calls.count { it == "open()" } == 2)
    }

    @Test
    fun liveTvReloadsLeadsHomeAndHomeLeavesTheApp() {
        show()
        run(live.onMenu)
        assertPage("live_tv")
        run(live.onLoading)
        assertPage("loading")
        run(loadingDone)
        run(live.onBack)
        assertPage("home")
        // Without waiting for the screen afterwards: a finishing activity has none.
        compose.runOnUiThread { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertTrue(compose.activity.isFinishing)
    }

    @Test
    fun theVideoIsSmallBesideLiveTvWhileAChannelPlaysAndFillsThePlayer() {
        models.liveTvModel.state.value = models.liveTvModel.state.value.copy(playing = TitleId(1))
        show()
        compose.onNodeWithTag("fake_video").assertExists()
        val small = compose.onNodeWithTag("fake_video").fetchSemanticsNode().size
        run(live.onFullScreen)
        assertTrue(compose.onNodeWithTag("fake_video").fetchSemanticsNode().size.width > small.width)
    }

    @Test
    fun theScreensOfLaterStoriesSayThatTheyAreNotBuilt() {
        show(screens = Screens(liveTv = screens.liveTv))
        run { live.onSchedule(TitleId(1), list) }
        compose.onNodeWithText("Not built yet").assertExists()
    }

    /** A new surface would stop the picture. The size of the window changes, as it does when the tablet is turned or the screen shared. */
    @Test
    fun theVideoSurfaceStaysWhenTheScreenIsTurnedOrShared() {
        var made = 0
        var dropped = 0
        val area = object : VideoArea {
            @Composable
            override fun Show(modifier: Modifier) {
                DisposableEffect(Unit) {
                    made++
                    onDispose { dropped++ }
                }
                Box(modifier)
            }
        }
        var size by mutableStateOf(DpSize(1280.dp, 772.dp))
        compose.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowSize(size)) {
                CompositionLocalProvider(LocalVideoArea provides area) { AppFrame(models, screens) }
            }
        }
        compose.waitForIdle()
        tap("menu_live_tv")
        run(live.onFullScreen)
        // Upright, then beside another app in both directions.
        for (next in listOf(DpSize(800.dp, 1252.dp), DpSize(640.dp, 772.dp), DpSize(800.dp, 600.dp), DpSize(1280.dp, 772.dp))) {
            run { size = next }
            assertPage("player")
        }
        assertEquals(1, made)
        assertEquals(0, dropped)
    }

    @Test
    fun withoutPanelsThePlayerStopsTheChannelWhenItCloses() {
        val plain = FakeViewModels(features = Feature.entries.toSet() - Feature.PLAYER_PANELS)
        compose.setContent { CompositionLocalProvider(LocalVideoArea provides FakeVideoArea()) { AppFrame(plain, screens) } }
        compose.waitForIdle()
        tap("menu_live_tv")
        run(live.onFullScreen)
        run(playerBack)
        assertEquals(listOf("leave()"), plain.liveTvModel.calls)
    }

    @Test
    fun checkLoginLeadsFromTheLoadingScreenOverThePinToTheFormAndBack() {
        show()
        run(live.onLoading)
        run(checkLogin)
        assertPage("pin")
        run(pinCancel)
        assertPage("loading")
        run(checkLogin)
        run(pinCorrect)
        assertPage("settings")
        assertTrue("editAccount(true)" in models.settingsModel.calls)
        back()
        assertPage("loading")
    }

    @Test
    fun checkLoginClosesThePlayerAndLiveTvStaysBelow() {
        show()
        run(live.onFullScreen)
        run(checkLogin)
        assertPage("pin")
        assertEquals(listOf("leave()"), models.liveTvModel.calls)
        run(pinCancel)
        assertPage("live_tv")
        run(live.onCheckLogin)
        run(pinCorrect)
        run(settingsBack)
        assertPage("home")
    }
}
