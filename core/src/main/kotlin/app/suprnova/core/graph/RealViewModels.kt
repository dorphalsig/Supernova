package app.suprnova.core.graph

import androidx.activity.compose.LocalActivity
import androidx.compose.runtime.Composable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.LocalViewModelStoreOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import app.suprnova.core.common.Feature
import app.suprnova.core.screens.AppViewModel
import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.MovieListViewModel
import app.suprnova.core.screens.MoviePageViewModel
import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ScheduleViewModel
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.ViewModels

/** Keeps each view model of the graph in the activity or in the screen of the navigation that it belongs to. */
class RealViewModels(private val graph: CoreGraph) : ViewModels {
    override val features: Set<Feature> get() = graph.features

    @Composable override fun app(): AppViewModel = ofActivity("app", graph::appViewModel)
    @Composable override fun setup(): SetupViewModel = ofScreen("setup", graph::setupViewModel)
    @Composable override fun loading(): LoadingViewModel = ofScreen("loading", graph::loadingViewModel)
    @Composable override fun home(): HomeViewModel = ofActivity("home", graph::homeViewModel)
    @Composable override fun liveTv(): LiveTvViewModel = ofActivity("liveTv", graph::liveTvViewModel)
    @Composable override fun movies(): MoviesViewModel = ofScreen("movies", graph::moviesViewModel)
    @Composable override fun movieList(): MovieListViewModel = ofScreen("movieList", graph::movieListViewModel)
    @Composable override fun moviePage(): MoviePageViewModel = ofScreen("moviePage", graph::moviePageViewModel)
    @Composable override fun moviePlayer(): MoviePlayerViewModel = ofActivity("moviePlayer", graph::moviePlayerViewModel)
    @Composable override fun schedule(): ScheduleViewModel = ofScreen("schedule", graph::scheduleViewModel)
    @Composable override fun player(): PlayerViewModel = ofActivity("player", graph::playerViewModel)
    @Composable override fun pin(): PinViewModel = ofActivity("pin", graph::pinViewModel)
    @Composable override fun settings(): SettingsViewModel = ofActivity("settings", graph::settingsViewModel)

    @Composable
    private fun <T : Any> ofActivity(key: String, create: () -> T): T {
        val activity = checkNotNull(LocalActivity.current as? ViewModelStoreOwner) { "No activity holds the view models" }
        return of(activity, key, create)
    }

    @Composable
    private fun <T : Any> ofScreen(key: String, create: () -> T): T {
        val screen = checkNotNull(LocalViewModelStoreOwner.current) { "No screen holds the view models" }
        return of(screen, key, create)
    }

    @Suppress("UNCHECKED_CAST")
    @Composable
    private fun <T : Any> of(owner: ViewModelStoreOwner, key: String, create: () -> T): T =
        viewModel<ViewModel>(viewModelStoreOwner = owner, key = key) { create() as ViewModel } as T
}
