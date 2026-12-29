package app.suprnova.core.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.suprnova.core.common.Feature
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.TitleState
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.OpenList
import app.suprnova.core.sync.CatalogPart
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("core.frame")

/**
 * The navigation rules of the table "Screen functions and navigation", the same on the TV and on the tablet.
 * The `AppFrame` of each app draws the pages and passes the events of the screens to this class.
 */
class FrameRules(private val pages: Pages, private val features: Set<Feature>) {
    private var startOpened = false

    /** True from the first loading screen or Live TV on. Before, there is no account, and nobody may ask for Live TV. */
    var hasAccount by mutableStateOf(false)
        private set

    /** True if Settings was asked for from the last row of the regions. It then opens at Regions and languages. */
    var startAtRegions = false
        private set

    private var scheduleRequest: Pair<TitleId, OpenList>? = null

    /** True from the choice of Movies in the menu until its model has read the movies again. */
    private var moviesChosen = false

    private var movieChosen: MovieId? = null

    /** Whether Settings or its PIN prompt stands on the loading screen, which Cancel and Back then lead to. */
    private var onLoadingScreen = false

    /** True if Settings was asked for with "Check login and address". It then opens with the form. */
    private var formWanted = false

    /** Waits until the start screen is known and opens it, once. */
    suspend fun openStart(start: Flow<StartScreen>) {
        if (startOpened) return
        val screen = start.first { it != StartScreen.NOTHING }
        startOpened = true
        log.info("Start: {}", screen)
        pages.only(if (screen == StartScreen.SETUP) Page.SETUP else Page.LIVE_TV)
    }

    /** Notes the page that stands now. The first content is reported to [app] once. */
    fun shown(page: String?, app: AppViewModel) {
        if (page == null) return
        log.debug("Page {}", page)
        if (!hasAccount && (page == Page.LOADING || page == Page.LIVE_TV)) {
            hasAccount = true
            app.firstContentShown()
        }
    }

    /** Where the video of the channel or the movie stands while [page] shows. [playing] says whether a channel plays. */
    fun videoPlace(page: String?, playing: Boolean): VideoPlace = when {
        page == Page.PLAYER || page == Page.MOVIE_PLAYER -> VideoPlace.FULL
        (page == Page.LIVE_TV || page == Page.SCHEDULE) && playing && Feature.PLAYER_PANELS in features -> VideoPlace.SMALL
        else -> VideoPlace.HIDDEN
    }

    /** The setup is done. Back does not lead to it. */
    fun setupFinished() = pages.only(Page.LOADING)

    /** The catalog is loaded far enough: Live TV, as the only screen. */
    fun loadingFinished() = pages.only(Page.LIVE_TV)

    /** [part] is the first one with something to show, so the user need not wait on the loading screen. Series has no page yet. */
    fun partIsReady(part: CatalogPart) {
        if (pages.current != Page.LOADING) return
        log.info("The first part that is ready opens: {}", part)
        loadingFinished()
        if (part == CatalogPart.MOVIES) openMovies(liveTv = null)
    }

    /**
     * Movies was chosen in the menu: the channel stops and the page stands directly on top of Live TV. While Movies stands,
     * the same choice changes nothing.
     */
    fun openMovies(liveTv: LiveTvViewModel?) {
        if (pages.current == Page.MOVIES) return
        liveTv?.leave()
        moviesChosen = true
        pages.overLiveTv(Page.MOVIES)
    }

    /** Lets the model of Movies read again, once for each [openMovies], so not on the way back from a movie. */
    fun loadMovies(model: MoviesViewModel) {
        if (!moviesChosen) return
        moviesChosen = false
        model.open()
    }

    /** A movie was chosen on the wall: its page. */
    fun openMovie(movie: MovieId) {
        movieChosen = movie
        pages.open(Page.MOVIE_PAGE)
    }

    /** Hands the movie of the last [openMovie] to the model of its page. */
    fun loadMoviePage(model: MoviePageViewModel) {
        movieChosen?.let(model::open)
    }

    /** `MoviePageViewModel.play` was called: the player over the page of the movie. */
    fun openMoviePlayer() = pages.open(Page.MOVIE_PLAYER)

    /** Stops the movie and returns to its page. A second call, such as for the `Idle` that follows, changes nothing. */
    fun closeMoviePlayer(model: MoviePlayerViewModel) {
        if (pages.current != Page.MOVIE_PLAYER) return
        model.leave()
        pages.back()
    }

    /** Returns when the movie player is to close by itself: at `Ended`, and at an `Idle` after another state. */
    suspend fun awaitMoviePlayerEnd(player: Flow<TitleState>) {
        var seenOther = false
        player.first { state ->
            if (state != TitleState.Idle) seenOther = true
            state is TitleState.Ended || (state == TitleState.Idle && seenOther)
        }
    }

    /** `LiveTvViewModel.playerOpens`: the player, unless the user has left Live TV in the meantime. */
    fun playerOpens() {
        if (pages.current == Page.LIVE_TV) openPlayer()
    }

    /** The player over the page that stands. */
    fun openPlayer() = pages.open(Page.PLAYER)

    /** The schedule of a channel, from Live TV or from the player. */
    fun openSchedule(title: TitleId, list: OpenList) {
        scheduleRequest = title to list
        pages.open(Page.SCHEDULE)
    }

    /** Hands the channel of the last [openSchedule] to the model of the schedule. */
    fun loadSchedule(model: ScheduleViewModel) {
        scheduleRequest?.let { (title, list) -> model.open(title, list) }
    }

    /** Watching from the schedule. Back on the player then leads to Live TV. */
    fun watchFromSchedule() = pages.overLiveTv(Page.PLAYER)

    /** Back from the schedule. */
    fun leaveSchedule() = pages.back()

    /**
     * Closes the player. Without the panels there is no small picture, so the channel stops. Once another page stands, nothing
     * happens: the player can report its end after [checkLogin] has closed it.
     */
    fun closePlayer(liveTv: LiveTvViewModel?) {
        if (pages.current != Page.PLAYER) return
        if (Feature.PLAYER_PANELS !in features) liveTv?.leave()
        pages.backToLiveTv()
    }

    /** Returns when the player is to close by itself. `Idle` counts only after another state: tune returns early. */
    suspend fun awaitPlayerEnd(player: Flow<PlayerState>) {
        var seenOther = false
        player.map { it == PlayerState.Idle }.first { idle ->
            if (!idle) seenOther = true
            idle && seenOther
        }
    }

    /** Live TV needs the loading screen. */
    fun reload() = pages.only(Page.LOADING)

    /** The way to Settings: the channel stops and the PIN prompt follows. [liveTv] is null if it was left before, as on Movies. */
    fun openSettings(liveTv: LiveTvViewModel?, atRegions: Boolean) {
        startAtRegions = atRegions
        onLoadingScreen = false
        formWanted = false
        liveTv?.leave()
        pages.open(Page.PIN)
    }

    /**
     * "Check login and address": the way to the form over the PIN prompt. The page closes as with Back, but the loading screen
     * stays below. [liveTv] stops the channel, and is null where none plays: on the loading screen and on Movies.
     */
    fun checkLogin(liveTv: LiveTvViewModel?) {
        val fromLoading = pages.current == Page.LOADING
        if (!fromLoading) pages.backToLiveTv()
        openSettings(liveTv, atRegions = false)
        onLoadingScreen = fromLoading
        formWanted = true
    }

    /** Begins an empty PIN prompt for Settings. */
    fun askForPin(pin: PinViewModel) = pin.open(Purpose.SETTINGS)

    /** The right PIN before Settings. */
    fun pinAccepted(settings: SettingsViewModel) {
        settings.open()
        if (formWanted) settings.editAccount(true)
        if (onLoadingScreen) {
            // Settings takes the place of the prompt. There may be no Live TV below.
            pages.back()
            pages.open(Page.SETTINGS)
        } else {
            pages.overLiveTv(Page.SETTINGS)
        }
    }

    /** Cancel on the PIN prompt before Settings. */
    fun pinCanceled() = closeToPageBelow(Page.PIN)

    /** The right PIN on the prompt over Settings, which asks again after a while. Settings stays. */
    fun pinAcceptedAgain(settings: SettingsViewModel) = settings.open()

    /** Back from Settings, also from the prompt over it. */
    fun leaveSettings(settings: SettingsViewModel) {
        settings.leave()
        closeToPageBelow(Page.SETTINGS)
    }

    /** Settings needs the loading screen, from where Back leads to Live TV. */
    fun reloadFromSettings(settings: SettingsViewModel) {
        settings.leave()
        if (onLoadingScreen) closeToPageBelow(Page.SETTINGS) else pages.overLiveTv(Page.LOADING)
    }

    /** From [page] to the loading screen or to Live TV. A second call does not remove the loading screen too. */
    private fun closeToPageBelow(page: String) {
        if (!onLoadingScreen) pages.backToLiveTv() else if (pages.current == page) pages.back()
    }
}
