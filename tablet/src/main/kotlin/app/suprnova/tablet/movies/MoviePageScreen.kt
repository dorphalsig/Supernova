package app.suprnova.tablet.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import androidx.compose.foundation.layout.FlowRow
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText

private val BACKDROP_HEIGHT = 533.dp
private val TEXT_WIDTH_SIDEWAYS = 640.dp
private val TEXT_WIDTH_UPRIGHT = 720.dp
private val POSTER_SIDEWAYS = 320.dp
private val POSTER_UPRIGHT = 240.dp

/** The poster of frames T3 and P2 is 2 to 3, and keeps room below the picture: it is 1.726 times as high as wide. */
private const val PICTURE_RATIO = 1.5f
private const val POSTER_PLACE_RATIO = 1.726f

/**
 * The page of a movie on the tablet, frames T3 sideways and P2 upright. The plot shows in full and the page scrolls.
 * [onPlayer] opens the movie player after `play`.
 */
@Composable
fun MoviePageScreen(model: MoviePageViewModel, onPlayer: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { onBack() }
    Box(Modifier.testTag("screen:movie_page").fillMaxSize()) {
        val card = state.card
        if (card != null) Backdrop(card, state)
        Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
            val back = stringResource(R.string.common_back)
            IconButton(
                onBack,
                Modifier.padding(start = 20.dp, top = 8.dp).size(48.dp).testTag("back").semantics { contentDescription = back },
            ) {
                Icon(AppIcons.Back, contentDescription = null, Modifier.size(24.dp), tint = AppColors.Text)
            }
            if (card != null) {
                Page(card, state, onPlay = { model.play(); onPlayer() }, onFromStart = { model.playFromStart(); onPlayer() })
            } else if (!state.reading) {
                Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                    Text(
                        stringResource(R.string.movie_page_gone), Modifier.testTag("message"),
                        color = AppColors.SecondText, style = AppText.Body,
                    )
                }
            }
        }
    }
}

/** The wide picture at the top, darkened towards the texts as in the frames. */
@Composable
private fun Backdrop(card: MovieCard, state: MoviePageState) {
    val dark = AppColors.Background
    Box(Modifier.fillMaxWidth().height(BACKDROP_HEIGHT)) {
        LocalBackdrop.current.Show(movieBackdrop(card, state.details), Modifier.fillMaxSize())
        Box(
            Modifier.fillMaxSize()
                .background(Brush.horizontalGradient(0f to dark, 0.45f to dark.copy(alpha = 0.9f), 1f to dark.copy(alpha = 0.4f)))
                .background(Brush.verticalGradient(0.45f to Color.Transparent, 1f to dark)),
        )
    }
}

/** Sideways the texts stand beside the poster, upright below it. */
@Composable
private fun Page(card: MovieCard, state: MoviePageState, onPlay: () -> Unit, onFromStart: () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideways = maxWidth > maxHeight
        val scroll = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
        if (sideways) {
            Row(scroll.padding(start = 72.dp, top = 76.dp, end = 24.dp, bottom = 24.dp)) {
                Poster(card, state, POSTER_SIDEWAYS)
                Spacer(Modifier.width(40.dp))
                Texts(card, state, TEXT_WIDTH_SIDEWAYS, Modifier.weight(1f)) { Buttons(state.place, onPlay, onFromStart) }
            }
        } else {
            Column(scroll.padding(start = 24.dp, top = 28.dp, end = 24.dp, bottom = 24.dp)) {
                Poster(card, state, POSTER_UPRIGHT)
                Spacer(Modifier.height(24.dp))
                Texts(card, state, TEXT_WIDTH_UPRIGHT, Modifier.fillMaxWidth()) { Buttons(state.place, onPlay, onFromStart) }
            }
        }
    }
}

@Composable
private fun Poster(card: MovieCard, state: MoviePageState, width: Dp) {
    Box(Modifier.testTag("poster").size(width, width * POSTER_PLACE_RATIO)) {
        LocalPoster.current.Show(
            moviePoster(card, state.details), Modifier.size(width, width * PICTURE_RATIO).clip(RoundedCornerShape(12.dp)),
        )
    }
}

/** Title, facts, plot, cast and the [buttons]. A missing text leaves no gap. */
@Composable
private fun Texts(card: MovieCard, state: MoviePageState, textWidth: Dp, modifier: Modifier, buttons: @Composable () -> Unit) {
    val details = state.details
    Column(modifier) {
        Text(
            card.name.title, Modifier.testTag("title"),
            color = AppColors.Text, style = AppText.Display, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        val facts = movieFacts(card, details)
        if (facts.isNotEmpty()) {
            Text(
                facts.joinToString("  ·  "), Modifier.padding(top = 10.dp).widthIn(max = textWidth).testTag("facts"),
                color = AppColors.Text, style = AppText.Body, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        val plot = details?.plot
        val problem = state.problem
        val below = Modifier.padding(top = 12.dp).widthIn(max = textWidth)
        when {
            plot != null -> Text(plot, below.testTag("plot"), color = AppColors.SecondText, style = AppText.Body)
            state.reading -> ProgressLine(below.fillMaxWidth())
            problem != null -> Text(textOf(problem), below.testTag("problem"), color = AppColors.SecondText, style = AppText.Body)
        }
        details?.cast?.let {
            Text(
                stringResource(R.string.movie_page_cast, it), below.testTag("cast"),
                color = AppColors.SecondText, style = AppText.Body, maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
        }
        buttons()
    }
}

/** "Play", or with a [place] "Resume" and "Start from the beginning". They wrap where one line is too short. */
@Composable
private fun Buttons(place: Place?, onPlay: () -> Unit, onFromStart: () -> Unit) {
    FlowRow(
        Modifier.padding(top = 36.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val playTag = if (place == null) Modifier.testTag("play") else Modifier.testTag("resume")
        val text = when {
            place == null -> stringResource(R.string.common_play)
            else -> lengthLeft(place)?.let { stringResource(R.string.movie_page_resume, it) }
                ?: stringResource(R.string.movie_page_resume_alone)
        }
        AppButton(text, onPlay, playTag, AppIcons.Play, primary = true)
        if (place != null) AppButton(stringResource(R.string.movie_page_from_start), onFromStart, Modifier.testTag("from_start"))
    }
}

/** The thin bar in the place of the plot while the details are asked for. It is as high as three lines, as on the TV. */
@Composable
private fun ProgressLine(modifier: Modifier) {
    val description = stringResource(R.string.common_loading)
    Box(modifier.height(72.dp)) {
        LinearProgressIndicator(
            Modifier.padding(top = 10.dp).fillMaxWidth().height(4.dp).testTag("progress").semantics { contentDescription = description },
            color = AppColors.Accent, trackColor = AppColors.High,
        )
    }
}
