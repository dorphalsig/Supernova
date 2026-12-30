package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import app.suprnova.core.common.Feature
import kotlinx.coroutines.flow.StateFlow

interface AppViewModel {
    val start: StateFlow<StartScreen>
    fun firstContentShown()                    // called once by the frame: Home stands, also with an empty state
}

enum class StartScreen { NOTHING, SETUP, HOME }   // NOTHING: only the background color

interface ViewModels {                         // RealViewModels in core/graph, a fake in tests
    val features: Set<Feature>
    @Composable fun app(): AppViewModel
    @Composable fun setup(): SetupViewModel
    @Composable fun loading(): LoadingViewModel
    @Composable fun home(): HomeViewModel
    @Composable fun liveTv(): LiveTvViewModel
    @Composable fun movies(): MoviesViewModel
    @Composable fun movieList(): MovieListViewModel
    @Composable fun moviePage(): MoviePageViewModel
    @Composable fun moviePlayer(): MoviePlayerViewModel
    @Composable fun schedule(): ScheduleViewModel
    @Composable fun player(): PlayerViewModel
    @Composable fun pin(): PinViewModel
    @Composable fun settings(): SettingsViewModel
}

enum class VideoPlace { HIDDEN, SMALL, FULL }
