package app.suprnova.core.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import app.suprnova.core.catalog.Genre
import app.suprnova.core.common.Feature
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.Scope
import app.suprnova.core.playback.VideoArea
import app.suprnova.core.profiles.Purpose
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.OpenList
import app.suprnova.core.sync.CatalogPart
import java.time.LocalDate
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.ListingId

/** Keeps the calls that a fake received, as text such as `watch(TitleId(12), null)`. A test reads them. */
open class CallRecorder {
    val calls = mutableListOf<String>()
    protected fun call(text: String) { calls += text }
}

class FakeAppViewModel(initial: StartScreen = StartScreen.HOME) : AppViewModel, CallRecorder() {
    override val start = MutableStateFlow(initial)
    override fun firstContentShown() = call("firstContentShown()")
}

class FakeSetupViewModel(initial: SetupState = SetupState.MemoryNotice) : SetupViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun continueAfterMemoryNotice() = call("continueAfterMemoryNotice()")
    override fun setAddress(index: Int, text: String) = call("setAddress($index, $text)")
    override fun addAddress() = call("addAddress()")
    override fun removeAddress(index: Int) = call("removeAddress($index)")
    override fun setUsername(text: String) = call("setUsername($text)")
    override fun setPassword(text: String) = call("setPassword(***)")
    override fun setAccountName(text: String) = call("setAccountName($text)")
    override fun submit() = call("submit()")
    override fun enterPin(digits: String) = call("enterPin(***)")
    override fun back() = call("back()")
}

class FakeLoadingViewModel(initial: LoadingState = LoadingState(emptyMap(), canStart = false, waitsForPlayback = false)) :
    LoadingViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun retry(part: CatalogPart) = call("retry($part)")
}

class FakeLiveTvViewModel(initial: LiveTvState) : LiveTvViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override val playerOpens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override fun open(list: ChannelList) = call("open($list)")
    override fun chooseScope(scope: ScopeChoice) = call("chooseScope($scope)")
    override fun chooseChip(chip: Chip?) = call("chooseChip($chip)")
    override fun jumpToNow() = call("jumpToNow()")
    override fun jumpToEvening() = call("jumpToEvening()")
    override fun jumpToDay(day: LocalDate) = call("jumpToDay($day)")
    override fun setOnlyWithGuide(on: Boolean) = call("setOnlyWithGuide($on)")
    override fun focus(title: TitleId, time: Long) = call("focus($title, $time)")
    override fun showMore(forward: Boolean) = call("showMore($forward)")
    override fun moveTime(forward: Boolean) = call("moveTime($forward)")
    override fun watch(title: TitleId, listing: ListingId?) = call("watch($title, $listing)")
    override fun digit(value: Int) = call("digit($value)")
    override fun toggleFavorite(title: TitleId) = call("toggleFavorite($title)")
    override fun removeGone(savedEntry: Long) = call("removeGone($savedEntry)")
    override fun startMove(savedEntry: Long) = call("startMove($savedEntry)")
    override fun moveTo(row: Int) = call("moveTo($row)")
    override fun finishMove(save: Boolean) = call("finishMove($save)")
    override fun openUnnamedSlots(open: Boolean) = call("openUnnamedSlots($open)")
    override fun leave() = call("leave()")
}

class FakeHomeViewModel(initial: HomeState = HomeState(
    HomeState.Content.READING, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), profile = null, progress = null,
)) :
    HomeViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override val playerOpens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    override fun open() = call("open()")
    override fun watch(title: TitleId, list: ChannelList) = call("watch($title, $list)")
}

class FakeMoviesViewModel(initial: MoviesState = MoviesState(
    MoviesState.Content.READING, emptyList(), language = null, languages = emptyList(), own = emptyList(), problem = null,
)) :
    MoviesViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun open() = call("open()")
    override fun chooseLanguage(language: String?) = call("chooseLanguage($language)")
    override fun userMoved() = call("userMoved()")
}

class FakeMovieListViewModel(initial: MovieListState = MovieListState(null, null, emptyList(), hasMore = false, reading = true)) :
    MovieListViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun open(genre: Genre?, language: String?) = call("open($genre, $language)")
    override fun showMore() = call("showMore()")
}

class FakeMoviePageViewModel(initial: MoviePageState = MoviePageState(null, null, reading = true, problem = null)) :
    MoviePageViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun open(movie: MovieId) = call("open($movie)")
    override fun play() = call("play()")
    override fun playFromStart() = call("playFromStart()")
}

class FakeMoviePlayerViewModel(initial: MoviePlayerScreenState = ExampleStates.moviePlayer()) : MoviePlayerViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun togglePause() = call("togglePause()")
    override fun jump(forward: Boolean, held: Boolean) = call(if (held) "jumpHeld($forward)" else "jump($forward)")
    override fun seekTo(positionMs: Long) = call("seekTo($positionMs)")
    override fun touch() = call("touch()")
    override fun hideControls() = call("hideControls()")
    override fun retry() = call("retry()")
    override fun stopTrying() = call("stopTrying()")
    override fun leave() = call("leave()")
}

class FakeScheduleViewModel(initial: ScheduleState? = null) : ScheduleViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun open(title: TitleId, list: OpenList) = call("open($title, $list)")
    override fun chooseDay(day: LocalDate) = call("chooseDay($day)")
    override fun watch() = call("watch()")
}

class FakePlayerViewModel(initial: PlayerScreenState) : PlayerViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun step(up: Boolean) = call("step($up)")
    override fun digit(value: Int) = call("digit($value)")
    override fun showChannelList() = call("showChannelList()")
    override fun showLists() = call("showLists()")
    override fun showOptions() = call("showOptions()")
    override fun closePanel() = call("closePanel()")
    override fun chooseScope(scope: ScopeChoice) = call("chooseScope($scope)")
    override fun useList(list: ChannelList) = call("useList($list)")
    override fun watch(title: TitleId) = call("watch($title)")
    override fun showMore(forward: Boolean) = call("showMore($forward)")
    override fun chooseQuality(listing: ListingId) = call("chooseQuality($listing)")
    override fun chooseAudio(id: String) = call("chooseAudio($id)")
    override fun chooseSubtitles(id: String?) = call("chooseSubtitles($id)")
    override fun toggleFavorite() = call("toggleFavorite()")
    override fun retry() = call("retry()")
    override fun stopTrying() = call("stopTrying()")
    override fun otherListing() = call("otherListing()")
    override fun touch() = call("touch()")
}

class FakePinViewModel(initial: PinState = PinState.Enter(wrong = false)) : PinViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override fun open(purpose: Purpose) = call("open($purpose)")
    override fun enter(digits: String) = call("enter(***)")
    override fun cancel() = call("cancel()")
    override fun forgotPin() = call("forgotPin()")
    override fun setUsername(text: String) = call("setUsername($text)")
    override fun setPassword(text: String) = call("setPassword(***)")
    override fun submitLogin() = call("submitLogin()")
    override fun back() = call("back()")
}

class FakeSettingsViewModel(initial: SettingsState) : SettingsViewModel, CallRecorder() {
    override val state = MutableStateFlow(initial)
    override val saveDialogOpens: SharedFlow<Unit> = MutableSharedFlow(extraBufferCapacity = 1)
    override fun open() = call("open()")
    override fun leave() = call("leave()")
    override fun refreshCatalog() = call("refreshCatalog()")
    override fun setAddress(index: Int, text: String) = call("setAddress($index, $text)")
    override fun addAddress() = call("addAddress()")
    override fun removeAddress(index: Int) = call("removeAddress($index)")
    override fun setUsername(text: String) = call("setUsername($text)")
    override fun setPassword(text: String) = call("setPassword(***)")
    override fun editAccount(open: Boolean) = call("editAccount($open)")
    override fun saveAccount() = call("saveAccount()")
    override fun saveScopes(scopes: List<Scope>) = call("saveScopes($scopes)")
    override fun setPublicGuides(on: Boolean) = call("setPublicGuides($on)")
    override fun setProviderPictures(on: Boolean) = call("setProviderPictures($on)")
    override fun setChannelReference(on: Boolean) = call("setChannelReference($on)")
    override fun setDebugLog(on: Boolean) = call("setDebugLog($on)")
    override fun saveLog() = call("saveLog()")
    override fun saveLogTo(target: Uri) = call("saveLogTo($target)")
    override fun saveLogToStorage() = call("saveLogToStorage()")
}

/** A colored area in place of the video. The tests find it by its tag `fake_video`. */
class FakeVideoArea : VideoArea {
    @Composable
    override fun Show(modifier: Modifier) {
        Box(modifier.fillMaxSize().background(Color(0xFF2B4A6F)).testTag("fake_video"))
    }
}

/**
 * The fakes of all view models. A test sets the state of one fake, then draws the screen with it.
 * `features` decides which parts of the app are on, as in the real graph.
 */
class FakeViewModels(override var features: Set<Feature> = Feature.entries.toSet()) : ViewModels {
    val appModel = FakeAppViewModel()
    val setupModel = FakeSetupViewModel()
    val loadingModel = FakeLoadingViewModel()
    val homeModel = FakeHomeViewModel()
    val liveTvModel = FakeLiveTvViewModel(ExampleStates.placeholderLiveTv)
    val moviesModel = FakeMoviesViewModel()
    val movieListModel = FakeMovieListViewModel()
    val moviePageModel = FakeMoviePageViewModel()
    val moviePlayerModel = FakeMoviePlayerViewModel()
    val scheduleModel = FakeScheduleViewModel()
    val playerModel = FakePlayerViewModel(ExampleStates.placeholderPlayer)
    val pinModel = FakePinViewModel()
    val settingsModel = FakeSettingsViewModel(ExampleStates.placeholderSettings)

    @Composable override fun app(): AppViewModel = appModel
    @Composable override fun setup(): SetupViewModel = setupModel
    @Composable override fun loading(): LoadingViewModel = loadingModel
    @Composable override fun home(): HomeViewModel = homeModel
    @Composable override fun liveTv(): LiveTvViewModel = liveTvModel
    @Composable override fun movies(): MoviesViewModel = moviesModel
    @Composable override fun movieList(): MovieListViewModel = movieListModel
    @Composable override fun moviePage(): MoviePageViewModel = moviePageModel
    @Composable override fun moviePlayer(): MoviePlayerViewModel = moviePlayerModel
    @Composable override fun schedule(): ScheduleViewModel = scheduleModel
    @Composable override fun player(): PlayerViewModel = playerModel
    @Composable override fun pin(): PinViewModel = pinModel
    @Composable override fun settings(): SettingsViewModel = settingsModel
}
