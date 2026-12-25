package app.suprnova.tv.frame

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.ComposeNavigator
import androidx.navigation.compose.DialogNavigator
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ScheduleViewModel
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.StartScreen
import app.suprnova.core.screens.VideoPlace
import app.suprnova.core.screens.ViewModels
import app.suprnova.core.storage.OpenList
import app.suprnova.tv.live.LiveTvScreen
import app.suprnova.tv.pin.PinPrompt
import app.suprnova.tv.player.PlayerScreen
import app.suprnova.tv.schedule.ScheduleScreen
import app.suprnova.tv.settings.SettingsScreen
import app.suprnova.tv.setup.LoadingScreen
import app.suprnova.tv.setup.SetupScreen
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("tv.frame")

/** The pages of the navigation. The tag of each is `page:` and its name. */
private object Page {
    const val NOTHING = "nothing"
    const val SETUP = "setup"
    const val LOADING = "loading"
    const val LIVE_TV = "live_tv"
    const val SCHEDULE = "schedule"
    const val PLAYER = "player"
    const val PIN = "pin"
    const val SETTINGS = "settings"
}

/** What the frame keeps between its pages. */
private class FrameState {
    var startOpened by mutableStateOf(false)

    /** True from the first loading screen or Live TV on. Before, there is no account, and nobody may ask for Live TV. */
    var hasAccount by mutableStateOf(false)
    var menuOpen by mutableStateOf(false)
    var startAtRegions = false
    var schedule: Pair<TitleId, OpenList>? = null
}

/** The screens that the frame connects. A test replaces them to call their callbacks. */
internal class Screens(
    val setup: @Composable (SetupViewModel, onFinished: () -> Unit) -> Unit = { model, done -> SetupScreen(model, done) },
    val loading: @Composable (LoadingViewModel, onLiveTv: () -> Unit) -> Unit = { model, done -> LoadingScreen(model, done) },
    val liveTv: @Composable (LiveTvViewModel, Set<Feature>, LiveTvEvents) -> Unit = { model, features, events ->
        LiveTvScreen(
            model, features, events.onFullScreen, events.onSchedule, events.onLoading, events.onMenu, events.onEditRegions,
            events.onLeaveApp,
        )
    },
    val schedule: @Composable (ScheduleViewModel, onPlayer: () -> Unit, onBack: () -> Unit) -> Unit =
        { model, player, back -> ScheduleScreen(model, player, back) },
    val player: @Composable (PlayerViewModel, Set<Feature>, onSchedule: (TitleId, OpenList) -> Unit, onBack: () -> Unit) -> Unit =
        { model, features, schedule, back -> PlayerScreen(model, features, schedule, back) },
    val pin: @Composable (PinViewModel, onCorrect: () -> Unit, onCancel: () -> Unit) -> Unit =
        { model, correct, cancel -> PinPrompt(model, correct, cancel) },
    val settings: @Composable (SettingsViewModel, startAtRegions: Boolean, onLoading: () -> Unit, onBack: () -> Unit) -> Unit =
        { model, atRegions, loading, back -> SettingsScreen(model, atRegions, loading, back) },
)

/** The callbacks of the Live TV screen. */
internal class LiveTvEvents(
    val onFullScreen: () -> Unit,
    val onSchedule: (TitleId, OpenList) -> Unit,
    val onLoading: () -> Unit,
    val onMenu: () -> Unit,
    val onEditRegions: () -> Unit,
    val onLeaveApp: () -> Unit,
)

/** The frame of the TV app: colors, side menu, every connection between the screens and the video. The activity calls only this. */
@Composable
fun AppFrame(models: ViewModels) {
    AppFrame(models, remember { Screens() })
}

@Composable
internal fun AppFrame(models: ViewModels, screens: Screens) {
    AppTheme {
        val context = LocalContext.current
        // Not saved on purpose: in a new process the app begins at `start` again.
        val nav = remember {
            NavHostController(context).apply {
                navigatorProvider.addNavigator(ComposeNavigator())
                navigatorProvider.addNavigator(DialogNavigator())
            }
        }
        val frame = remember { FrameState() }
        val rail = remember { MenuRail() }
        val app = models.app()
        val current = nav.currentBackStackEntryAsState().value?.destination?.route

        LaunchedEffect(app) {
            if (frame.startOpened) return@LaunchedEffect
            val start = app.start.first { it != StartScreen.NOTHING }
            frame.startOpened = true
            log.info("Start: {}", start)
            nav.only(
                when (start) {
                    StartScreen.SETUP -> Page.SETUP
                    StartScreen.LOADING -> Page.LOADING
                    else -> Page.LIVE_TV
                },
            )
        }
        if (current == Page.LOADING || current == Page.LIVE_TV) {
            LaunchedEffect(Unit) {
                if (!frame.hasAccount) {
                    frame.hasAccount = true
                    app.firstContentShown()
                }
            }
        }
        LaunchedEffect(current) {
            if (current != null) log.debug("Page {}", current)
            frame.menuOpen = false
        }

        val liveTv: LiveTvViewModel? = if (frame.hasAccount) models.liveTv() else null
        if (liveTv != null) {
            LaunchedEffect(liveTv) {
                liveTv.playerOpens.collect { if (nav.page == Page.LIVE_TV) nav.open(Page.PLAYER) }
            }
        }
        val playing = liveTv?.state?.collectAsStateWithLifecycle()?.value?.playing
        val video = when {
            current == Page.PLAYER -> VideoPlace.FULL
            (current == Page.LIVE_TV || current == Page.SCHEDULE) && playing != null && Feature.PLAYER_PANELS in models.features ->
                VideoPlace.SMALL
            else -> VideoPlace.HIDDEN
        }

        val pageFocus = remember { FocusRequester() }
        fun openSchedule(title: TitleId, list: OpenList) {
            frame.schedule = title to list
            nav.open(Page.SCHEDULE)
        }

        // The channel stops, and the PIN prompt follows.
        fun prepareSettings(atRegions: Boolean) {
            frame.startAtRegions = atRegions
            frame.menuOpen = false
            liveTv?.leave()
        }

        CompositionLocalProvider(LocalMenuRail provides rail) {
            Box(Modifier.fillMaxSize().background(AppColors.Background)) {
                Box(Modifier.fillMaxSize().focusRequester(pageFocus).focusRestorer().focusGroup()) {
                    NavHost(
                        navController = nav,
                        startDestination = Page.NOTHING,
                        enterTransition = { EnterTransition.None },
                        exitTransition = { ExitTransition.None },
                        popEnterTransition = { EnterTransition.None },
                        popExitTransition = { ExitTransition.None },
                    ) {
                        composable(Page.NOTHING) { Box(Modifier.fillMaxSize()) }
                        composable(Page.SETUP) {
                            PageBox(Page.SETUP) { screens.setup(models.setup()) { nav.only(Page.LOADING) } }
                        }
                        composable(Page.LOADING) {
                            PageBox(Page.LOADING) { screens.loading(models.loading()) { nav.only(Page.LIVE_TV) } }
                        }
                        composable(Page.LIVE_TV) {
                            val model = models.liveTv()
                            val activity = LocalActivity.current
                            PageBox(Page.LIVE_TV) {
                                screens.liveTv(
                                    model,
                                    models.features,
                                    LiveTvEvents(
                                        onFullScreen = { nav.open(Page.PLAYER) },
                                        onSchedule = ::openSchedule,
                                        onLoading = { nav.only(Page.LOADING) },
                                        onMenu = { frame.menuOpen = true },
                                        onEditRegions = {
                                            prepareSettings(atRegions = true)
                                            nav.open(Page.PIN)
                                        },
                                        onLeaveApp = { activity?.finish() },
                                    ),
                                )
                            }
                        }
                        composable(Page.SCHEDULE) {
                            val model = models.schedule()
                            LaunchedEffect(model) { frame.schedule?.let { (title, list) -> model.open(title, list) } }
                            PageBox(Page.SCHEDULE) {
                                // Back on the player then leads to Live TV.
                                screens.schedule(model, { nav.overLiveTv(Page.PLAYER) }, { nav.popBackStack() })
                            }
                        }
                        // The player is drawn above the video, see below.
                        composable(Page.PLAYER) { Box(Modifier.fillMaxSize()) }
                        composable(Page.PIN) {
                            val pin = models.pin()
                            val settings = models.settings()
                            // Before the prompt shows, so that it does not see the state of an earlier visit.
                            var opened by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) {
                                pin.open(Purpose.SETTINGS)
                                opened = true
                            }
                            PageBox(Page.PIN) {
                                if (opened) {
                                    screens.pin(
                                        pin,
                                        {
                                            settings.open()
                                            nav.overLiveTv(Page.SETTINGS)
                                        },
                                        { nav.backToLiveTv() },
                                    )
                                }
                            }
                        }
                        composable(Page.SETTINGS) {
                            SettingsPage(
                                models = models,
                                screens = screens,
                                startAtRegions = frame.startAtRegions,
                                onLoading = { nav.overLiveTv(Page.LOADING) },
                                onBack = { nav.backToLiveTv() },
                            )
                        }
                    }
                }
                VideoLayer(video)
                if (current == Page.PLAYER) {
                    PlayerPage(models, screens, onSchedule = ::openSchedule, onBack = {
                        if (Feature.PLAYER_PANELS !in models.features) liveTv?.leave()
                        nav.backToLiveTv()
                    })
                }
                // Only Live TV has the side menu on the TV.
                if (current == Page.LIVE_TV) {
                    fun close() {
                        frame.menuOpen = false
                        pageFocus.requestFocus()
                    }
                    if (frame.menuOpen) BackHandler { close() }
                    MainMenu(
                        rail = rail,
                        open = frame.menuOpen,
                        withSettings = Feature.SETTINGS in models.features,
                        onLiveTv = ::close,
                        onSettings = {
                            prepareSettings(atRegions = false)
                            nav.open(Page.PIN)
                        },
                        onClose = ::close,
                    )
                }
            }
        }
    }
}

@Composable
private fun PageBox(name: String, content: @Composable () -> Unit) {
    Box(Modifier.testTag("page:$name").fillMaxSize()) { content() }
}

@Composable
private fun PlayerPage(models: ViewModels, screens: Screens, onSchedule: (TitleId, OpenList) -> Unit, onBack: () -> Unit) {
    val model = models.player()
    // Back without a handler of the screen.
    BackHandler { onBack() }
    LaunchedEffect(model) {
        // `Idle` closes the player only after another state: tune returns while the channel is still being read.
        var seenOther = false
        model.state.map { it.player == PlayerState.Idle }.first { idle ->
            if (!idle) seenOther = true
            idle && seenOther
        }
        onBack()
    }
    PageBox(Page.PLAYER) { screens.player(model, models.features, onSchedule, onBack) }
}

@Composable
private fun SettingsPage(models: ViewModels, screens: Screens, startAtRegions: Boolean, onLoading: () -> Unit, onBack: () -> Unit) {
    val settings = models.settings()
    val needsPin = settings.state.collectAsStateWithLifecycle().value.needsPin
    var prompt by remember { mutableStateOf(false) }
    val pin = if (needsPin) models.pin() else null
    LaunchedEffect(needsPin) {
        pin?.open(Purpose.SETTINGS)
        prompt = needsPin
    }
    val leaveThenBack = {
        settings.leave()
        onBack()
    }
    // Before the screen, so that its own handlers for Back come first.
    BackHandler { leaveThenBack() }
    Box(Modifier.testTag("page:${Page.SETTINGS}").fillMaxSize()) {
        screens.settings(settings, startAtRegions, {
            settings.leave()
            onLoading()
        }, leaveThenBack)
    }
    if (prompt && pin != null) {
        // The focus cannot leave the prompt for the settings below it.
        Box(
            Modifier.testTag("page:${Page.PIN}").fillMaxSize().background(AppColors.Background)
                .keepsFocus().focusGroup(),
        ) {
            screens.pin(pin, { settings.open() }, leaveThenBack)
        }
    }
}

private val NavHostController.page: String? get() = currentDestination?.route

/** Opens [page] on top. A second call for the same page changes nothing. */
private fun NavHostController.open(page: String) = navigate(page) { launchSingleTop = true }

/** [page] as the only screen: Back leaves the app. */
private fun NavHostController.only(page: String) = navigate(page) {
    popUpTo(graph.id) { inclusive = true }
}

/** [page] directly on top of Live TV. */
private fun NavHostController.overLiveTv(page: String) = navigate(page) { popUpTo(Page.LIVE_TV) }

private fun NavHostController.backToLiveTv() {
    if (!popBackStack(Page.LIVE_TV, inclusive = false)) only(Page.LIVE_TV)
}
