package app.suprnova.tv.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.storage.MovieCard
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.ShowMenuRail
import app.suprnova.tv.player.ProgressRing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private val CARD_WIDTH = 124.dp
private val PICTURE_HEIGHT = 186.dp
private val GAP = 20.dp
private const val NONE_YET = -1L

/**
 * The movies on the TV, frame 10: the title and the wall of posters. Left from the first column calls [onMenu]. Back goes to
 * the first card and from there calls [onBack].
 */
@Composable
fun MoviesScreen(model: MoviesViewModel, onMovie: (MovieId) -> Unit, onMenu: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    ShowMenuRail()
    // True while the menu was opened from a page without movies: movies that arrive then must not take the focus from it.
    var menuAsked by remember { mutableStateOf(false) }
    Column(Modifier.testTag("screen:movies").fillMaxSize().padding(start = 108.dp, top = 34.dp)) {
        Text(stringResource(R.string.common_movies), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading)
        if (state.content == Content.MOVIES) {
            Wall(model, state, takeFocus = !menuAsked, onMovie, onMenu, onBack)
        } else {
            BackHandler { onBack() }
            Notice(state.content, onFocus = { menuAsked = false }, onMenu = { menuAsked = true; onMenu() })
        }
    }
}

/** What stands in the place of the posters. It holds the focus, so that Left still opens the menu. */
@Composable
private fun Notice(content: Content, onFocus: () -> Unit, onMenu: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(
        Modifier.fillMaxSize().padding(end = 108.dp).focusRequester(focus).onFocusChanged { if (it.isFocused) onFocus() }
            .onPreviewKeyEvent { leftOpens(it.key, it.type, onMenu) }.focusable(),
        contentAlignment = Alignment.Center,
    ) {
        val message = when (content) {
            Content.LOADING -> R.string.movies_loading
            Content.FAILED -> R.string.movies_failed
            Content.NONE -> R.string.movies_none
            Content.READING, Content.MOVIES -> return@Box
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (content == Content.LOADING) ProgressRing(Modifier)
            Text(stringResource(message), color = AppColors.SecondText, style = AppText.Body, textAlign = TextAlign.Center)
        }
    }
}

private fun leftOpens(key: Key, type: KeyEventType, onMenu: () -> Unit): Boolean {
    if (key != Key.DirectionLeft) return false
    if (type == KeyEventType.KeyDown) onMenu()
    return true
}

@Composable
private fun Wall(
    model: MoviesViewModel, state: MoviesState, takeFocus: Boolean, onMovie: (MovieId) -> Unit, onMenu: () -> Unit, onBack: () -> Unit,
) {
    val grid = rememberLazyGridState()
    val focus = remember { FocusRequester() }
    val scope = rememberCoroutineScope()
    // The movie that had the focus last. It is kept while the page of a movie lies over this one.
    var last by rememberSaveable { mutableLongStateOf(NONE_YET) }
    val movies = state.movies
    val target = if (movies.any { it.movie.value == last }) last else movies.first().movie.value

    LaunchedEffect(Unit) {
        if (!takeFocus) return@LaunchedEffect
        val index = movies.indexOfFirst { it.movie.value == target }
        grid.awaitLaidOut()
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
        grid.awaitShown(index)
        focus.requestFocus()
    }
    LoadMore(grid, state, model)
    BackHandler {
        val first = movies.first().movie.value
        if (last == first || last == NONE_YET) {
            onBack()
        } else {
            scope.launch {
                last = first
                grid.scrollToItem(0)
                grid.awaitShown(0)
                // The requester moves to the first card with the next frame.
                withFrameNanos {}
                focus.requestFocus()
            }
        }
    }

    Column(Modifier.padding(top = 16.dp)) {
        Text(stringResource(R.string.movies_recently_added), color = AppColors.Text, style = AppText.Heading)
        LazyVerticalGrid(
            columns = GridCells.FixedSize(CARD_WIDTH),
            modifier = Modifier.padding(top = 16.dp).fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(bottom = 27.dp),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(GAP),
        ) {
            itemsIndexed(movies, key = { _, card -> card.movie.value }) { index, card ->
                val id = card.movie.value
                var focused by remember { mutableStateOf(false) }
                // A surface of the TV library, because it takes the focus in every input mode.
                Surface(
                    onClick = { onMovie(card.movie) },
                    modifier = Modifier.testTag("movie_${index + 1}").width(CARD_WIDTH)
                        .then(if (id == target) Modifier.focusRequester(focus) else Modifier)
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) last = id
                        }
                        .onPreviewKeyEvent { event ->
                            val inFirstColumn = grid.layoutInfo.visibleItemsInfo.any { it.index == index && it.column == 0 }
                            inFirstColumn && leftOpens(event.key, event.type, onMenu)
                        },
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent, contentColor = AppColors.Text,
                        focusedContainerColor = Color.Transparent, focusedContentColor = AppColors.Text,
                    ),
                ) {
                    Poster(card, focused)
                }
            }
        }
    }
}

private suspend fun LazyGridState.awaitLaidOut() {
    snapshotFlow { layoutInfo.visibleItemsInfo.isNotEmpty() }.first { it }
}

private suspend fun LazyGridState.awaitShown(index: Int) {
    snapshotFlow { layoutInfo.visibleItemsInfo.any { it.index == index } }.first { it }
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
private fun Poster(card: MovieCard, focused: Boolean) {
    Column {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.size(CARD_WIDTH, PICTURE_HEIGHT).clip(shape)) {
            LocalPoster.current.Show(card.poster, Modifier.size(CARD_WIDTH, PICTURE_HEIGHT))
            if (focused) Box(Modifier.matchParentSize().border(3.dp, AppColors.Focus, shape))
        }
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
