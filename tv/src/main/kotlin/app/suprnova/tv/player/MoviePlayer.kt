package app.suprnova.tv.player

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.IconButton
import androidx.tv.material3.IconButtonDefaults
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.TitleState
import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.OptionsPart
import app.suprnova.core.screens.OptionsSection
import app.suprnova.core.screens.movieOptions
import app.suprnova.core.screens.optionsTitle
import app.suprnova.core.screens.PlayerProblem
import app.suprnova.core.screens.jumpIcon
import app.suprnova.core.screens.movie
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.placeText
import app.suprnova.core.screens.problemOf
import app.suprnova.core.storage.MovieCard
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import java.text.NumberFormat

/** The parts of the controls that can have the focus. */
private enum class Control { BAR, JUMP_BACK, PAUSE, JUMP_FORWARD, AUDIO, SUBTITLES }

/**
 * The movie player, frame 12. The frame of the app draws the picture below this screen, so this draws only what lies over it:
 * the title and a ring while the movie loads, the controls, and a drop or a problem with its buttons.
 */
@Composable
fun MoviePlayerScreen(model: MoviePlayerViewModel, features: Set<Feature>, onCheckLogin: () -> Unit, onBack: () -> Unit) {
    val state = model.state.collectAsStateWithLifecycle().value
    val player = state.player
    val problem = problemOf(player, stringResource(R.string.player_expired_account))
    val isOpen = player is TitleState.Playing || player is TitleState.Paused
    val controls = isOpen && state.controlsVisible
    val canSeek = state.progress.canSeek

    val screenFocus = remember { FocusRequester() }
    val focus = remember { Control.entries.associateWith { FocusRequester() } }
    val keys = remember(model) { Keys(model) }
    keys.isOpen = isOpen
    keys.controlsVisible = controls
    // Each button for sound or subtitles shows only if the movie has such a section.
    val sections = movieOptions(state.tracks)
    var asked by remember { mutableStateOf(OptionsPart.AUDIO) }

    // Without buttons the screen itself holds the focus, so that it gets the keys. A problem gives it to its first button.
    // It runs again when the panel closes, so that the button which opened it has the focus.
    LaunchedEffect(controls, canSeek, problem != null, state.optionsOpen) {
        if (controls) {
            if (state.optionsOpen) return@LaunchedEffect
            val isThere = when (keys.focus) {
                Control.AUDIO -> sections.any { it.part == OptionsPart.AUDIO }
                Control.SUBTITLES -> sections.any { it.part == OptionsPart.SUBTITLES }
                else -> canSeek
            }
            focus.getValue(if (isThere) keys.focus else Control.PAUSE).requestFocus()
        } else {
            keys.focus = Control.PAUSE
            if (problem == null) screenFocus.requestFocus()
        }
    }
    BackHandler { onBack() }

    Box(
        Modifier.testTag("screen:movie_player").fillMaxSize()
            .onPreviewKeyEvent { keys.onKey(it.nativeKeyEvent) }
            .focusRequester(screenFocus).focusable(!controls && problem == null),
    ) {
        if (controls) {
            Shades()
            Controls(
                state.progress, player is TitleState.Paused, sections, model, focus, onFocus = { keys.focus = it },
                onOptions = { part ->
                    asked = part
                    model.showOptions()
                },
            )
        }
        // The picture is black, so the line stays when the controls hide.
        if (isOpen && state.progress.pictureNotSupported) {
            Text(
                stringResource(R.string.movie_player_no_picture),
                Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 160.dp).testTag("no_picture"),
                style = AppText.Body, color = AppColors.Text,
            )
        }
        if (controls || player is TitleState.Loading) player.movie?.let { MovieTitle(it.card) }
        if (player is TitleState.Loading || (player as? TitleState.Playing)?.waiting == true) {
            ProgressRing(Modifier.align(Alignment.Center))
        }
        if (problem != null) Problem(problem, player, model, onCheckLogin.takeIf { Feature.SETTINGS in features }, onBack)
        // The keys for pause and jumps work beside the panel too.
        if (isOpen && state.optionsOpen) {
            MovieOptions(model, sections, asked, Modifier.onPreviewKeyEvent { it.nativeKeyEvent.keyCode in MEDIA_KEYS && keys.onKey(it.nativeKeyEvent) })
        }
    }
}

private val MEDIA_KEYS = setOf(
    KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_REWIND,
    KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
)

/**
 * The keys of the remote, by the table "Movie player" in the build spec.
 *
 * A key that was pressed for the player stays with it until it is lifted, although the controls show in between and take the
 * focus. So a held key goes on jumping, and lifting OK does not press Pause.
 */
private class Keys(private val model: MoviePlayerViewModel) {
    /** The movie plays or is paused. Otherwise no key belongs to the player. */
    var isOpen = false
    var controlsVisible = false

    /** The control that has the focus, or gets it when the controls show. */
    var focus by mutableStateOf(Control.PAUSE)

    private var held: Int? = null

    /** True if the key was for the player and not for the focus or a button. */
    fun onKey(event: KeyEvent): Boolean {
        val code = event.keyCode
        val isHeld = code == held
        if (event.action == KeyEvent.ACTION_UP) {
            if (isHeld) held = null
            return isHeld
        }
        val repeated = event.repeatCount > 0
        if (isHeld && repeated) {
            directionOf(code)?.let { if (isOpen) model.jump(it, held = true) }
            return true
        }
        if (!isOpen) return false
        val used = pressed(code, repeated)
        if (used) held = code
        return used
    }

    private fun pressed(code: Int, repeated: Boolean): Boolean {
        val direction = directionOf(code)
        when {
            code in PAUSE_KEYS || (code in OK_KEYS && !controlsVisible) -> {
                // A key that was held before the movie played is no press.
                if (!repeated) model.togglePause()
            }
            direction != null && (code !in ARROWS || !controlsVisible || focus == Control.BAR) -> {
                if (!controlsVisible) focus = if (direction) Control.JUMP_FORWARD else Control.JUMP_BACK
                model.jump(direction, repeated)
            }
            code in ARROWS -> {
                model.touch()
                // With the controls, the arrow also moves the focus.
                return !controlsVisible
            }
            else -> return false
        }
        return true
    }

    /** True: forward. Null: no key for a jump. */
    private fun directionOf(code: Int): Boolean? = when (code) {
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> false
        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> true
        else -> null
    }

    private companion object {
        val OK_KEYS = setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)
        val PAUSE_KEYS = setOf(KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
        val ARROWS =
            setOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN)
    }
}

/** Darkens the picture behind the title and the controls. */
@Composable
private fun BoxScope.Shades() {
    val dark = AppColors.Background
    Box(Modifier.fillMaxWidth().height(130.dp).background(Brush.verticalGradient(listOf(dark, Color.Transparent))))
    Box(
        Modifier.align(Alignment.BottomStart).fillMaxWidth().height(270.dp)
            .background(Brush.verticalGradient(0f to Color.Transparent, 0.5f to dark.copy(alpha = 0.95f), 1f to dark)),
    )
}

/** The title, and below it the year. */
@Composable
private fun MovieTitle(card: MovieCard) {
    Column(Modifier.padding(start = 48.dp, top = 28.dp, end = 48.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            card.name.title, Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        card.year?.takeIf { it > 0 }?.let { year ->
            // A year has no separator between its thousands.
            val text = remember(year) { NumberFormat.getIntegerInstance().apply { isGroupingUsed = false }.format(year) }
            Text(text, Modifier.testTag("year"), style = AppText.Body, color = AppColors.SecondText)
        }
    }
}

/** The bar with place and length, and below it the buttons. A stream that cannot jump has only Pause. */
@Composable
private fun BoxScope.Controls(
    progress: Progress, isPaused: Boolean, sections: List<OptionsSection>, model: MoviePlayerViewModel, focus: Map<Control, FocusRequester>,
    onFocus: (Control) -> Unit, onOptions: (OptionsPart) -> Unit,
) {
    fun part(control: Control) =
        Modifier.focusRequester(focus.getValue(control)).onFocusChanged { if (it.isFocused) onFocus(control) }

    val toBar = if (progress.canSeek && progress.durationMs > 0) focus.getValue(Control.BAR) else FocusRequester.Default
    if (progress.soundNotSupported) {
        Text(
            stringResource(R.string.movie_player_no_sound),
            Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 160.dp).testTag("no_sound"),
            style = AppText.Body, color = AppColors.Text,
        )
    }
    Text(
        placeText(progress.positionMs), Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 128.dp).testTag("place"),
        style = AppText.Label, color = AppColors.Text,
    )
    // Without a length there is nothing to draw a bar for.
    if (progress.durationMs > 0) {
        TimeBar(
            progress,
            Modifier.align(Alignment.BottomStart).padding(start = 100.dp, end = 108.dp, bottom = 136.dp)
                .testTag("time_bar").then(part(Control.BAR)).focusProperties { down = focus.getValue(Control.PAUSE) },
        )
        Text(
            placeText(progress.durationMs), Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 128.dp).testTag("length").width(60.dp),
            style = AppText.Label, color = AppColors.Text, textAlign = TextAlign.End,
        )
    }
    Row(
        Modifier.align(Alignment.BottomStart).padding(start = 48.dp, bottom = 68.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val up = Modifier.focusProperties { up = toBar }
        val seconds = Tunables.SEEK_STEP.inWholeSeconds.toInt()
        if (progress.canSeek) {
            ControlButton(
                remember { jumpIcon(seconds.toLong(), forward = false) }, stringResource(R.string.movie_player_jump_back),
                { model.jump(forward = false, held = false) }, Modifier.testTag("jump_back").then(part(Control.JUMP_BACK)).then(up),
                pluralStringResource(R.plurals.movie_player_jump_back_seconds, seconds, numberText(seconds)),
            )
        }
        ControlButton(
            if (isPaused) AppIcons.Play else AppIcons.Pause,
            stringResource(if (isPaused) R.string.common_play else R.string.common_pause), model::togglePause,
            Modifier.testTag("pause").then(part(Control.PAUSE)).then(up),
        )
        if (progress.canSeek) {
            ControlButton(
                remember { jumpIcon(seconds.toLong(), forward = true) }, stringResource(R.string.movie_player_jump_forward),
                { model.jump(forward = true, held = false) }, Modifier.testTag("jump_forward").then(part(Control.JUMP_FORWARD)).then(up),
                pluralStringResource(R.plurals.movie_player_jump_forward_seconds, seconds, numberText(seconds)),
            )
        }
    }
    Row(
        Modifier.align(Alignment.BottomEnd).padding(end = 48.dp, bottom = 68.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (section in sections) {
            val isAudio = section.part == OptionsPart.AUDIO
            val control = if (isAudio) Control.AUDIO else Control.SUBTITLES
            ControlButton(
                if (isAudio) AppIcons.Audio else AppIcons.Subtitles, optionsTitle(section.part),
                {
                    onFocus(control)
                    onOptions(section.part)
                },
                (if (isAudio) Modifier.testTag("audio") else Modifier.testTag("subtitles")).then(part(control)).focusProperties { up = toBar },
            )
        }
    }
}

/** How far the movie is. It can have the focus if the stream can jump. */
@Composable
private fun TimeBar(progress: Progress, modifier: Modifier) {
    var focused by remember { mutableStateOf(false) }
    val description = stringResource(R.string.movie_player_time_bar)
    val part = (progress.positionMs.toFloat() / progress.durationMs).coerceIn(0f, 1f)
    Box(
        modifier.fillMaxWidth().height(4.dp)
            .onFocusChanged { focused = it.isFocused }
            .semantics {
                contentDescription = description
                progressBarRangeInfo = ProgressBarRangeInfo(part, 0f..1f)
            }
            .drawBehind {
                val round = CornerRadius(size.height / 2)
                val end = size.width * part
                drawRoundRect(AppColors.Text.copy(alpha = 0.3f), cornerRadius = round)
                drawRoundRect(if (focused) AppColors.Focus else AppColors.Accent, size = Size(end, size.height), cornerRadius = round)
                drawCircle(if (focused) AppColors.Focus else AppColors.Text, (if (focused) 10.dp else 7.dp).toPx(), Offset(end, size.height / 2))
            }
            .focusable(progress.canSeek),
    )
}

/** A round button. With the focus its name shows below it. A screen reader says [description]. */
@Composable
private fun ControlButton(icon: ImageVector, name: String, onClick: () -> Unit, modifier: Modifier, description: String = name) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.size(40.dp)) {
        IconButton(
            onClick, modifier.size(40.dp).onFocusChanged { focused = it.isFocused },
            scale = IconButtonDefaults.scale(focusedScale = 1.1f),
            colors = IconButtonDefaults.colors(
                containerColor = AppColors.High.copy(alpha = 0.8f), contentColor = AppColors.Text,
                focusedContainerColor = AppColors.Focus, focusedContentColor = AppColors.OnFocus,
            ),
        ) {
            Icon(icon, contentDescription = description, Modifier.size(20.dp))
        }
        if (focused) {
            Text(
                name,
                // The button says its name to the screen reader already.
                Modifier.align(Alignment.TopCenter).offset(y = 50.dp).wrapContentSize(Alignment.TopCenter, unbounded = true).clearAndSetSemantics {},
                style = AppText.Label, color = AppColors.Text, maxLines = 1,
            )
        }
    }
}

/** A drop, as frame 08, or the reason why the movie stopped. */
@Composable
private fun Problem(
    problem: PlayerProblem, player: TitleState, model: MoviePlayerViewModel, onCheckLogin: (() -> Unit)?, onBack: () -> Unit,
) {
    val drop = player is TitleState.Reconnecting
    Box(
        Modifier.testTag(if (drop) "screen:movie_player_reconnecting" else "screen:movie_player_problem").fillMaxSize()
            // The picture stays visible behind a drop.
            .background(AppColors.Background.copy(alpha = if (drop) 0.8f else 1f)),
    ) {
        player.movie?.let {
            Text(
                it.card.name.title, Modifier.padding(start = 48.dp, top = 39.dp, end = 48.dp), style = AppText.Row,
                color = AppColors.SecondText, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        ProblemPart(problem, if (drop) AppIcons.Replay else null, model::retry, model::stopTrying, onCheckLogin, onBack, titleLines = 4)
    }
}
