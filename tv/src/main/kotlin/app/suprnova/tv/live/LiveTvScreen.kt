package app.suprnova.tv.live

import app.suprnova.tv.frame.CheckLoginButton
import app.suprnova.core.screens.problemText
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.OpenList
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.ShortMessage
import app.suprnova.tv.frame.onKey

private val DIGITS = listOf(
    listOf(Key.Zero, Key.NumPad0), listOf(Key.One, Key.NumPad1), listOf(Key.Two, Key.NumPad2), listOf(Key.Three, Key.NumPad3),
    listOf(Key.Four, Key.NumPad4), listOf(Key.Five, Key.NumPad5), listOf(Key.Six, Key.NumPad6), listOf(Key.Seven, Key.NumPad7),
    listOf(Key.Eight, Key.NumPad8), listOf(Key.Nine, Key.NumPad9),
)

/** The clock of frame 02r. */
private val Clock: ImageVector by lazy {
    ImageVector.Builder("clock", defaultWidth = 40.dp, defaultHeight = 40.dp, viewportWidth = 40f, viewportHeight = 40f)
        .addPath(
            addPathNodes(
                "M21.375 19.5V12.375C21.375 11.65 20.85 11.125 20.125 11.125S18.875 11.65 18.875 12.375V20C18.875 20.35 18.95 20.55 19.21 20.875" +
                    "L25.21 27.08C25.7 27.6 26.6 27.57 27.08 27.08S27.55 25.72 27.08 25.25ZM20 36.67C10.8 36.67 3.33 29.2 3.33 20" +
                    "S10.8 3.33 20 3.33S36.67 10.8 36.67 20S29.2 36.67 20 36.67Z",
            ),
            fill = SolidColor(Color.White),
        )
        .build()
}

/**
 * Live TV on the TV. The channel list fills the screen until the topics open beside it, and the regions open over both. Until the
 * grid is there (S27), every list is drawn as the plain list of frame 02g. Without channels it shows the layout of frame 02r.
 */
@Composable
fun LiveTvScreen(
    model: LiveTvViewModel,
    features: Set<Feature>,
    onFullScreen: () -> Unit,
    onSchedule: (TitleId, OpenList) -> Unit,
    onLoading: () -> Unit,
    onCheckLogin: () -> Unit,
    onMenu: () -> Unit,
    onEditRegions: () -> Unit,
    onLeaveApp: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    Box(
        // The player opens through `playerOpens`, which the frame follows. So OK and the number keys only tell the model.
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val digit = DIGITS.indexOfFirst { event.key in it }
            if (digit < 0) return@onPreviewKeyEvent false
            if (event.type == KeyEventType.KeyDown) model.digit(digit)
            true
        },
    ) {
        when (state.status) {
            ScreenStatus.READY -> Channels(state, model, onMenu, onEditRegions.takeIf { Feature.SAVED_REGIONS in features }, onLeaveApp)
            ScreenStatus.STILL_LOADING_CATALOG, ScreenStatus.EMPTY ->
                NoChannels(state, onLoading, onCheckLogin.takeIf { Feature.SETTINGS in features }, onMenu, onLeaveApp)
            // The first page is on its way.
            ScreenStatus.LOADING -> Unit
        }
        ShortMessage(state.message)
    }
}

/** The list that was chosen, and the one that was open then. */
private class Choice(val list: ChannelList, val before: ChannelList)

/** The channel list, the topics and the regions, and the way between them. */
@Composable
private fun Channels(state: LiveTvState, model: LiveTvViewModel, onMenu: () -> Unit, onEditRegions: (() -> Unit)?, onLeaveApp: () -> Unit) {
    var topicsOpen by remember { mutableStateOf(false) }
    var regionsOpen by remember { mutableStateOf(false) }
    // The topics stay until the rows of the chosen list are there, so the focus never lands on a row of the old list. If the
    // region changes at the same time, the model opens the topic there, so any new list counts.
    var chosen by remember { mutableStateOf<Choice?>(null) }
    LaunchedEffect(chosen, state.list) {
        val choice = chosen ?: return@LaunchedEffect
        if (state.list != choice.list && state.list == choice.before) return@LaunchedEffect
        topicsOpen = false
        chosen = null
    }
    // A list without a row cannot take the focus.
    val showsTopics = topicsOpen || state.rows.isEmpty()

    PlainList(state, model, besideTopics = showsTopics, onTopics = { topicsOpen = true })
    if (!showsTopics) return
    BackHandler { onLeaveApp() }
    Topics(
        state, regionsOpen,
        onOpen = {
            model.open(it)
            chosen = Choice(it, before = state.list)
        },
        onRegions = {
            chosen = null
            regionsOpen = true
        },
        onMenu,
    )
    if (regionsOpen) {
        Regions(
            state,
            onChoose = {
                model.chooseScope(it)
                regionsOpen = false
            },
            onEditRegions,
            onClose = { regionsOpen = false },
        )
    }
}

/**
 * Frame 02r. A provider without channels has no progress to show (item 214). While the catalog loads, a problem of the
 * login or the address is named, with the button to the form if [onCheckLogin] is there.
 */
@Composable
private fun NoChannels(
    state: LiveTvState, onLoading: () -> Unit, onCheckLogin: (() -> Unit)?, onMenu: () -> Unit, onLeaveApp: () -> Unit,
) {
    val loading = state.status == ScreenStatus.STILL_LOADING_CATALOG
    val problem = state.problem.takeIf { loading }
    val focus = remember { FocusRequester() }
    // Without the button the screen itself takes the focus, because keys go only to the focus.
    val ownFocus = if (loading) Modifier else Modifier.focusRequester(focus).focusable().onKey(Key.DirectionLeft, onMenu)
    LaunchedEffect(loading) { focus.requestFocus() }
    BackHandler { onLeaveApp() }
    Box(Modifier.fillMaxSize().testTag("screen:live_empty").then(ownFocus)) {
        Icon(Clock, contentDescription = null, Modifier.offset(48.dp, 176.dp).size(40.dp), tint = AppColors.Text)
        Text(
            stringResource(
                when {
                    !loading -> R.string.live_no_channels
                    problem != null -> problemText(problem)
                    else -> R.string.live_still_loading
                },
            ),
            Modifier.offset(48.dp, 232.dp).testTag("title").width(700.dp),
            color = AppColors.Text, style = AppText.Title,
        )
        if (loading) {
            Row(Modifier.offset(48.dp, 290.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // Left from the first button opens the menu, from the second one it leads to the first.
                AppButton(
                    stringResource(R.string.live_show_progress), onLoading,
                    Modifier.testTag("show_progress").focusRequester(focus).onKey(Key.DirectionLeft, onMenu),
                    icon = AppIcons.Download,
                )
                if (problem != null && onCheckLogin != null) CheckLoginButton(onCheckLogin)
            }
        }
    }
}
