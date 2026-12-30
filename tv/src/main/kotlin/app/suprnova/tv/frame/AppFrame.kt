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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import app.suprnova.core.common.Feature
import app.suprnova.core.common.MovieId
import app.suprnova.core.catalog.Genre
import app.suprnova.core.screens.MovieListViewModel
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.tv.movies.MoviePageScreen
import app.suprnova.tv.movies.MovieListScreen
import app.suprnova.tv.movies.MoviesScreen
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.FrameRules
import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.storage.ChannelList
import app.suprnova.tv.home.HomeScreen
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.MoviePageViewModel
import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.NavPages
import app.suprnova.core.screens.Page
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ScheduleViewModel
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.ViewModels
import app.suprnova.core.storage.OpenList
import app.suprnova.tv.live.LiveTvScreen
import app.suprnova.tv.pin.PinPrompt
import app.suprnova.tv.player.MoviePlayerScreen
import app.suprnova.tv.player.PlayerScreen
import app.suprnova.tv.schedule.ScheduleScreen
import app.suprnova.tv.settings.SettingsScreen
import app.suprnova.tv.setup.LoadingScreen
import app.suprnova.tv.setup.SetupScreen
import kotlinx.coroutines.flow.map

/** The screens that the frame connects. A test replaces them to call their callbacks. */
internal class Screens(
    val setup: @Composable (SetupViewModel, onFinished: () -> Unit) -> Unit = { model, done -> SetupScreen(model, done) },
    val loading: @Composable (LoadingViewModel, Set<Feature>, onLiveTv: () -> Unit, onCheckLogin: () -> Unit) -> Unit =
        { model, features, done, check -> LoadingScreen(model, features, done, check) },
    val liveTv: @Composable (LiveTvViewModel, Set<Feature>, LiveTvEvents) -> Unit = { model, features, events ->
        LiveTvScreen(
            model, features, events.onFullScreen, events.onSchedule, events.onLoading, events.onCheckLogin, events.onMenu,
            events.onEditRegions, events.onBack,
        )
    },
    val movies: @Composable (
        MoviesViewModel, Set<Feature>, onMovie: (MovieId) -> Unit, onList: (Genre?) -> Unit, onCheckLogin: () -> Unit, onMenu: () -> Unit, onBack: () -> Unit,
    ) -> Unit = { model, features, movie, list, check, menu, back -> MoviesScreen(model, features, movie, list, check, menu, back) },
    val movieList: @Composable (MovieListViewModel, onMovie: (MovieId) -> Unit, onBack: () -> Unit) -> Unit =
        { model, movie, back -> MovieListScreen(model, movie, back) },
    val moviePage: @Composable (MoviePageViewModel, onPlayer: () -> Unit, onBack: () -> Unit) -> Unit =
        { model, player, back -> MoviePageScreen(model, player, back) },
    val moviePlayer: @Composable (MoviePlayerViewModel, Set<Feature>, onCheckLogin: () -> Unit, onBack: () -> Unit) -> Unit =
        { model, features, check, back -> MoviePlayerScreen(model, features, check, back) },
    val schedule: @Composable (ScheduleViewModel, onPlayer: () -> Unit, onBack: () -> Unit) -> Unit =
        { model, player, back -> ScheduleScreen(model, player, back) },
    val player: @Composable (
        PlayerViewModel, Set<Feature>, onSchedule: (TitleId, OpenList) -> Unit, onCheckLogin: () -> Unit, onBack: () -> Unit,
    ) -> Unit = { model, features, schedule, check, back -> PlayerScreen(model, features, schedule, check, back) },
    val pin: @Composable (PinViewModel, onCorrect: () -> Unit, onCancel: () -> Unit) -> Unit =
        { model, correct, cancel -> PinPrompt(model, correct, cancel) },
    val settings: @Composable (SettingsViewModel, startAtRegions: Boolean, onLoading: () -> Unit, onBack: () -> Unit) -> Unit =
        { model, atRegions, loading, back -> SettingsScreen(model, atRegions, loading, back) },
    val home: @Composable (HomeViewModel, HomeEvents) -> Unit = { model, events ->
        HomeScreen(
            model, events.onPlayer, events.onTopic, events.onMovie, events.onLoading, events.onMenu, events.onLeaveApp,
        )
    },
)

/** The callbacks of the Home screen. */
internal class HomeEvents(
    val onPlayer: () -> Unit,
    val onTopic: (ChannelList) -> Unit,
    val onMovie: (MovieId) -> Unit,
    val onLoading: () -> Unit,
    val onMenu: () -> Unit,
    val onLeaveApp: () -> Unit,
)

/** The callbacks of the Live TV screen. */
internal class LiveTvEvents(
    val onFullScreen: () -> Unit,
    val onSchedule: (TitleId, OpenList) -> Unit,
    val onLoading: () -> Unit,
    val onCheckLogin: () -> Unit,
    val onMenu: () -> Unit,
    val onEditRegions: () -> Unit,
    val onBack: () -> Unit,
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
        val pages = remember { NavPages(context) }
        val nav = pages.controller
        val rules = remember { FrameRules(pages, models.features) }
        var menuOpen by remember { mutableStateOf(false) }
        val rail = remember { MenuRail() }
        val app = models.app()
        val current = nav.currentBackStackEntryAsState().value?.destination?.route

        LaunchedEffect(app) { rules.openStart(app.start) }
        LaunchedEffect(current) {
            rules.shown(current, app)
            menuOpen = false
        }

        val liveTv: LiveTvViewModel? = if (rules.hasAccount) models.liveTv() else null
        if (liveTv != null) {
            LaunchedEffect(liveTv) { liveTv.playerOpens.collect { rules.playerOpens() } }
        }
        val playing = liveTv?.state?.collectAsStateWithLifecycle()?.value?.playing
        val video = rules.videoPlace(current, playing != null)
        val pageFocus = remember { FocusRequester() }

        // The menu closes, then the rules take over.
        fun openSettings(atRegions: Boolean) {
            menuOpen = false
            // Away from Live TV the channel has stopped already.
            rules.openSettings(liveTv.takeIf { current == Page.LIVE_TV }, atRegions)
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
                            PageBox(Page.SETUP) { screens.setup(models.setup()) { rules.setupFinished() } }
                        }
                        composable(Page.LOADING) {
                            PageBox(Page.LOADING) { screens.loading(models.loading(), models.features, { rules.loadingFinished() }, { rules.checkLogin(null) }) }
                        }
                        composable(Page.HOME) {
                            val model = models.home()
                            val activity = LocalActivity.current
                            // Each time Home comes to the front.
                            LaunchedEffect(model) { model.open() }
                            PageBox(Page.HOME) {
                                screens.home(
                                    model,
                                    HomeEvents(
                                        onPlayer = { rules.openPlayer() },
                                        onTopic = { list -> liveTv?.let { rules.openTopic(it, list) } },
                                        onMovie = { rules.openMovie(it) },
                                        onLoading = { rules.openLoading() },
                                        onMenu = { menuOpen = true },
                                        onLeaveApp = { activity?.finish() },
                                    ),
                                )
                            }
                        }
                        composable(Page.LIVE_TV) {
                            val model = models.liveTv()
                            PageBox(Page.LIVE_TV) {
                                screens.liveTv(
                                    model,
                                    models.features,
                                    LiveTvEvents(
                                        onFullScreen = { rules.openPlayer() },
                                        onSchedule = rules::openSchedule,
                                        onLoading = { rules.openLoading() },
                                        onCheckLogin = { rules.checkLogin(liveTv) },
                                        onMenu = { menuOpen = true },
                                        onEditRegions = { openSettings(atRegions = true) },
                                        onBack = { rules.openHome(liveTv) },
                                    ),
                                )
                            }
                        }
                        composable(Page.MOVIES) {
                            val model = models.movies()
                            LaunchedEffect(model) { rules.loadMovies(model) }
                            PageBox(Page.MOVIES) {
                                screens.movies(
                                    model, models.features, { rules.openMovie(it) },
                                    { rules.openMovieList(it, model.state.value.language) }, { rules.checkLogin(null) },
                                    { menuOpen = true }, { rules.openHome(null) },
                                )
                            }
                        }
                        composable(Page.MOVIE_LIST) {
                            val model = models.movieList()
                            LaunchedEffect(model) { rules.loadMovieList(model) }
                            PageBox(Page.MOVIE_LIST) {
                                screens.movieList(model, { rules.openMovie(it) }, { rules.leaveMovieList() })
                            }
                        }
                        composable(Page.MOVIE_PAGE) {
                            val model = models.moviePage()
                            LaunchedEffect(model) { rules.loadMoviePage(model) }
                            PageBox(Page.MOVIE_PAGE) { screens.moviePage(model, { rules.openMoviePlayer() }, { pages.back() }) }
                        }
                        composable(Page.MOVIE_PLAYER) { Box(Modifier.fillMaxSize()) }
                        composable(Page.SCHEDULE) {
                            val model = models.schedule()
                            LaunchedEffect(model) { rules.loadSchedule(model) }
                            PageBox(Page.SCHEDULE) {
                                screens.schedule(model, { rules.watchFromSchedule() }, { rules.leaveSchedule() })
                            }
                        }
                        // The players are drawn above the video, see below.
                        composable(Page.PLAYER) { Box(Modifier.fillMaxSize()) }
                        composable(Page.PIN) {
                            val pin = models.pin()
                            val settings = models.settings()
                            // Before the prompt shows, so that it does not see the state of an earlier visit.
                            var opened by remember { mutableStateOf(false) }
                            LaunchedEffect(Unit) {
                                rules.askForPin(pin)
                                opened = true
                            }
                            PageBox(Page.PIN) {
                                if (opened) {
                                    screens.pin(pin, { rules.pinAccepted(settings) }, { rules.pinCanceled() })
                                }
                            }
                        }
                        composable(Page.SETTINGS) { SettingsPage(models, screens, rules) }
                    }
                }
                VideoLayer(video)
                if (current == Page.PLAYER) {
                    PlayerPage(
                        models, screens, rules, onCheckLogin = { rules.checkLogin(liveTv) }, onBack = { rules.closePlayer(liveTv) },
                    )
                }
                if (current == Page.MOVIE_PLAYER) MoviePlayerPage(models, screens, rules)
                // Home, Live TV and Movies have the side menu on the TV.
                if (current == Page.HOME || current == Page.LIVE_TV || current == Page.MOVIES) {
                    fun close() {
                        menuOpen = false
                        pageFocus.requestFocus()
                    }
                    if (menuOpen) BackHandler { close() }
                    // The focus goes back to the page first. Otherwise the menu takes it away from the next page as it closes.
                    fun leaveFor(way: () -> Unit) {
                        close()
                        way()
                    }
                    MainMenu(
                        rail = rail,
                        open = menuOpen,
                        withSettings = Feature.SETTINGS in models.features,
                        page = current,
                        onHome = { if (current == Page.HOME) close() else leaveFor { rules.openHome(liveTv) } },
                        onLiveTv = { if (current == Page.LIVE_TV) close() else leaveFor { rules.openLiveTv() } },
                        onMovies = { if (current == Page.MOVIES) close() else leaveFor { rules.openMovies(liveTv.takeIf { current == Page.LIVE_TV }) } },
                        onSettings = { openSettings(atRegions = false) },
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
private fun PlayerPage(
    models: ViewModels, screens: Screens, rules: FrameRules, onCheckLogin: () -> Unit, onBack: () -> Unit,
) {
    val model = models.player()
    // Back without a handler of the screen.
    BackHandler { onBack() }
    LaunchedEffect(model) {
        rules.awaitPlayerEnd(model.state.map { it.player })
        onBack()
    }
    PageBox(Page.PLAYER) { screens.player(model, models.features, rules::openSchedule, onCheckLogin, onBack) }
}

@Composable
private fun MoviePlayerPage(models: ViewModels, screens: Screens, rules: FrameRules) {
    val model = models.moviePlayer()
    val close = { rules.closeMoviePlayer(model) }
    LaunchedEffect(model) {
        rules.awaitMoviePlayerEnd(model.state.map { it.player })
        close()
    }
    // Leaving the app stops the movie. If it was still being read, its state was Idle all the time, so nothing else closes the page.
    var wasLeft by remember { mutableStateOf(false) }
    LifecycleEventEffect(Lifecycle.Event.ON_STOP) { wasLeft = true }
    LifecycleEventEffect(Lifecycle.Event.ON_START) { if (wasLeft && model.state.value.player == TitleState.Idle) close() }
    PageBox(Page.MOVIE_PLAYER) {
        // The movie stops before the prompt opens, and the player closes to the page of the movie, as with Back. Live TV was
        // left on the way to Home.
        screens.moviePlayer(model, models.features, { model.leave(); rules.checkLogin(null) }, close)
    }
}

@Composable
private fun SettingsPage(models: ViewModels, screens: Screens, rules: FrameRules) {
    val settings = models.settings()
    val needsPin = settings.state.collectAsStateWithLifecycle().value.needsPin
    // Leaving closes the pass, so the state asks for the PIN again. No prompt may show while the page goes away.
    var closing by remember { mutableStateOf(false) }
    val asks = needsPin && !closing
    var prompt by remember { mutableStateOf(false) }
    val pin = if (asks) models.pin() else null
    LaunchedEffect(asks) {
        pin?.let(rules::askForPin)
        prompt = asks
    }
    fun close(way: () -> Unit) {
        closing = true
        way()
    }
    val leave = { close { rules.leaveSettings(settings) } }
    // Before the screen, so that its own handlers for Back come first.
    BackHandler { leave() }
    Box(Modifier.testTag("page:${Page.SETTINGS}").fillMaxSize()) {
        screens.settings(settings, rules.startAtRegions, { close { rules.reloadFromSettings(settings) } }, leave)
    }
    if (prompt && pin != null) {
        // The focus cannot leave the prompt for the settings below it.
        Box(
            Modifier.testTag("page:${Page.PIN}").fillMaxSize().background(AppColors.Background)
                .keepsFocus().focusGroup(),
        ) {
            screens.pin(pin, { rules.pinAcceptedAgain(settings) }, leave)
        }
    }
}
