package app.suprnova.tablet.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.storage.MovieCard
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.player.ProgressRing
import kotlinx.coroutines.flow.first

private val CARD_WIDTH = 124.dp
private val PICTURE_HEIGHT = 186.dp
private val GAP = 20.dp
private val MARGIN = 24.dp

/** The movies on the tablet, frame T9: the title and the wall of posters. The tablet has no side menu, so [onMenu] is not used. */
@Composable
fun MoviesScreen(model: MoviesViewModel, onMovie: (MovieId) -> Unit, onMenu: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { onBack() }
    Column(Modifier.testTag("screen:movies").fillMaxSize().padding(start = MARGIN, top = 18.dp)) {
        Text(stringResource(R.string.common_movies), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading)
        if (state.content == Content.MOVIES) Wall(model, state, onMovie) else Notice(state.content)
    }
}

/** What stands in the place of the posters. */
@Composable
private fun Notice(content: Content) {
    val message = when (content) {
        Content.LOADING -> R.string.movies_loading
        Content.FAILED -> R.string.movies_failed
        Content.NONE -> R.string.movies_none
        Content.READING, Content.MOVIES -> return
    }
    Box(Modifier.fillMaxSize().padding(end = MARGIN), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (content == Content.LOADING) ProgressRing(Modifier)
            Text(stringResource(message), color = AppColors.SecondText, style = AppText.Body, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun Wall(model: MoviesViewModel, state: MoviesState, onMovie: (MovieId) -> Unit) {
    val grid = rememberLazyGridState()
    LoadMore(grid, state, model)
    Column(Modifier.padding(top = 16.dp)) {
        Text(stringResource(R.string.movies_recently_added), color = AppColors.Text, style = AppText.Heading)
        LazyVerticalGrid(
            columns = GridCells.FixedSize(CARD_WIDTH),
            modifier = Modifier.testTag("list:movies").padding(top = 16.dp).fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            itemsIndexed(state.movies, key = { _, card -> card.movie.value }) { index, card ->
                Poster(card, Modifier.testTag("movie_${index + 1}").width(CARD_WIDTH).clickable { onMovie(card.movie) })
            }
        }
    }
}

/** Asks for the next page when fewer than two screens of cards are left below the ones on the screen. */
@Composable
private fun LoadMore(grid: LazyGridState, state: MoviesState, model: MoviesViewModel) {
    LaunchedEffect(state.movies.size, state.hasMore) {
        if (!state.hasMore) return@LaunchedEffect
        snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo
            visible.isNotEmpty() && state.movies.size - 1 - visible.last().index < 2 * visible.size
        }.first { it }
        model.showMore()
    }
}

/** The picture with the title below it, and below that the year and the mark. */
@Composable
private fun Poster(card: MovieCard, modifier: Modifier) {
    Column(modifier) {
        LocalPoster.current.Show(card.poster, Modifier.size(CARD_WIDTH, PICTURE_HEIGHT).clip(RoundedCornerShape(8.dp)))
        Text(
            card.name.title, Modifier.padding(top = 8.dp), color = AppColors.Text, style = AppText.Label,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        val year = card.year?.toString()
        val mark = card.name.mark
        val second = if (year != null && mark != null) stringResource(R.string.common_two_parts, year, mark) else year ?: mark.orEmpty()
        Text(second, color = AppColors.SecondText, style = AppText.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
