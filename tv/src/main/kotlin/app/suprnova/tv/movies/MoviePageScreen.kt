package app.suprnova.tv.movies

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.LocalBackdrop
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.MoviePageState
import app.suprnova.core.screens.MoviePageViewModel
import app.suprnova.core.screens.movieBackdrop
import app.suprnova.core.screens.movieFacts
import app.suprnova.core.screens.moviePoster
import app.suprnova.core.screens.textOf
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.Place
import app.suprnova.core.screens.lengthLeft
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import kotlinx.coroutines.launch

private val PLOT_WIDTH = 500.dp
private val TEXT_WIDTH = 600.dp
private const val PLOT_LINES = 3

/**
 * The page of a movie on the TV, frame 04. The button Play has the first focus. A plot of more than three lines can take
 * the focus too, and OK shows all of it. [onPlayer] opens the movie player after `play`.
 */
@Composable
fun MoviePageScreen(model: MoviePageViewModel, onPlayer: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { onBack() }
    Box(Modifier.testTag("screen:movie_page").fillMaxSize()) {
        val card = state.card
        if (card != null) {
            Page(card, state, onPlay = { model.play(); onPlayer() }, onFromStart = { model.playFromStart(); onPlayer() })
        } else if (!state.reading) {
            Text(
                stringResource(R.string.movie_page_gone), Modifier.align(Alignment.Center).testTag("message"),
                color = AppColors.SecondText, style = AppText.Body,
            )
        }
    }
}

@Composable
private fun Page(card: MovieCard, state: MoviePageState, onPlay: () -> Unit, onFromStart: () -> Unit) {
    val details = state.details
    val scroll = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        LocalBackdrop.current.Show(movieBackdrop(card, details), Modifier.fillMaxSize())
        Shade()
        // The picture is 2 to 3. Its place in frame 04 is higher and keeps room below it.
        Box(Modifier.align(Alignment.TopEnd).padding(top = 40.dp, end = 49.5.dp).testTag("poster").size(158.5.dp, 274.dp)) {
            LocalPoster.current.Show(
                moviePoster(card, details), Modifier.size(158.5.dp, 237.75.dp).clip(RoundedCornerShape(8.dp)),
            )
        }
        Column(Modifier.verticalScroll(scroll).padding(start = 48.dp, top = 40.dp, bottom = 40.dp)) {
            Text(
                card.name.title, Modifier.widthIn(max = TEXT_WIDTH).testTag("title"),
                color = AppColors.Text, style = AppText.Display, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val facts = movieFacts(card, details)
            if (facts.isNotEmpty()) {
                Text(
                    facts.joinToString("  ·  "), Modifier.padding(top = 8.dp).widthIn(max = TEXT_WIDTH).testTag("facts"),
                    color = AppColors.Text, style = AppText.Body, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            val plot = details?.plot
            val problem = state.problem
            when {
                plot != null -> Plot(plot, scroll, Modifier.padding(top = 6.dp))
                state.reading -> Box(Modifier.padding(top = 6.dp).size(PLOT_WIDTH, 72.dp)) { ProgressLine() }
                problem != null -> Text(
                    textOf(problem), Modifier.padding(top = 6.dp).width(PLOT_WIDTH).testTag("problem"),
                    color = AppColors.SecondText, style = AppText.Body,
                )
            }
            details?.cast?.let {
                Text(
                    stringResource(R.string.movie_page_cast, it), Modifier.padding(top = 8.dp).widthIn(max = TEXT_WIDTH).testTag("cast"),
                    color = AppColors.SecondText, style = AppText.Body, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
            }
            Buttons(state.place, onPlay, onFromStart)
        }
    }
}

/**
 * "Play", or with a [place] "Resume" and "Start from the beginning". The first button has the focus, also after the buttons
 * changed, because the last place of a movie can arrive after the page.
 */
@Composable
private fun Buttons(place: Place?, onPlay: () -> Unit, onFromStart: () -> Unit) {
    val focus = remember { FocusRequester() }
    Row(Modifier.padding(top = 18.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        val playTag = if (place == null) Modifier.testTag("play") else Modifier.testTag("resume")
        val text = when {
            place == null -> stringResource(R.string.common_play)
            else -> lengthLeft(place)?.let { stringResource(R.string.movie_page_resume, it) }
                ?: stringResource(R.string.movie_page_resume_alone)
        }
        AppButton(text, onPlay, playTag.focusRequester(focus), AppIcons.Play)
        if (place != null) AppButton(stringResource(R.string.movie_page_from_start), onFromStart, Modifier.testTag("from_start"))
    }
    LaunchedEffect(place == null) { focus.requestFocus() }
}

/** Darkens the backdrop towards the texts, as in the frame. */
@Composable
private fun Shade() {
    val dark = AppColors.Background
    Box(
        Modifier.fillMaxSize()
            .background(Brush.horizontalGradient(0f to dark, 0.45f to dark.copy(alpha = 0.9f), 1f to dark.copy(alpha = 0.4f)))
            .background(Brush.verticalGradient(0.35f to Color.Transparent, 0.8f to dark)),
    )
}

/**
 * The plot. Up to three lines it is plain text. A longer one can take the focus and shows in full after OK. Then up and down
 * scroll the page, if it is higher than the screen.
 */
@Composable
private fun Plot(plot: String, scroll: ScrollState, modifier: Modifier) {
    var long by remember(plot) { mutableStateOf(false) }
    var expanded by remember(plot) { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun onKey(event: KeyEvent): Boolean {
        val step = when (event.key) {
            Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                if (event.type == KeyEventType.KeyUp) expanded = true
                return true
            }
            Key.DirectionDown -> 1.takeIf { scroll.canScrollForward }
            Key.DirectionUp -> (-1).takeIf { scroll.canScrollBackward }
            else -> null
        } ?: return false
        if (event.type == KeyEventType.KeyDown) scope.launch { scroll.animateScrollBy(step * scroll.viewportSize / 3f) }
        return true
    }

    val focusable = if (!long) {
        Modifier
    } else {
        Modifier.onFocusChanged { focused = it.isFocused }
            // The white of the focus reaches a little beyond the text, which keeps its place.
            .drawBehind {
                if (focused) {
                    val x = 12.dp.toPx()
                    val y = 4.dp.toPx()
                    drawRoundRect(
                        AppColors.Focus, Offset(-x, -y), Size(size.width + 2 * x, size.height + 2 * y), CornerRadius(8.dp.toPx()),
                    )
                }
            }
            .onKeyEvent(::onKey)
            .semantics { onClick { expanded = true; true } }
            .focusable()
    }
    Text(
        plot, modifier.testTag("plot").width(PLOT_WIDTH).then(focusable),
        color = if (focused) AppColors.OnFocus else AppColors.SecondText, style = AppText.Body,
        maxLines = if (expanded) Int.MAX_VALUE else PLOT_LINES, overflow = TextOverflow.Ellipsis,
        onTextLayout = { if (it.hasVisualOverflow) long = true },
    )
}

/** The thin bar in the place of the plot while the details are asked for. */
@Composable
private fun ProgressLine() {
    val description = stringResource(R.string.common_loading)
    val at by rememberInfiniteTransition(label = "line").animateFloat(
        initialValue = -0.3f, targetValue = 1f, animationSpec = infiniteRepeatable(tween(1_200, easing = LinearEasing)), label = "at",
    )
    Canvas(
        Modifier.testTag("progress").padding(top = 10.dp).width(PLOT_WIDTH).height(4.dp).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
    ) {
        drawRect(AppColors.High)
        val start = at * size.width
        drawRect(
            AppColors.Accent, Offset(start.coerceAtLeast(0f), 0f),
            Size((start + 0.3f * size.width).coerceAtMost(size.width) - start.coerceAtLeast(0f), size.height),
        )
    }
}
