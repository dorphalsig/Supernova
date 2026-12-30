package app.suprnova.tv.player

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.screens.PlayerProblem
import app.suprnova.core.screens.PlayerScreenState
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ProblemButton
import app.suprnova.core.screens.problemOf
import app.suprnova.core.screens.textOf
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.OpenList
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.CheckLoginButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText

/**
 * The full screen player. The picture is drawn by the frame below this screen, so this draws only what lies over it: the progress
 * ring, the panel for sound, subtitles and quality, and without the feature PLAYER_PANELS also a problem with its buttons. It takes
 * the keys that change the channel.
 */
@Composable
fun PlayerScreen(
    model: PlayerViewModel, features: Set<Feature>, onSchedule: (TitleId, OpenList) -> Unit, onCheckLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val state = model.state.collectAsStateWithLifecycle().value
    val player = state.player
    val panels = Feature.PLAYER_PANELS in features
    val panelOpen = state.panel != PlayerScreenState.Panel.NONE
    // The account name is not part of the state, so the text of an expired account stays out.
    val problem = if (panels) null else problemOf(player, "")?.let {
        if ((player as? PlayerState.Stopped)?.cause is StopCause.AccountExpired) it.copy(text = null) else it
    }
    val hasProblem = player is PlayerState.Reconnecting || player is PlayerState.Stopped || player is PlayerState.Locked
    val screenFocus = remember { FocusRequester() }

    // Without buttons the screen itself holds the focus, so that it gets the keys.
    LaunchedEffect(hasProblem, panelOpen) { if (!hasProblem && !panelOpen) screenFocus.requestFocus() }

    Box(
        Modifier.testTag("screen:player").fillMaxSize()
            .onKeyEvent { event ->
                val code = event.key.nativeKeyCode
                // Up and Down move the focus in a problem or a panel. The channel keys always change the channel.
                val free = !hasProblem && !panelOpen
                val action: (() -> Unit)? = when {
                    code == KeyEvent.KEYCODE_CHANNEL_UP || code == KeyEvent.KEYCODE_DPAD_UP && free -> ({ model.step(true) })
                    code == KeyEvent.KEYCODE_CHANNEL_DOWN || code == KeyEvent.KEYCODE_DPAD_DOWN && free -> ({ model.step(false) })
                    code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> ({ model.digit(code - KeyEvent.KEYCODE_0) })
                    code == KeyEvent.KEYCODE_DPAD_RIGHT && free && (player is PlayerState.Loading || player is PlayerState.Playing) ->
                        ({ if (event.nativeKeyEvent.repeatCount == 0) model.showOptions() })
                    else -> null
                }
                if (action != null && event.type == KeyEventType.KeyDown) action()
                action != null
            }
            // Not around buttons: Back would only move the focus from a button to the screen.
            .focusRequester(screenFocus).focusable(!hasProblem && !panelOpen),
    ) {
        when (player) {
            is PlayerState.Loading -> ProgressRing(Modifier.align(Alignment.Center))
            // The picture stays visible behind a reconnect. A locked program must not show.
            is PlayerState.Reconnecting -> Box(Modifier.fillMaxSize().background(AppColors.Background.copy(alpha = 0.8f)))
            is PlayerState.Stopped, is PlayerState.Locked -> Box(Modifier.fillMaxSize().background(AppColors.Background))
            PlayerState.Idle, is PlayerState.Playing -> Unit
        }
        if (player is PlayerState.Playing && state.stream?.pictureNotSupported == true) {
            Text(
                stringResource(R.string.player_no_picture),
                Modifier.align(Alignment.BottomStart).padding(start = 48.dp, end = 48.dp, bottom = 48.dp).testTag("no_picture"),
                style = AppText.Body, color = AppColors.Text,
            )
        }
        if (problem != null) {
            Problem(problem, player, model, onCheckLogin.takeIf { Feature.SETTINGS in features }, onBack)
        }
        if (panels) PlayerPanels(model, onSchedule, onCheckLogin, onBack)
        // The screen draws the options itself, with and without the other panels.
        if (state.panel == PlayerScreenState.Panel.OPTIONS) ChannelOptions(model, state)
    }
}

/** The channel, the texts and the buttons of a problem, at the places of the frames 08 to 08d. */
@Composable
private fun Problem(
    problem: PlayerProblem, player: PlayerState, model: PlayerViewModel, onCheckLogin: (() -> Unit)?, onBack: () -> Unit,
) {
    val screen = when (player) {
        is PlayerState.Reconnecting -> "player_reconnecting"
        is PlayerState.Locked -> "player_locked"
        else -> "player_problem"
    }
    // Back on the remote does what "Stop trying" does. Otherwise the frame leaves the player.
    BackHandler(enabled = player is PlayerState.Reconnecting) { model.stopTrying() }
    Box(Modifier.testTag("screen:$screen").fillMaxSize()) {
        channelOf(player)?.let { Channel(it) }
        val icon = when (player) {
            is PlayerState.Locked -> AppIcons.Lock
            is PlayerState.Reconnecting -> AppIcons.Replay
            else -> null
        }
        ProblemPart(problem, icon, model::retry, model::stopTrying, onCheckLogin, onBack)
    }
}

/**
 * Icon, texts and buttons of a problem of a channel or a movie. The title of a movie can need more lines than a channel.
 * Without [onCheckLogin] there is no button for it.
 */
@Composable
internal fun ProblemPart(
    problem: PlayerProblem, icon: ImageVector?, onRetry: () -> Unit, onStopTrying: () -> Unit, onCheckLogin: (() -> Unit)?,
    onBack: () -> Unit, titleLines: Int = 2,
) {
    Column(Modifier.padding(start = 48.dp, top = 176.dp, end = 48.dp)) {
        Box(Modifier.size(40.dp)) {
            if (icon != null) Icon(icon, contentDescription = null, Modifier.size(40.dp), tint = AppColors.Text)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            textOf(problem.title), Modifier.testTag("title").width(700.dp), style = AppText.Title, color = AppColors.Text,
            maxLines = titleLines, overflow = TextOverflow.Ellipsis,
        )
        // With "Check login and address" the buttons stand where frames 18 and 18b have them, below two lines of text.
        val check = onCheckLogin != null && ProblemButton.CHECK_LOGIN in problem.buttons
        if (check || problem.text != null) {
            Spacer(Modifier.height(8.dp))
            Box(Modifier.heightIn(min = if (check) 44.dp else 24.dp)) {
                problem.text?.let {
                    Text(textOf(it), Modifier.testTag("text").width(560.dp).heightIn(min = 24.dp), style = AppText.Body, color = AppColors.SecondText)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
        Buttons(problem, onRetry, onStopTrying, onCheckLogin, onBack)
    }
}

/** The buttons of the problem. The first one has the focus. Another listing comes with the panels. */
@Composable
private fun Buttons(
    problem: PlayerProblem, onRetry: () -> Unit, onStopTrying: () -> Unit, onCheckLogin: (() -> Unit)?, onBack: () -> Unit,
) {
    val buttons = problem.buttons - ProblemButton.OTHER_LISTING
    val first = remember { FocusRequester() }
    LaunchedEffect(buttons) { first.requestFocus() }
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        for (button in buttons) {
            val modifier = if (button == buttons.first()) Modifier.focusRequester(first) else Modifier
            when (button) {
                ProblemButton.STOP_TRYING -> AppButton(
                    stringResource(R.string.player_stop_trying), onStopTrying, modifier.testTag("stop_trying"), AppIcons.Back,
                )
                ProblemButton.RETRY -> AppButton(
                    stringResource(R.string.common_retry), onRetry, modifier.testTag("retry"), AppIcons.Replay,
                )
                ProblemButton.BROWSE_CATALOG -> AppButton(
                    stringResource(R.string.common_browse_catalog), onBack, modifier.testTag("browse"),
                )
                ProblemButton.CHECK_LOGIN -> onCheckLogin?.let { CheckLoginButton(it, modifier) }
                ProblemButton.BACK -> AppButton(stringResource(R.string.common_back), onBack, modifier.testTag("back"), AppIcons.Back)
                ProblemButton.OTHER_LISTING -> Unit
            }
        }
    }
}

/** Number and name of the channel of the problem. The place left of them is for the logo. */
@Composable
private fun Channel(card: ChannelCard) {
    Row(Modifier.padding(start = 108.dp, top = 39.dp, end = 48.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        card.number?.let { Text(it.toString(), style = AppText.Row, color = AppColors.SecondText) }
        Text(card.name, style = AppText.Row, color = AppColors.SecondText, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private fun channelOf(player: PlayerState): ChannelCard? = when (player) {
    is PlayerState.Reconnecting -> player.channel.card
    is PlayerState.Locked -> player.channel.card
    is PlayerState.Stopped -> player.channel?.card
    else -> null
}

@Composable
internal fun ProgressRing(modifier: Modifier) {
    val description = stringResource(R.string.common_loading)
    val turn by rememberInfiniteTransition(label = "ring").animateFloat(
        initialValue = 0f, targetValue = 360f, animationSpec = infiniteRepeatable(tween(1_000, easing = LinearEasing)), label = "turn",
    )
    Canvas(
        modifier.testTag("progress").size(48.dp).graphicsLayer { rotationZ = turn }.semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
    ) {
        drawArc(AppColors.Accent, startAngle = -90f, sweepAngle = 270f, useCenter = false, style = Stroke(4.dp.toPx()))
    }
}
