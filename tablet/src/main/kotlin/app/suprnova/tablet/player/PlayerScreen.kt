package app.suprnova.tablet.player

import androidx.activity.compose.LocalActivity
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.verticalDrag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.Quality
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StopCause
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.screens.PlayerProblem
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.ProblemButton
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.problemOf
import app.suprnova.core.screens.textOf
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.OpenList
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.CheckLoginButton
import kotlin.math.abs

/**
 * The full screen player. The picture is drawn by the frame below this screen, so this draws only what lies over it: the
 * progress ring, the controls, the hint, and without the feature PLAYER_PANELS also a problem with its buttons. A tap shows or
 * hides the controls, a swipe up or down changes the channel. The system bars show only together with the controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    model: PlayerViewModel, features: Set<Feature>, onSchedule: (TitleId, OpenList) -> Unit, onCheckLogin: () -> Unit,
    onBack: () -> Unit,
) {
    val panels = Feature.PLAYER_PANELS in features
    val state = model.state.collectAsStateWithLifecycle().value
    val player = state.player
    // The state does not hold the name of the account, so the text of an expired account says "Your account".
    val account = stringResource(R.string.player_expired_account)
    val problem = if (panels) null else problemOf(player, account)
    // While a channel plays, the model decides. In every other state they show, so that there is a way out.
    val controls = player !is PlayerState.Playing || state.infoVisible
    // The screens of a problem have their own, of which the controls add only the arrow.
    val problemScreen = player is PlayerState.Reconnecting || player is PlayerState.Stopped || player is PlayerState.Locked

    // Where the system takes a swipe from the edge, also while the bars are hidden.
    val edges = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.mandatorySystemGestures)
    HideSystemBars(hidden = !controls)

    Box(
        Modifier.testTag("screen:player").fillMaxSize().pointerInput(model) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // A swipe from an edge only shows the system bars. Android hands it to the app too.
                if (down.position.y < edges.getTop(this) || down.position.y >= size.height - edges.getBottom(this)) {
                    return@awaitEachGesture
                }
                var dragged = 0f
                val start = awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
                    change.consume()
                    dragged = overSlop
                }
                if (start == null) {
                    // A tap on the picture. A button consumes the finger, and a swipe to the side ends far from its start.
                    val up = currentEvent.changes.firstOrNull { it.id == down.id }
                    val isTap = !down.isConsumed && up != null && up.changedToUp() &&
                        (up.position - down.position).getDistance() <= viewConfiguration.touchSlop
                    if (isTap) model.touch()
                    return@awaitEachGesture
                }
                val lifted = verticalDrag(start.id) {
                    dragged += it.positionChange().y
                    it.consume()
                }
                // Up leads to the next channel, as the key Up does on the TV.
                if (lifted && abs(dragged) >= viewConfiguration.minimumTouchTargetSize.height.toPx()) model.step(dragged < 0)
            }
        },
    ) {
        // The part of the screen that a tap on the picture means.
        Box(Modifier.testTag("picture").fillMaxSize())
        when (player) {
            is PlayerState.Loading -> ProgressRing(Modifier.align(Alignment.Center).aboveTheMiddle())
            // The picture stays visible behind a reconnect. A locked program must not show.
            is PlayerState.Reconnecting -> Box(Modifier.fillMaxSize().background(AppColors.Background.copy(alpha = 0.84f)))
            is PlayerState.Stopped, is PlayerState.Locked -> Box(Modifier.fillMaxSize().background(AppColors.Background))
            PlayerState.Idle, is PlayerState.Playing -> Unit
        }
        // Over the picture and over the ring, not over a problem.
        if (state.showHint && (player is PlayerState.Loading || player is PlayerState.Playing)) {
            PlayerHint(Modifier.align(Alignment.BottomCenter))
        }
        if (player is PlayerState.Playing && state.stream?.pictureNotSupported == true) {
            // Above the place of the hint.
            Text(
                stringResource(R.string.player_no_picture),
                Modifier.align(Alignment.BottomStart).windowInsetsPadding(controlInsets())
                    .padding(start = 24.dp, end = 24.dp, bottom = 128.dp).testTag("no_picture"),
                style = AppText.Body, color = AppColors.Text,
            )
        }
        if (problem != null) {
            Problem(problem, player, model, onCheckLogin.takeIf { Feature.SETTINGS in features }, onBack)
        }
        if (controls && !problemScreen) PlayerControls(channelOf(player), onBack, model::step)
        if (panels) PlayerPanels(model, onSchedule, onCheckLogin, onBack)
    }
}

/**
 * While [hidden], hides the status bar and the navigation bar as long as the app is visible. A swipe from an edge brings
 * them back for a moment. They show again when the caller leaves.
 */
@Composable
internal fun HideSystemBars(hidden: Boolean) {
    val window = LocalActivity.current?.window ?: return
    LifecycleStartEffect(window, hidden) {
        val bars = WindowCompat.getInsetsController(window, window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (hidden) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
        onStopOrDispose { bars.show(WindowInsetsCompat.Type.systemBars()) }
    }
}

/** The channel, the texts and the buttons of a problem, at the places of the frames T16 to T17b. */
@Composable
private fun Problem(
    problem: PlayerProblem, player: PlayerState, model: PlayerViewModel, onCheckLogin: (() -> Unit)?, onBack: () -> Unit,
) {
    val screen = when (player) {
        is PlayerState.Reconnecting -> "player_reconnecting"
        is PlayerState.Locked -> "player_locked"
        else -> "player_problem"
    }
    Box(Modifier.testTag("screen:$screen").fillMaxSize().windowInsetsPadding(controlInsets())) {
        BackArrow(onBack, Modifier.padding(start = 20.dp, top = 4.dp).testTag("arrow"))
        channelOf(player)?.let { Channel(it) }
        val (icon, tint) = when (player) {
            is PlayerState.Reconnecting -> AppIcons.Replay to AppColors.Text
            is PlayerState.Locked -> AppIcons.Lock to AppColors.Text
            else -> iconOf((player as? PlayerState.Stopped)?.cause) to AppColors.Error
        }
        ProblemPart(
            problem, icon, tint, isDrop = player is PlayerState.Reconnecting, model::retry, model::stopTrying, onCheckLogin, onBack,
            Modifier.align(Alignment.BottomStart),
        ) { (player as? PlayerState.Stopped)?.otherListing?.let { OtherListingButton(it.quality, model::otherListing) } }
    }
}

/**
 * Icon, texts and buttons of a problem of a channel or a movie. Without [onCheckLogin] there is no button for it.
 * [otherListing] draws the button for another listing, which a movie does not have.
 */
@Composable
internal fun ProblemPart(
    problem: PlayerProblem, icon: ImageVector, tint: Color, isDrop: Boolean, onRetry: () -> Unit, onStopTrying: () -> Unit,
    onCheckLogin: (() -> Unit)?, onBack: () -> Unit, modifier: Modifier, otherListing: @Composable () -> Unit = {},
) {
    Column(modifier.padding(start = 24.dp, end = 24.dp, bottom = 48.dp)) {
        Icon(icon, contentDescription = null, Modifier.size(40.dp), tint = tint)
        Spacer(Modifier.height(16.dp))
        Text(textOf(problem.title), Modifier.testTag("title").widthIn(max = 700.dp), style = AppText.Title, color = AppColors.Text)
        problem.text?.let {
            Spacer(Modifier.height(8.dp))
            Text(
                textOf(it), Modifier.testTag("text").widthIn(max = 560.dp).fillMaxWidth().heightIn(min = 48.dp),
                style = AppText.Body, color = AppColors.SecondText,
            )
        }
        if (isDrop) {
            ActivityBar()
            Spacer(Modifier.height(34.dp))
        } else {
            Spacer(Modifier.height(38.dp))
        }
        Buttons(problem, onRetry, onStopTrying, onCheckLogin, onBack, otherListing)
    }
}

/** The icon for why a channel or a movie stopped. */
internal fun iconOf(cause: StopCause?): ImageVector = when (cause) {
    is StopCause.AllConnectionsInUse -> AppIcons.Connections
    is StopCause.AccountExpired -> AppIcons.Clock
    StopCause.ChannelNotResponding, StopCause.UserStopped, StopCause.ProviderUnreachable, StopCause.NoNetwork -> AppIcons.Offline
    // No frame shows these causes.
    else -> AppIcons.Warning
}

@Composable
private fun OtherListingButton(quality: Quality, onClick: () -> Unit) {
    val name = when (quality) {
        Quality.NONE -> null
        Quality.SD -> R.string.common_quality_sd
        Quality.HD -> R.string.common_quality_hd
        Quality.FHD -> R.string.common_quality_fhd
        Quality.UHD_4K -> R.string.common_quality_4k
        Quality.UHD_8K -> R.string.common_quality_8k
    }
    AppButton(
        if (name == null) stringResource(R.string.player_try_other) else stringResource(R.string.player_try_quality, stringResource(name)),
        onClick, Modifier.testTag("other_listing"), AppIcons.OtherListing,
    )
}

/** The buttons of the problem. Retry is the white one. */
@Composable
private fun Buttons(
    problem: PlayerProblem, onRetry: () -> Unit, onStopTrying: () -> Unit, onCheckLogin: (() -> Unit)?, onBack: () -> Unit,
    otherListing: @Composable () -> Unit,
) {
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (button in problem.buttons) {
            when (button) {
                ProblemButton.STOP_TRYING -> AppButton(
                    stringResource(R.string.player_stop_trying), onStopTrying, Modifier.testTag("stop_trying"), AppIcons.Back,
                )
                ProblemButton.RETRY -> AppButton(
                    stringResource(R.string.common_retry), onRetry, Modifier.testTag("retry"), AppIcons.Retry, primary = true,
                )
                ProblemButton.OTHER_LISTING -> otherListing()
                ProblemButton.BROWSE_CATALOG -> AppButton(
                    stringResource(R.string.common_browse_catalog), onBack, Modifier.testTag("browse"), AppIcons.Browse,
                )
                ProblemButton.CHECK_LOGIN -> onCheckLogin?.let { CheckLoginButton(it) }
                ProblemButton.BACK -> AppButton(stringResource(R.string.common_back), onBack, Modifier.testTag("back"), AppIcons.Back)
            }
        }
    }
}

/** Logo, number and name of the channel of the problem, right of the arrow. */
@Composable
private fun Channel(card: ChannelCard) {
    Row(Modifier.padding(start = 80.dp, top = 10.dp, end = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        LocalChannelLogo.current.Show(card.logo, Modifier.size(48.dp, 36.dp))
        card.number?.let { Text(numberText(it), Modifier.padding(start = 12.dp), style = AppText.Row, color = AppColors.Text) }
        Text(card.name, Modifier.padding(start = 8.dp), style = AppText.Row, color = AppColors.Text)
    }
}

private fun channelOf(player: PlayerState): ChannelCard? = when (player) {
    is PlayerState.Loading -> player.channel.card
    is PlayerState.Playing -> player.channel.card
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

/** The moving bar of frame T16 below the text of a reconnect. */
@Composable
private fun ActivityBar() {
    val description = stringResource(R.string.common_loading)
    val place by rememberInfiniteTransition(label = "bar").animateFloat(
        initialValue = 0f, targetValue = 1f, animationSpec = infiniteRepeatable(tween(1_500, easing = LinearEasing)), label = "place",
    )
    Canvas(
        Modifier.size(280.dp, 4.dp).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
    ) {
        val round = CornerRadius(2.dp.toPx())
        val part = 96.dp.toPx()
        drawRoundRect(Color.White.copy(alpha = 0.3f), cornerRadius = round)
        drawRoundRect(AppColors.Text, Offset(place * (size.width - part), 0f), Size(part, size.height), round)
    }
}
