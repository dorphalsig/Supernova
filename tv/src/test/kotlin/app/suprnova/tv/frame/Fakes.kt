package app.suprnova.tv.frame

import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.isFocused
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.ComposeUiTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import app.suprnova.core.common.Feature
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.TitleState
import app.suprnova.core.playback.VideoArea
import app.suprnova.core.screens.*
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.NowNext
import java.lang.reflect.Proxy
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow

/** Stand-ins for the view models: each notes its calls and hands out flows that the test sets. */
class FakeModels(override val features: Set<Feature> = Feature.entries.toSet(), start: StartScreen = StartScreen.HOME) : ViewModels {
    val calls = mutableListOf<String>()
    var liveTvAsked = 0
    val start = MutableStateFlow(start)
    val liveState = MutableStateFlow(liveTvState())
    val playerOpens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val homeOpens = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val playerState = MutableStateFlow(playerState(PlayerState.Idle))
    val settingsState = MutableStateFlow(settingsState())

    fun playing(title: Long?) {
        liveState.value = liveState.value.copy(playing = title?.let(::TitleId))
    }

    fun player(state: PlayerState) {
        playerState.value = playerState.value.copy(player = state)
    }

    private inline fun <reified T : Any> model(name: String, vararg values: Pair<String, Any>): T {
        val getters = values.toMap()
        return Proxy.newProxyInstance(T::class.java.classLoader, arrayOf(T::class.java)) { proxy, method, args ->
            when {
                method.name == "equals" -> proxy === args[0]
                method.name == "hashCode" -> System.identityHashCode(proxy)
                method.name == "toString" -> name
                method.name in getters -> getters[method.name]
                // A function with a value class has a suffix after a dash in its name.
                else -> calls.add("$name.${method.name.substringBefore('-')}").let { null }
            }
        } as T
    }

    private val app = model<AppViewModel>("app", "getStart" to this.start)
    private val setup = model<SetupViewModel>("setup", "getState" to MutableStateFlow<SetupState>(SetupState.MemoryNotice))
    private val loading = model<LoadingViewModel>("loading", "getState" to MutableStateFlow(LoadingState(emptyMap(), false, false)))
    private val home = model<HomeViewModel>(
        "home", "getState" to MutableStateFlow(HomeState(HomeState.Content.READING, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), null, null)),
        "getPlayerOpens" to homeOpens,
    )
    private val live = model<LiveTvViewModel>("liveTv", "getState" to liveState, "getPlayerOpens" to playerOpens)
    private val schedule = model<ScheduleViewModel>("schedule", "getState" to MutableStateFlow<ScheduleState?>(null))
    private val playerModel = model<PlayerViewModel>("player", "getState" to playerState)
    private val pin = model<PinViewModel>("pin", "getState" to MutableStateFlow<PinState>(PinState.Enter(false)))
    private val settings = model<SettingsViewModel>("settings", "getState" to settingsState, "getSaveDialogOpens" to MutableSharedFlow<Unit>())

    private val movies = model<MoviesViewModel>(
        "movies", "getState" to MutableStateFlow(MoviesState(MoviesState.Content.READING, emptyList(), null, emptyList(), emptyList(), null)),
    )

    private val movieList = model<MovieListViewModel>(
        "movieList", "getState" to MutableStateFlow(MovieListState(null, null, emptyList(), hasMore = false, reading = true)),
    )
    private val moviePage = model<MoviePageViewModel>(
        "moviePage", "getState" to MutableStateFlow(MoviePageState(null, null, reading = true, problem = null)),
    )

    val moviePlayerState = MutableStateFlow(MoviePlayerScreenState(TitleState.Idle, Progress(0, 0, canSeek = false, soundNotSupported = false), false))
    private val moviePlayer = model<MoviePlayerViewModel>("moviePlayer", "getState" to moviePlayerState)

    @Composable override fun app() = app
    @Composable override fun moviePlayer() = moviePlayer
    @Composable override fun moviePage() = moviePage
    @Composable override fun movieList() = movieList
    @Composable override fun movies() = movies
    @Composable override fun setup() = setup
    @Composable override fun loading() = loading
    @Composable override fun home() = home
    @Composable override fun liveTv() = live.also { liveTvAsked++ }
    @Composable override fun schedule() = schedule
    @Composable override fun player() = playerModel
    @Composable override fun pin() = pin
    @Composable override fun settings() = settings
}

class FakeVideoArea : VideoArea {
    @Composable override fun Show(modifier: Modifier) = Box(modifier.testTag("video"))
}

private fun liveTvState() = LiveTvState(
    scope = ScopeChoice.MyRegions, scopes = emptyList(), topics = emptyList(), list = ChannelList.Favorites(ProfileId(1)),
    layout = LiveTvState.Layout.GRID, chips = emptyList(), chip = null, moving = null, rows = emptyList(), firstRow = 0,
    events = emptyList(), unnamed = UnnamedSlots(0, false, emptyList()), windowStart = 0, now = 0,
    eveningLabel = Evening(0, false), days = emptyList(), onlyWithGuide = false, details = null, focused = null, playing = null,
    guideAge = null, typedNumber = null, message = null, status = ScreenStatus.READY, problem = null,
)

private fun playerState(state: PlayerState) = PlayerScreenState(
    player = state, nowNext = NowNext(null, null), stream = null, infoVisible = false, showHint = false, panel = PlayerScreenState.Panel.NONE,
    channels = emptyList(), scope = ScopeChoice.MyRegions, scopes = emptyList(), lists = emptyList(), list = null,
    typedNumber = null, message = null,
)

private fun settingsState() = SettingsState(
    needsPin = false, account = null, username = null, form = null, status = null, scopes = emptyList(), saved = emptyList(),
    publicGuides = true, guideHosts = emptyList(), providerPictures = true, pictureHosts = emptyList(),
    channelReference = true, providerHosts = emptyList(), debugLog = false, logPath = null, appVersion = "1", message = null,
)

/** From Home, where the app starts, over its side menu to Live TV. */
@OptIn(ExperimentalTestApi::class)
fun ComposeUiTest.toLiveTv() {
    waitForIdle()
    onAllNodes(isFocused()).onLast().performKeyInput { pressKey(Key.DirectionLeft) }
    waitForIdle()
    onNodeWithTag("menu_live_tv").performSemanticsAction(SemanticsActions.OnClick)
    waitForIdle()
}
