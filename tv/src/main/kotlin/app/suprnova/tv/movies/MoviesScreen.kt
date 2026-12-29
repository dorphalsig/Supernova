package app.suprnova.tv.movies

import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.problemText
import app.suprnova.tv.frame.CheckLoginButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.border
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
import androidx.compose.runtime.MutableLongState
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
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
private const val NONE_YET = -1L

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
    // True while the menu was opened from a page without movies: movies that arrive then must not take the focus from it.
    var menuAsked by remember { mutableStateOf(false) }
    val grid = rememberLazyGridState()
    // The movie that had the focus last. It is kept while the page of a movie lies over this one.
    val last = rememberSaveable { mutableLongStateOf(NONE_YET) }
    val place = remember { WallPlace(grid, last) }
    var listOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val hasMovies = state.content == Content.MOVIES
    val rows = languageRows(state)

    // The window of the list has the focus until it is gone, so the screen takes it back one frame later.
    fun closeList(then: suspend () -> Unit) {
        listOpen = false
        scope.launch {
            withFrameNanos {}
            then()
        }
    }

    Column(Modifier.testTag("screen:movies").fillMaxSize().padding(start = 108.dp, top = 28.dp)) {
        // As high as the button, also without it, so that nothing below moves when it appears.
        Row(Modifier.heightIn(min = 40.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.common_movies), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading)
            if (hasMovies && state.languages.size >= 2) {
                AppButton(
                    rows.firstOrNull { it.language == state.language }?.name ?: stringResource(R.string.movies_all_languages),
                    onClick = { listOpen = true },
                    modifier = Modifier.padding(start = 16.dp).testTag("language").focusRequester(place.button)
                        .onKey(Key.DirectionDown) { scope.launch { place.toLast(state.movies) } }
                        .onKey(Key.DirectionLeft) { onMenu() },
                    icon = AppIcons.Expand,
                )
            }
        }
        if (hasMovies) {
            Wall(model, state, place, takeFocus = !menuAsked, onMovie, onMenu, onBack)
        } else {
            BackHandler { onBack() }
            Notice(
                state.content, state.problem, onCheckLogin.takeIf { Feature.SETTINGS in features }, menuAsked,
                onFocus = { menuAsked = false }, onMenu = { menuAsked = true; onMenu() },
            )
        }
    }
    if (listOpen && hasMovies) {
        Languages(
            rows, chosen = state.language,
            onChoose = {
                model.chooseLanguage(it)
                closeList { place.toFirst() }
            },
            onClose = { closeList { place.button.requestFocus() } },
        )
    }
}

/** Where the focus is on the wall and on the button above it. */
private class WallPlace(val grid: LazyGridState, private val lastState: MutableLongState) {
    val cards = FocusRequester()
    val button = FocusRequester()

    /** The movie that had the focus last, or [NONE_YET]. */
    var last: Long
        get() = lastState.longValue
        set(value) { lastState.longValue = value }

    /** Whether a card has the focus. */
    var onCards = false

    /** How often Down was pressed in the last row while the next page was still being read. */
    private var missedDowns = 0

    /** Ends the wait for the next page, because the user has gone elsewhere. */
    fun forgetDowns() {
        missedDowns = 0
    }

    /**
     * Remembers a Down that has no row to go to yet, and each one after it until the focus has caught up. Any other key ends the wait.
     * True if the key is remembered here and must not move the focus itself.
     */
    fun onKeyDown(key: Key, isBeforeNextPage: Boolean): Boolean {
        val isRemembered = key == Key.DirectionDown && (isBeforeNextPage || missedDowns > 0)
        missedDowns = if (isRemembered) missedDowns + 1 else 0
        return isRemembered
    }

    /**
     * Goes the rows down that were asked for before the page came, one with each frame. Between two of them the focus is on a card
     * and [missedDowns] is what is left, so a further page or a key can come at any time.
     */
    suspend fun catchUp(movies: List<MovieCard>, hasMore: Boolean, moveDown: () -> Boolean) {
        // The page is on the screen with the next frame.
        withFrameNanos {}
        while (missedDowns > 0) {
            // With the row of the focus at the top, the row below it is there to go to.
            grid.scrollToItem(movies.indexOfFirst { it.movie.value == target(movies) })
            // A key may have ended the wait during the scrolling.
            if (missedDowns == 0 || !moveDown()) break
            missedDowns--
            withFrameNanos {}
        }
        // What is left waits for a further page, if there is one.
        if (!hasMore) forgetDowns()
    }

    /** The card that [cards] stands for: the one left last, or else the first. */
    fun target(movies: List<MovieCard>): Long = if (movies.any { it.movie.value == last }) last else movies.first().movie.value

    /** Back from the button to the card that was left. */
    suspend fun toLast(movies: List<MovieCard>) {
        val index = movies.indexOfFirst { it.movie.value == target(movies) }
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
        grid.awaitShown(index)
        // The requester moves to the card with the next frame.
        withFrameNanos {}
        cards.requestFocus()
    }

    suspend fun toFirst() {
        forgetDowns()
        last = NONE_YET
        grid.scrollToItem(0)
        grid.awaitShown(0)
        // The requester moves to the first card with the next frame.
        withFrameNanos {}
        cards.requestFocus()
    }
}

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
    model: MoviesViewModel, state: MoviesState, place: WallPlace, takeFocus: Boolean,
    onMovie: (MovieId) -> Unit, onMenu: () -> Unit, onBack: () -> Unit,
) {
    val grid = place.grid
    val scope = rememberCoroutineScope()
    val movies = state.movies
    val target = place.target(movies)
    // The language of the list that was on the screen last, also before the page of a movie.
    var shown by rememberSaveable { mutableStateOf(state.language) }

    LaunchedEffect(Unit) {
        if (!takeFocus) return@LaunchedEffect
        val index = movies.indexOfFirst { it.movie.value == target }
        grid.awaitLaidOut()
        if (grid.layoutInfo.visibleItemsInfo.none { it.index == index }) grid.scrollToItem(index)
        grid.awaitShown(index)
        place.cards.requestFocus()
    }
    // Both are read before a new list reaches the screen. A card that goes loses the focus, and below Android 9 the system then
    // gives it to the button.
    val wasOnCards = remember(movies, state.language) { place.onCards }
    val lastIsGone = remember(movies, state.language) { place.last != NONE_YET && movies.none { it.movie.value == place.last } }
    LaunchedEffect(movies, state.language) {
        if (shown == state.language && !lastIsGone) return@LaunchedEffect
        shown = state.language
        // Another language is another list. The focus stays on the button or in the menu if it is there.
        if (wasOnCards) {
            // Not in this effect, because the next page would end it.
            scope.launch { place.toFirst() }
        } else {
            place.last = NONE_YET
            grid.scrollToItem(0)
        }
    }
    LoadMore(grid, state, model)
    val focusManager = LocalFocusManager.current
    LaunchedEffect(movies.size, state.hasMore) { place.catchUp(movies, state.hasMore) { focusManager.moveFocus(FocusDirection.Down) } }
    LifecycleEventEffect(Lifecycle.Event.ON_PAUSE) { place.forgetDowns() }
    BackHandler {
        if (place.last == movies.first().movie.value || place.last == NONE_YET) onBack() else scope.launch { place.toFirst() }
    }
    Column(Modifier.padding(top = 8.dp)) {
        Text(stringResource(R.string.movies_recently_added), color = AppColors.Text, style = AppText.Heading)
        LazyVerticalGrid(
            columns = GridCells.FixedSize(PosterWidth),
            modifier = Modifier.padding(top = 16.dp).fillMaxSize().onFocusChanged { place.onCards = it.hasFocus },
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
                    modifier = Modifier.testTag("movie_${index + 1}").width(PosterWidth)
                        .then(if (id == target) Modifier.focusRequester(place.cards) else Modifier)
                        .onFocusChanged {
                            focused = it.isFocused
                            if (it.isFocused) place.last = id
                        }
                        .onPreviewKeyEvent { event ->
                            if (event.type == KeyEventType.KeyDown) {
                                val columns = grid.layoutInfo.maxSpan
                                val isBeforeNextPage = state.hasMore && index / columns == movies.lastIndex / columns
                                if (place.onKeyDown(event.key, isBeforeNextPage)) return@onPreviewKeyEvent true
                            }
                            val inFirstRow = grid.layoutInfo.visibleItemsInfo.any { it.index == index && it.row == 0 }
                            if (inFirstRow && event.key == Key.DirectionUp && state.languages.size >= 2) {
                                if (event.type == KeyEventType.KeyDown) place.button.requestFocus()
                                return@onPreviewKeyEvent true
                            }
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
    LaunchedEffect(state.language, state.movies.size, state.hasMore) {
        if (!state.hasMore) return@LaunchedEffect
        snapshotFlow {
            val visible = grid.layoutInfo.visibleItemsInfo
            visible.isNotEmpty() && state.movies.size - 1 - visible.last().index < 2 * visible.size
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
