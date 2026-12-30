package app.suprnova.tv.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.HomeProgress
import app.suprnova.core.screens.HomeState
import app.suprnova.core.screens.HomeState.Content
import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.screens.loadedShare
import app.suprnova.core.screens.loadingText
import app.suprnova.core.screens.partName
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.ShowMenuRail
import app.suprnova.tv.frame.onKey
import app.suprnova.tv.setup.ProgressTrack
import kotlinx.coroutines.flow.first

/** The left edge of everything beside the closed side menu. */
private val START = 108.dp
private val END = 48.dp
private val CARD_GAP = 20.dp

/** Room in a scrolling row for the border of its first card, which is drawn a little outside of the card. */
private val EDGE = 4.dp

/**
 * Home on the TV, frames 01d and 01e: the title with the progress place, and below it the rows, or what is loading while there
 * is no row. Left from the first card of a row calls [onMenu], Back calls [onLeaveApp].
 */
@Composable
fun HomeScreen(
    model: HomeViewModel, onPlayer: () -> Unit, onTopic: (ChannelList) -> Unit, onMovie: (MovieId) -> Unit,
    onLoading: () -> Unit, onMenu: () -> Unit, onLeaveApp: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.playerOpens.collect { onPlayer() } }
    ShowMenuRail()
    BackHandler { onLeaveApp() }

    // Kept while the player or the page of a movie lies over Home.
    val row = rememberSaveable { mutableStateOf<String?>(null) }
    val card = rememberSaveable { mutableStateOf<String?>(null) }
    val onProgress = rememberSaveable { mutableStateOf(false) }
    val focus = remember { HomeFocus(row, card, onProgress) }
    val openMenu = {
        focus.menuAsked = true
        onMenu()
    }

    val rows = if (state.content == Content.ROWS) rowsOf(state, model, onTopic, onMovie) else emptyList()
    // While the rows are read, only the title and the menu show.
    val progress = state.progress.takeIf { state.content != Content.READING }
    val parts = HomeParts(rows.map { row -> RowKeys(row.tag, row.cards.map { it.key }) }, progress != null)
    focus.composed = parts
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(parts, focus.hasFocus) {
        // A page that is going away must not take the focus from the next one.
        lifecycle.currentStateFlow.first { it == Lifecycle.State.RESUMED }
        if (focus.menuAsked && !focus.hasFocus) return@LaunchedEffect
        // The requesters move to their parts with the next frame.
        withFrameNanos {}
        focus.restore(parts)
    }

    val place: @Composable (Modifier) -> Unit = { modifier ->
        if (progress != null) {
            ProgressPlace(
                progress, onLoading,
                modifier.testTag("loading_progress").width(IntrinsicSize.Max).focusRequester(focus.progress)
                    .onFocusChanged { if (it.isFocused) focus.onProgressFocused() }
                    .focusProperties { if (rows.isNotEmpty()) down = focus.card }
                    .onKey(Key.DirectionLeft, openMenu),
            )
        }
    }
    val tag = if (state.content == Content.NONE) "screen:home_empty" else "screen:home"
    Column(Modifier.testTag(tag).fillMaxSize().onFocusChanged { focus.hasFocus = it.hasFocus }) {
        // As high as the title and the progress place need, so that nothing below moves when the place comes or goes.
        Box(Modifier.fillMaxWidth().height(84.dp)) {
            Text(
                stringResource(R.string.common_home), Modifier.padding(start = START, top = 34.dp).testTag("title"),
                color = AppColors.Text, style = AppText.Heading,
            )
            if (state.content == Content.ROWS) {
                Box(Modifier.align(Alignment.TopEnd).padding(start = 200.dp, top = 22.dp, end = END)) {
                    place(Modifier.widthIn(min = 300.dp))
                }
            }
        }
        if (rows.isNotEmpty()) {
            Rows(rows, focus, parts, openMenu)
        } else {
            val holds = progress == null
            Column(
                Modifier.fillMaxSize().padding(start = START, top = 116.dp, end = END)
                    .then(if (holds) Modifier.focusRequester(focus.holder).onKey(Key.DirectionLeft, openMenu).focusable() else Modifier),
            ) {
                if (state.content != Content.NONE) return@Column
                Text(
                    stringResource(if (progress == null) R.string.home_none else R.string.home_loading_title),
                    Modifier.testTag("loading_title"), color = AppColors.Text, style = AppText.Heading,
                )
                if (progress == null) return@Column
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.home_loading_text), Modifier.testTag("loading_text"),
                    color = AppColors.SecondText, style = AppText.Small,
                )
                Spacer(Modifier.height(20.dp))
                place(Modifier.widthIn(min = 440.dp))
            }
        }
    }
}

/** The one part of the catalog that the progress place names. OK opens the loading screen. */
@Composable
private fun ProgressPlace(progress: HomeProgress, onClick: () -> Unit, modifier: Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 48.dp),
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.High, contentColor = AppColors.Text,
            focusedContainerColor = AppColors.High, focusedContentColor = AppColors.Text,
        ),
        border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(2.dp, AppColors.Focus), shape = shape)),
    ) {
        Box(Modifier.heightIn(min = 48.dp).padding(horizontal = 12.dp), contentAlignment = Alignment.CenterStart) {
            Column(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(R.string.common_two_parts, partName(progress.part), loadingText(progress.part, progress.state)),
                    style = AppText.Row, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                loadedShare(progress.state)?.let { share ->
                    Spacer(Modifier.height(6.dp))
                    ProgressTrack(share, Modifier.progressSemantics(share))
                }
            }
        }
    }
}

/** A card of a row. [show] draws it, with the focus and the keys in its modifier. */
private class HomeCard(val key: String, val show: @Composable (Modifier) -> Unit)

/** A row with its heading. [tag] begins the test tags of the row. */
private class HomeRow(val tag: String, val title: Int, val cards: List<HomeCard>, val titleTag: String = "${tag}_title")

/** The rows that have a card, from top to bottom. */
private fun rowsOf(
    state: HomeState, model: HomeViewModel, onTopic: (ChannelList) -> Unit, onMovie: (MovieId) -> Unit,
): List<HomeRow> {
    fun channels(tag: String, title: Int, channels: List<ChannelCard>, list: ChannelList) =
        HomeRow(tag, title, channels.mapIndexed { index, channel ->
            HomeCard(channel.title.value.toString()) { modifier ->
                ChannelTile(channel, modifier.testTag("${tag}_${index + 1}")) { model.watch(channel.title, list) }
            }
        }, titleTag = if (list is ChannelList.Favorites) "favorites_title" else "${tag}_title")
    val inProgress = HomeRow(tag = "continue", title = R.string.common_continue_watching, cards = state.continueWatching.mapIndexed { index, movie ->
        HomeCard(movie.card.movie.value.toString()) { modifier ->
            ContinueTile(movie, modifier.testTag("continue_${index + 1}")) { onMovie(movie.card.movie) }
        }
    })
    val profile = state.profile
    val own = if (profile == null) emptyList() else listOf(
        channels(tag = "recent", title = R.string.home_recent, channels = state.recent, list = ChannelList.Recent(profile)),
        channels(tag = "favorite", title = R.string.home_favorites, channels = state.favorites, list = ChannelList.Favorites(profile)),
    )
    val topics = HomeRow(tag = "topics", title = R.string.home_topics, cards = state.topics.mapIndexed { index, topic ->
        HomeCard(topic.list.toString()) { modifier ->
            TopicTile(topic, modifier.testTag("topic_${index + 1}")) { onTopic(topic.list) }
        }
    })
    val movies = HomeRow(tag = "movies", title = R.string.home_movies, cards = state.movies.mapIndexed { index, movie ->
        HomeCard(movie.movie.value.toString()) { modifier ->
            MovieTile(movie, modifier.testTag("movie_${index + 1}")) { onMovie(movie.movie) }
        }
    })
    return (listOf(inProgress) + own + topics + movies).filter { it.cards.isNotEmpty() }
}

/**
 * The rows. The page scrolls up and down, each row sideways. A TV scrolls the focused card to 30% of the height, so its heading
 * shows too. A second request for the whole row would contradict that, and the page would never come to rest. All cards are composed, a row has at most `HOME_ROW_MAX`, so
 * every key press finds the card that it goes to.
 */
@Composable
private fun Rows(rows: List<HomeRow>, focus: HomeFocus, parts: HomeParts, onMenu: () -> Unit) {
    Column(
        Modifier.testTag("list:home").fillMaxSize().verticalScroll(rememberScrollState()).padding(bottom = 27.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        val target = focus.cardPlace(parts)
        rows.forEachIndexed { rowIndex, row ->
            key(row.tag) {
                Column {
                    Text(
                        stringResource(row.title), Modifier.padding(start = START).testTag(row.titleTag),
                        color = AppColors.Text, style = AppText.Heading,
                    )
                    Row(
                        Modifier.testTag("list:${row.tag}").padding(start = START - EDGE, top = 8.dp)
                            .horizontalScroll(rememberScrollState()).padding(start = EDGE, end = END),
                        horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                    ) {
                        row.cards.forEachIndexed { index, card ->
                            key(card.key) {
                                val place = CardPlace(row.tag, card.key)
                                var modifier: Modifier = Modifier
                                if (place == target) {
                                    modifier = modifier.focusRequester(focus.card).bringIntoViewRequester(focus.cardInView)
                                }
                                modifier = modifier
                                    .onFocusChanged { if (it.isFocused) focus.onCardFocused(place) }
                                    .focusProperties {
                                        if (rowIndex == 0) up = if (parts.hasProgress) focus.progress else FocusRequester.Cancel
                                        // Otherwise the key leads diagonally into a longer row.
                                        if (index == row.cards.lastIndex) right = FocusRequester.Cancel
                                    }
                                if (index == 0) modifier = modifier.onKey(Key.DirectionLeft, onMenu)
                                card.show(modifier)
                            }
                        }
                    }
                }
            }
        }
    }
}
