package app.suprnova.tablet.movies

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.screens.problemText
import app.suprnova.core.common.SyncProblem
import app.suprnova.tablet.frame.CheckLoginButton
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.screens.languageRows
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.LetterBubble
import app.suprnova.tablet.frame.MenuRow
import app.suprnova.tablet.frame.rememberLetterBubble
import app.suprnova.tablet.player.ProgressRing
import kotlinx.coroutines.flow.first

/** The width of a poster, on the wall here and in the row of Home. */
internal val PosterWidth = 124.dp
private val PICTURE_HEIGHT = 186.dp
private val GAP = 20.dp

/** The gap below the titles and "Continue watching". Rows of posters are [GAP] apart, with the rest below each card. */
private val ROW_GAP = 16.dp
private val MARGIN = 24.dp

/** The movies on the tablet, frame T9: the title and the wall of posters. The tablet has no side menu, so [onMenu] is not used. */
@Composable
fun MoviesScreen(
    model: MoviesViewModel, features: Set<Feature>, onMovie: (MovieId) -> Unit, onCheckLogin: () -> Unit, onMenu: () -> Unit,
    onBack: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    BackHandler { onBack() }
    Column(Modifier.testTag("screen:movies").fillMaxSize().padding(start = MARGIN, top = 11.dp)) {
        // As high as the button, also without it, so that nothing below moves when it appears.
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.common_movies), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading)
            if (state.content == Content.MOVIES && state.languages.size >= 2) {
                LanguageButton(state, model::chooseLanguage, Modifier.padding(start = 16.dp))
            }
        }
        if (state.content == Content.MOVIES) Wall(model, state, onMovie) else {
            Notice(state.content, state.problem, onCheckLogin.takeIf { Feature.SETTINGS in features })
        }
    }
}

/** The button with the chosen language, and the menu of the languages below it. */
@Composable
private fun LanguageButton(state: MoviesState, onChoose: (String?) -> Unit, modifier: Modifier) {
    var isOpen by remember { mutableStateOf(false) }
    val rows = languageRows(state)
    val name = rows.firstOrNull { it.language == state.language }?.name ?: stringResource(R.string.movies_all_languages)
    Box(modifier) {
        AppButton(name, { isOpen = true }, Modifier.testTag("language"), icon = AppIcons.Expand)
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            modifier = Modifier.testTag("menu").width(304.dp),
            offset = DpOffset(0.dp, 8.dp),
            shape = RoundedCornerShape(8.dp),
            containerColor = AppColors.High,
        ) {
            Column(Modifier.testTag("screen:movie_languages")) {
                rows.forEachIndexed { index, row ->
                    MenuRow(
                        row.name, selected = row.language == state.language,
                        onClick = { isOpen = false; onChoose(row.language) },
                        Modifier.padding(horizontal = 8.dp).testTag("language_${index + 1}"),
                        value = if (row.isOwn) stringResource(R.string.movies_language_yours) else null, isMarked = true,
                    )
                }
            }
        }
    }
}

/** What stands in the place of the posters. */
@Composable
private fun Notice(content: Content, problem: SyncProblem?, onCheckLogin: (() -> Unit)?) {
    val message = when (content) {
        Content.LOADING -> R.string.movies_loading
        Content.FAILED -> problem?.let(::problemText) ?: R.string.movies_failed
        Content.NONE -> R.string.movies_none
        Content.READING, Content.MOVIES -> return
    }
    Box(Modifier.fillMaxSize().padding(end = MARGIN), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (content == Content.LOADING) ProgressRing(Modifier)
            Text(stringResource(message), color = AppColors.SecondText, style = AppText.Body, textAlign = TextAlign.Center)
            if (content == Content.FAILED && problem != null) onCheckLogin?.let { CheckLoginButton(it) }
        }
    }
}

@Composable
private fun Wall(model: MoviesViewModel, state: MoviesState, onMovie: (MovieId) -> Unit) {
    val grid = rememberLazyGridState()
    // The language of the list that was on the screen last, also before the page of a movie.
    var shown by rememberSaveable { mutableStateOf(state.language) }
    LaunchedEffect(state.language) {
        if (shown == state.language) return@LaunchedEffect
        shown = state.language
        // Another language is another list.
        grid.scrollToItem(0)
    }
    // "Continue watching" came or went while another page lay over this one: the wall stays where it was.
    val hasRail = state.continueWatching.isNotEmpty()
    var hadRail by rememberSaveable { mutableStateOf(hasRail) }
    // Before the grid is measured for the first time, which would lose the place that was saved.
    remember { grid.keepPlace(hadRail, hasRail) }
    LaunchedEffect(hasRail) { hadRail = hasRail }
    LoadMore(grid, state, model)
    Box(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.FixedSize(PosterWidth),
            modifier = Modifier.testTag("list:movies").padding(top = 9.dp).fillMaxSize(),
            state = grid,
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(GAP),
            verticalArrangement = Arrangement.spacedBy(ROW_GAP),
        ) {
            // Its own item with its own key: one that comes later does not push the wall down, it waits above it.
            if (hasRail) {
                item(key = "wall:continue", span = { GridItemSpan(maxLineSpan) }) { ContinueRow(state.continueWatching, onMovie) }
            }
            item(key = "wall:recent", span = { GridItemSpan(maxLineSpan) }) {
                Text(stringResource(R.string.movies_recently_added), color = AppColors.Text, style = AppText.Heading)
            }
            itemsIndexed(state.movies, key = { _, card -> card.movie.value }) { index, card ->
                Poster(
                    card,
                    Modifier.padding(bottom = GAP - ROW_GAP).testTag("movie_${index + 1}").width(PosterWidth)
                        .clickable { onMovie(card.movie) },
                )
            }
        }
        val titleStart = if (hasRail) 2 else 1
        val movieIndex = grid.layoutInfo.visibleItemsInfo
            .firstOrNull { it.index >= titleStart }?.index?.minus(titleStart)
        val letter = movieIndex?.let(state.movies::getOrNull)?.name?.title?.firstOrNull { it.isLetterOrDigit() }?.uppercase()
        LetterBubble(rememberLetterBubble(letter, grid.isScrollInProgress), Modifier.align(Alignment.CenterEnd).padding(end = MARGIN))
    }
}

/** Keeps the wall where it is when the item of "Continue watching" above it came or went and the page was scrolled. */
private fun LazyGridState.keepPlace(had: Boolean, has: Boolean) = Snapshot.withoutReadObservation {
    if (had == has || firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return@withoutReadObservation
    requestScrollToItem((firstVisibleItemIndex + if (has) 1 else -1).coerceAtLeast(0), firstVisibleItemScrollOffset)
}

/** The row "Continue watching", the movie watched last first. */
@Composable
private fun ContinueRow(movies: List<MovieInProgress>, onMovie: (MovieId) -> Unit) {
    Column {
        Text(
            stringResource(R.string.common_continue_watching), Modifier.testTag("continue_title"),
            color = AppColors.Text, style = AppText.Heading,
        )
        Row(
            Modifier.padding(top = 8.dp).fillMaxWidth().horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(GAP),
        ) {
            movies.forEachIndexed { index, movie ->
                key(movie.card.movie.value) {
                    ContinueCard(movie, Modifier.testTag("continue_${index + 1}").clickable { onMovie(movie.card.movie) })
                }
            }
        }
    }
}

/** Asks for the next page when fewer than two screens of cards are left below the ones on the screen. */
@Composable
private fun LoadMore(grid: LazyGridState, state: MoviesState, model: MoviesViewModel) {
    LaunchedEffect(state.language, state.movies.size, state.hasMore) {
        if (!state.hasMore) return@LaunchedEffect
        snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo
            val headers = if (state.continueWatching.isEmpty()) 1 else 2
            visible.isNotEmpty() && state.movies.size - 1 + headers - visible.last().index < 2 * visible.size
        }.first { it }
        model.showMore()
    }
}

/** The picture with the title below it, and below that the year and the mark, which [withFacts] leaves out. */
@Composable
internal fun Poster(card: MovieCard, modifier: Modifier, withFacts: Boolean = true) {
    Column(modifier) {
        LocalPoster.current.Show(card.poster, Modifier.size(PosterWidth, PICTURE_HEIGHT).clip(RoundedCornerShape(8.dp)))
        Text(
            card.name.title, Modifier.padding(top = 8.dp), color = AppColors.Text, style = AppText.Label,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        if (!withFacts) return@Column
        val year = card.year?.toString()
        val mark = card.name.mark
        val second = if (year != null && mark != null) stringResource(R.string.common_two_parts, year, mark) else year ?: mark.orEmpty()
        Text(second, color = AppColors.SecondText, style = AppText.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
