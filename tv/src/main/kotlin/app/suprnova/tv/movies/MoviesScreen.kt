package app.suprnova.tv.movies

import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.problemText
import app.suprnova.tv.frame.CheckLoginButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.LanguageRow
import app.suprnova.core.screens.LocalPoster
import app.suprnova.core.screens.MoviesState
import app.suprnova.core.screens.MoviesState.Content
import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.screens.languageRows
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshots.Snapshot
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.MenuRow
import app.suprnova.tv.frame.ShowMenuRail
import app.suprnova.tv.frame.SidePanel
import app.suprnova.tv.frame.onKey
import app.suprnova.tv.player.ProgressRing
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

internal val PosterWidth = 124.dp
private val PICTURE_HEIGHT = 186.dp
private val GAP = 20.dp

/** The gap below the titles and "Continue watching". Rows of posters are [GAP] apart, with the rest below each card. */
private val ROW_GAP = 16.dp

/**
 * The movies on the TV, frame 10: the title and the wall of posters. Left from the first column calls [onMenu]. Back goes to
 * the first card and from there calls [onBack].
 */
@Composable
fun MoviesScreen(
    model: MoviesViewModel, features: Set<Feature>, onMovie: (MovieId) -> Unit, onCheckLogin: () -> Unit, onMenu: () -> Unit,
    onBack: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    ShowMenuRail()
    val grid = rememberLazyGridState()
    val scope = rememberCoroutineScope()
    val view = LocalView.current
    val menu by rememberUpdatedState(onMenu)
    // Kept while the page of a movie lies over this one.
    val memory = rememberSaveable(saver = WallMemory.Saver) { WallMemory() }
    val focus = remember { WallFocus(memory, grid, scope, sound = view::playSoundEffect, onMenu = { menu() }) }
    focus.compose(state)
    var listOpen by remember { mutableStateOf(false) }
    val hasMovies = state.content == Content.MOVIES
    val rows = languageRows(state)

    /** OK on the button or on a card. */
    fun choose(spot: Spot) {
        val chosen = focus.choose(spot)
        if (chosen.part == Part.BUTTON) listOpen = true else onMovie(MovieId(chosen.movie))
    }

    // The window of the list has the focus until it is gone, so the screen takes it back one frame later.
    fun closeList(then: () -> Unit) {
        listOpen = false
        scope.launch {
            withFrameNanos {}
            then()
        }
    }

    // Every direction key is handled here, above all elements that can have the focus. As a group they lose the focus only together.
    val focusRules = if (hasMovies) {
        Modifier.onFocusChanged { focus.onPageFocus(it.hasFocus) }.onPreviewKeyEvent(focus::onKey).focusGroup()
    } else {
        Modifier
    }
    Column(Modifier.testTag("screen:movies").then(focusRules).fillMaxSize().padding(start = 108.dp, top = 28.dp)) {
        // As high as the button, also without it, so that nothing below moves when it appears.
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.common_movies), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading)
            if (hasLanguageButton(state)) {
                AppButton(
                    rows.firstOrNull { it.language == state.language }?.name ?: stringResource(R.string.movies_all_languages),
                    onClick = { choose(Spot(Part.BUTTON)) },
                    modifier = Modifier.padding(start = 16.dp).testTag("language").holds(Spot(Part.BUTTON), focus),
                    icon = AppIcons.Expand,
                )
            }
        }
        if (hasMovies) {
            Wall(model, state, focus, grid, ::choose, onBack)
        } else {
            BackHandler { onBack() }
            Notice(
                state.content, state.problem, onCheckLogin.takeIf { Feature.SETTINGS in features }, focus.isAway,
                onFocus = { focus.isAway = false }, onMenu = focus::openMenu,
            )
        }
    }
    if (listOpen && hasMovies) {
        Languages(
            rows, chosen = state.language,
            onChoose = {
                model.chooseLanguage(it)
                closeList(focus::toFirst)
            },
            onClose = { closeList(focus::toButton) },
        )
    }
}

/** The element that [spot] stands for in [focus]. */
private fun Modifier.holds(spot: Spot, focus: WallFocus) =
    focusRequester(focus.requester(spot)).onFocusChanged { if (it.isFocused) focus.onFocused(spot) }

/** The list of the languages, frame 10c. The focus begins on the chosen one. Back or Left closes it without a change. */
@Composable
private fun Languages(rows: List<LanguageRow>, chosen: String?, onChoose: (String?) -> Unit, onClose: () -> Unit) {
    // Where the focus begins. The rows may change below it later.
    val start = remember { rows.indexOfFirst { it.language == chosen }.coerceAtLeast(0) }
    val focus = remember { FocusRequester() }
    SidePanel(
        "movie_languages", stringResource(R.string.movies_language), focus, first = start, onClose,
        Modifier.onKey(Key.DirectionLeft, onClose),
    ) {
        itemsIndexed(rows, key = { index, row -> row.language ?: index }) { index, row ->
            MenuRow(
                row.name, selected = false, onClick = { onChoose(row.language) },
                Modifier.testTag("language_${index + 1}").then(if (index == start) Modifier.focusRequester(focus) else Modifier).fillMaxWidth(),
                value = if (row.isOwn) stringResource(R.string.movies_language_yours) else null, checked = row.language == chosen,
            )
        }
    }
}

/**
 * What stands in the place of the posters. It holds the focus, so that Left still opens the menu. A failed load with a
 * [problem] of the login or the address names it, and the focus is on the button to the form if [onCheckLogin] is there.
 */
@Composable
private fun Notice(
    content: Content, problem: SyncProblem?, onCheckLogin: (() -> Unit)?, menuAsked: Boolean,
    onFocus: () -> Unit, onMenu: () -> Unit,
) {
    val focus = remember { FocusRequester() }
    val check = onCheckLogin.takeIf { content == Content.FAILED && problem != null }
    // What holds the focus changes with the button. An open menu keeps it.
    LaunchedEffect(check == null) { if (!menuAsked) focus.requestFocus() }
    val holder = Modifier.focusRequester(focus).onFocusChanged { if (it.isFocused) onFocus() }
        .onPreviewKeyEvent { leftOpens(it.key, it.type, onMenu) }
    Box(
        Modifier.fillMaxSize().padding(end = 108.dp).then(if (check == null) holder.focusable() else Modifier),
        contentAlignment = Alignment.Center,
    ) {
        val message = when (content) {
            Content.LOADING -> R.string.movies_loading
            Content.FAILED -> problem?.let(::problemText) ?: R.string.movies_failed
            Content.NONE -> R.string.movies_none
            Content.READING, Content.MOVIES -> return@Box
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            if (content == Content.LOADING) ProgressRing(Modifier)
            Text(stringResource(message), color = AppColors.SecondText, style = AppText.Body, textAlign = TextAlign.Center)
            if (check != null) CheckLoginButton(check, holder)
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
    model: MoviesViewModel, state: MoviesState, focus: WallFocus, grid: LazyGridState, onChoose: (Spot) -> Unit, onBack: () -> Unit,
) {
    val movies = state.movies
    val rail = state.continueWatching
    // "Continue watching" came or went, here or while another page lay over this one: the wall stays where it was. This has to be
    // done before the grid is measured, which would lose the place.
    var hadRail by rememberSaveable { mutableStateOf(focus.hasRail) }
    remember(focus.hasRail) { grid.keepPlace(hadRail, focus.hasRail) }
    // The language of the list that was on the screen last, also before the page of a movie.
    var shown by rememberSaveable { mutableStateOf(state.language) }
    LaunchedEffect(movies, rail, state.hasMore, state.language) {
        hadRail = focus.hasRail
        val isOtherLanguage = shown != state.language
        shown = state.language
        focus.onNewLists(isOtherLanguage)
    }
    LoadMore(grid, state, focus, model)
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { focus.forgetDowns() }
    BackHandler { if (focus.isAtFirst) onBack() else focus.toFirst() }
    LazyVerticalGrid(
        columns = GridCells.FixedSize(PosterWidth),
        modifier = Modifier.padding(top = 8.dp).fillMaxSize(),
        state = grid,
        contentPadding = PaddingValues(bottom = 27.dp),
        horizontalArrangement = Arrangement.spacedBy(GAP),
        verticalArrangement = Arrangement.spacedBy(ROW_GAP),
    ) {
        // Its own item with its own key: one that comes later does not push the wall down, it waits above it.
        if (rail.isNotEmpty()) {
            item(key = RAIL_KEY, span = { GridItemSpan(maxLineSpan) }) { ContinueRow(rail, focus, onChoose) }
        }
        item(key = HEADING_KEY, span = { GridItemSpan(maxLineSpan) }) {
            Text(stringResource(R.string.movies_recently_added), color = AppColors.Text, style = AppText.Heading)
        }
        itemsIndexed(movies, key = { _, card -> card.movie.value }) { index, card ->
            val spot = wallSpot(card.movie)
            var focused by remember { mutableStateOf(false) }
            // A surface of the TV library, because it takes the focus in every input mode.
            Surface(
                onClick = { onChoose(spot) },
                modifier = Modifier.padding(bottom = GAP - ROW_GAP).testTag("movie_${index + 1}").width(PosterWidth)
                    .holds(spot, focus).onFocusChanged { focused = it.isFocused },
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

/** The row "Continue watching". */
@Composable
private fun ContinueRow(movies: List<MovieInProgress>, focus: WallFocus, onChoose: (Spot) -> Unit) {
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
                val spot = railSpot(movie.card.movie)
                // The card keeps its focus when it moves.
                key(spot) {
                    var focused by remember { mutableStateOf(false) }
                    Surface(
                        onClick = { onChoose(spot) },
                        modifier = Modifier.testTag("continue_${index + 1}").width(WideWidth)
                            .holds(spot, focus).onFocusChanged { focused = it.isFocused },
                        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
                        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                        colors = ClickableSurfaceDefaults.colors(
                            containerColor = Color.Transparent, contentColor = AppColors.Text,
                            focusedContainerColor = Color.Transparent, focusedContentColor = AppColors.Text,
                        ),
                    ) {
                        ContinueCard(movie, focused)
                    }
                }
            }
        }
    }
}

/**
 * Keeps the wall where it is when the item of "Continue watching" above it came or went and the page was scrolled. If that item was
 * still in view when it went, the page goes to its top, or the first row of the wall would be cut.
 */
private fun LazyGridState.keepPlace(had: Boolean, has: Boolean) = Snapshot.withoutReadObservation {
    if (had == has || firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0) return@withoutReadObservation
    if (firstVisibleItemIndex == 0 && had) requestScrollToItem(0)
    else requestScrollToItem(firstVisibleItemIndex + if (has) 1 else -1, firstVisibleItemScrollOffset)
}

/** Asks for the next page when fewer than two screens of cards are left below the ones on the screen. */
@Composable
private fun LoadMore(grid: LazyGridState, state: MoviesState, focus: WallFocus, model: MoviesViewModel) {
    LaunchedEffect(state.language, state.movies.size, state.hasMore) {
        if (!state.hasMore) return@LaunchedEffect
        snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo
            visible.isNotEmpty() && state.movies.size - 1 + focus.headers - visible.last().index < 2 * visible.size
        }.first { it }
        model.showMore()
    }
}

/** The picture with the title below it, and below that the year and the mark, which [withFacts] leaves out. */
@Composable
internal fun Poster(card: MovieCard, focused: Boolean, withFacts: Boolean = true) {
    Column {
        val shape = RoundedCornerShape(8.dp)
        Box(Modifier.size(PosterWidth, PICTURE_HEIGHT).clip(shape)) {
            LocalPoster.current.Show(card.poster, Modifier.size(PosterWidth, PICTURE_HEIGHT))
            if (focused) Box(Modifier.matchParentSize().border(3.dp, AppColors.Focus, shape))
        }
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
