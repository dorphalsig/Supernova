package app.suprnova.tablet.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.mandatorySystemGestures
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.PlayerProblem
import app.suprnova.core.screens.jumpIcon
import app.suprnova.core.screens.movie
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.placeText
import app.suprnova.core.screens.problemOf
import app.suprnova.core.storage.MovieCard
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import java.text.NumberFormat

/**
 * The movie player, frames T4 sideways and P3 upright. The frame of the app draws the picture below this screen, so this draws
 * only what lies over it. A tap on the picture shows or hides the controls, and the system bars show only together with them.
 * While nothing plays, the arrow shows, so that one visible touch leads back.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoviePlayerScreen(model: MoviePlayerViewModel, features: Set<Feature>, onCheckLogin: () -> Unit, onBack: () -> Unit) {
    val state = model.state.collectAsStateWithLifecycle().value
    val player = state.player
    val problem = problemOf(player, stringResource(R.string.player_expired_account))
    val isOpen = player is TitleState.Playing || player is TitleState.Paused
    // The place under the finger that drags the bar. The controls stay until it is lifted.
    var dragged by remember { mutableStateOf<Long?>(null) }
    val controls = isOpen && (state.controlsVisible || dragged != null)
    val controlsNow by rememberUpdatedState(controls)

    // Where the system takes a swipe from the edge, also while the bars are hidden.
    val edges = WindowInsets.systemBarsIgnoringVisibility.union(WindowInsets.mandatorySystemGestures)
    BackHandler { onBack() }
    HideSystemBars(hidden = isOpen && !controls)

    BoxWithConstraints(
        Modifier.testTag("screen:movie_player").fillMaxSize().pointerInput(model, isOpen) {
            if (!isOpen) return@pointerInput
            awaitEachGesture {
                // A button and the bar consume the finger, so it does not get here.
                val down = awaitFirstDown()
                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                val atEdge = down.position.y < edges.getTop(this) || down.position.y >= size.height - edges.getBottom(this)
                val isTap = (up.position - down.position).getDistance() <= viewConfiguration.touchSlop
                if (!atEdge && isTap) if (controlsNow) model.hideControls() else model.touch()
            }
        },
    ) {
        val sideways = maxWidth > maxHeight
        // The part of the screen that a tap on the picture means.
        Box(Modifier.testTag("picture").fillMaxSize())
        // The picture stays visible behind a drop.
        if (problem != null) {
            Box(Modifier.fillMaxSize().background(AppColors.Background.copy(alpha = if (player is TitleState.Reconnecting) 0.84f else 1f)))
        }
        // Upright, the texts and the bar lie above and below the picture.
        if (controls && sideways) Shades()
        if (player is TitleState.Loading || (player as? TitleState.Playing)?.waiting == true) {
            ProgressRing(Modifier.align(Alignment.Center).aboveTheMiddle())
        }
        if (problem != null) Problem(problem, player, model, onCheckLogin.takeIf { Feature.SETTINGS in features }, onBack)
        // A movie that has stopped has the button "Back".
        if (controls || (!isOpen && player !is TitleState.Stopped)) {
            BackArrow(onBack, Modifier.windowInsetsPadding(controlInsets()).padding(start = 20.dp, top = 4.dp).testTag("back"))
        }
        if (controls || player is TitleState.Loading) player.movie?.let { MovieTitle(it.card) }
        if (controls) MainButtons(player, state.progress.canSeek, model)
        // The picture is black without a track that plays, so that line stays when the controls hide.
        if (controls || (isOpen && state.progress.pictureNotSupported)) {
            PlaceAndBar(
                state.progress, controls, dragged, onDrag = { dragged = it }, onSeek = model::seekTo,
                bottom = if (sideways) 48.dp else 58.dp,
            )
        }
    }
}

/** Darkens the picture as in frame T4: more behind the title and the bar, and a little everywhere for the buttons. */
@Composable
private fun BoxScope.Shades() {
    val dark = AppColors.Background
    Box(Modifier.fillMaxSize().background(dark.copy(alpha = 0.25f)))
    Box(Modifier.fillMaxWidth().height(190.dp).background(Brush.verticalGradient(listOf(dark.copy(alpha = 0.95f), dark.copy(alpha = 0f)))))
    Box(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(320.dp)
            .background(Brush.verticalGradient(0f to dark.copy(alpha = 0f), 0.6f to dark, 1f to dark)),
    )
}

/** The title right of the arrow, and below it the year. */
@Composable
private fun MovieTitle(card: MovieCard) {
    Column(Modifier.windowInsetsPadding(controlInsets()).padding(start = 80.dp, top = 2.dp, end = 24.dp)) {
        Text(
            card.name.title, Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        card.year?.takeIf { it > 0 }?.let { year ->
            // A year has no separator between its thousands.
            val text = remember(year) { NumberFormat.getIntegerInstance().apply { isGroupingUsed = false }.format(year) }
            Text(text, Modifier.padding(top = 2.dp).testTag("year"), style = AppText.Body, color = AppColors.SecondText)
        }
    }
}

/** Jump back, pause or play, and jump forward, in the middle of the picture. A stream that cannot jump has only Pause. */
@Composable
private fun BoxScope.MainButtons(player: TitleState, canSeek: Boolean, model: MoviePlayerViewModel) {
    val isPaused = player is TitleState.Paused
    Row(
        Modifier.align(Alignment.Center).aboveTheMiddle(),
        horizontalArrangement = Arrangement.spacedBy(32.dp), verticalAlignment = Alignment.CenterVertically,
    ) {
        val seconds = Tunables.SEEK_STEP.inWholeSeconds.toInt()
        if (canSeek) {
            RoundButton(
                remember { jumpIcon(seconds.toLong(), forward = false) },
                pluralStringResource(R.plurals.movie_player_jump_back_seconds, seconds, numberText(seconds)), 56.dp, 28.dp,
                { model.jump(forward = false, held = false) }, Modifier.testTag("jump_back"),
            )
        }
        RoundButton(
            if (isPaused) AppIcons.Play else AppIcons.Pause, stringResource(if (isPaused) R.string.common_play else R.string.common_pause),
            80.dp, 40.dp, model::togglePause, Modifier.testTag("pause"), AppColors.Focus, AppColors.OnFocus,
        )
        if (canSeek) {
            RoundButton(
                remember { jumpIcon(seconds.toLong(), forward = true) },
                pluralStringResource(R.plurals.movie_player_jump_forward_seconds, seconds, numberText(seconds)), 56.dp, 28.dp,
                { model.jump(forward = true, held = false) }, Modifier.testTag("jump_forward"),
            )
        }
    }
}

@Composable
private fun RoundButton(
    icon: ImageVector, name: String, size: Dp, iconSize: Dp, onClick: () -> Unit, modifier: Modifier,
    background: Color = OverPicture, tint: Color = AppColors.Text,
) {
    IconButton(
        onClick, modifier.size(size).semantics { contentDescription = name },
        colors = IconButtonDefaults.iconButtonColors(containerColor = background, contentColor = tint), shape = CircleShape,
    ) {
        Icon(icon, contentDescription = null, Modifier.size(iconSize))
    }
}

/**
 * What the stream lacks, the bar, and below it the place and the length. Without [controls] only the line about a picture
 * that can't play shows. While a finger drags the bar, bar and place show [dragged], the place under it.
 * [bottom] is the least distance from the lower edge, which a higher navigation bar makes larger.
 */
@Composable
private fun BoxScope.PlaceAndBar(
    progress: Progress, controls: Boolean, dragged: Long?, onDrag: (Long?) -> Unit, onSeek: (Long) -> Unit, bottom: Dp,
) {
    val place = placeText(dragged ?: progress.positionMs)
    val insets = controlInsets().union(WindowInsets(bottom = bottom)).only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
    Column(Modifier.align(Alignment.BottomStart).windowInsetsPadding(insets).padding(start = 24.dp, end = 24.dp, bottom = 8.dp)) {
        if (progress.pictureNotSupported) {
            Text(
                stringResource(R.string.movie_player_no_picture), Modifier.padding(bottom = 8.dp).testTag("no_picture"),
                style = AppText.Body, color = AppColors.Text,
            )
        }
        if (!controls) return@Column
        if (progress.soundNotSupported) {
            Text(
                stringResource(R.string.movie_player_no_sound), Modifier.padding(bottom = 8.dp).testTag("no_sound"),
                style = AppText.Body, color = AppColors.Text,
            )
        }
        // Without a length there is nothing to draw a bar for.
        if (progress.durationMs > 0) {
            TimeBar(progress, dragged, place, onDrag, onSeek)
            Spacer(Modifier.height(24.dp))
        }
        Text(
            if (progress.durationMs > 0) stringResource(R.string.movie_player_place, place, placeText(progress.durationMs)) else place,
            Modifier.testTag("place"), style = AppText.Label, color = AppColors.Text,
        )
    }
}

/** How far the movie is. The finger moves it, and the jump comes once, when the finger is lifted. */
@Composable
private fun TimeBar(progress: Progress, dragged: Long?, place: String, onDrag: (Long?) -> Unit, onSeek: (Long) -> Unit) {
    val description = stringResource(R.string.movie_player_time_bar)
    val duration = progress.durationMs
    val part = ((dragged ?: progress.positionMs).toFloat() / duration).coerceIn(0f, 1f)
    val drag by rememberUpdatedState(onDrag)
    val seek by rememberUpdatedState(onSeek)
    val touch = if (!progress.canSeek) Modifier else Modifier
        .semantics {
            setProgress { target ->
                seek((target.coerceIn(0f, 1f) * duration).toLong())
                true
            }
        }
        .pointerInput(duration) {
            fun placeAt(x: Float) = ((x / size.width).coerceIn(0f, 1f).toDouble() * duration).toLong()
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                var target = placeAt(down.position.x)
                try {
                    drag(target)
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                        // The system has taken the finger, for example for its Back gesture.
                        if (change.isConsumed) break
                        target = placeAt(change.position.x)
                        val lifted = change.changedToUp()
                        change.consume()
                        if (lifted) {
                            seek(target)
                            break
                        }
                        drag(target)
                    }
                } finally {
                    drag(null)
                }
            }
        }
    Canvas(
        Modifier.testTag("time_bar").fillMaxWidth().height(48.dp).semantics {
            contentDescription = description
            stateDescription = place
            progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
        }.then(touch),
    ) {
        val x = size.width * part
        val gap = 6.dp.toPx()
        val height = 16.dp.toPx()
        val top = (size.height - height) / 2
        val round = CornerRadius(height / 2)
        // Round only at the ends of the bar, straight beside the handle.
        clipRect(right = (x - gap).coerceAtLeast(0f)) { drawRoundRect(AppColors.Accent, Offset(0f, top), Size(size.width, height), round) }
        clipRect(left = (x + gap).coerceAtMost(size.width)) {
            drawRoundRect(AppColors.Text.copy(alpha = 0.3f), Offset(0f, top), Size(size.width, height), round)
        }
        val handle = Size(4.dp.toPx(), 44.dp.toPx())
        drawRoundRect(AppColors.Text, Offset(x - handle.width / 2, (size.height - handle.height) / 2), handle, CornerRadius(handle.width / 2))
    }
}

/** A drop or the reason why the movie stopped, as the player of channels shows them. */
@Composable
private fun Problem(
    problem: PlayerProblem, player: TitleState, model: MoviePlayerViewModel, onCheckLogin: (() -> Unit)?, onBack: () -> Unit,
) {
    val drop = player is TitleState.Reconnecting
    Box(
        Modifier.testTag(if (drop) "screen:movie_player_reconnecting" else "screen:movie_player_problem").fillMaxSize()
            .windowInsetsPadding(controlInsets()),
    ) {
        player.movie?.let {
            Text(
                it.card.name.title, Modifier.padding(start = if (drop) 80.dp else 24.dp, top = 18.dp, end = 24.dp),
                style = AppText.Row, color = AppColors.Text,
            )
        }
        ProblemPart(
            problem, if (drop) AppIcons.Replay else iconOf((player as? TitleState.Stopped)?.cause),
            if (drop) AppColors.Text else AppColors.Error, isDrop = drop, model::retry, model::stopTrying, onCheckLogin, onBack,
            Modifier.align(Alignment.BottomStart),
        )
    }
}
