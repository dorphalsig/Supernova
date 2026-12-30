package app.suprnova.tablet.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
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
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.movies.ContinueCard
import app.suprnova.tablet.movies.Poster
import app.suprnova.tablet.movies.PosterWidth
import app.suprnova.tablet.setup.ProgressTrack

private val MARGIN = 24.dp
private val CARD_GAP = 20.dp

/**
 * Home on the tablet, frames T21b and T21c: the title with the progress place, and below it the rows, or what is loading while
 * there is no row. The tablet has no side menu, so [onMenu] is not used.
 */
@Composable
fun HomeScreen(
    model: HomeViewModel, onPlayer: () -> Unit, onTopic: (ChannelList) -> Unit, onMovie: (MovieId) -> Unit,
    onLoading: () -> Unit, onMenu: () -> Unit, onLeaveApp: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    LaunchedEffect(model) { model.playerOpens.collect { onPlayer() } }
    BackHandler { onLeaveApp() }
    val tag = if (state.content == Content.NONE) "screen:home_empty" else "screen:home"
    Column(Modifier.testTag(tag).fillMaxSize()) {
        // As high as the progress place, also without it, so that nothing below moves when it comes or goes.
        Row(Modifier.fillMaxWidth().padding(start = MARGIN, top = 7.dp, end = MARGIN).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.common_home), Modifier.testTag("title"), color = AppColors.Text, style = AppText.Heading)
            val progress = state.progress.takeIf { state.content == Content.ROWS } ?: return@Row
            Box(Modifier.weight(1f).padding(start = 16.dp), contentAlignment = Alignment.CenterEnd) {
                // A long text makes the place wider, as far as the screen allows.
                ProgressPlace(progress, onLoading, Modifier.testTag("loading_progress").widthIn(min = 300.dp).width(IntrinsicSize.Max))
            }
        }
        when (state.content) {
            Content.READING -> Unit
            Content.ROWS -> Rows(state, model, onTopic, onMovie)
            Content.NONE -> NoRows(state.progress, onLoading)
        }
    }
}

/** The one part of the catalog that the progress place names. A tap opens the loading screen. */
@Composable
private fun ProgressPlace(progress: HomeProgress, onClick: () -> Unit, modifier: Modifier) {
    Box(
        modifier.height(48.dp).clip(RoundedCornerShape(8.dp)).background(AppColors.High).clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Text(
                stringResource(R.string.common_two_parts, partName(progress.part), loadingText(progress.part, progress.state)),
                color = AppColors.Text, style = AppText.Row, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            loadedShare(progress.state)?.let { share ->
                Spacer(Modifier.height(6.dp))
                ProgressTrack(share, Modifier.progressSemantics(share))
            }
        }
    }
}

/** What stands on Home while there is nothing to choose: that it still loads, or that the provider has nothing. */
@Composable
private fun NoRows(progress: HomeProgress?, onLoading: () -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(start = MARGIN, top = 217.dp, end = MARGIN, bottom = MARGIN)) {
        Text(
            stringResource(if (progress == null) R.string.home_none else R.string.home_loading_title),
            Modifier.testTag("loading_title"), color = AppColors.Text, style = AppText.Heading,
        )
        if (progress == null) return@Column
        Spacer(Modifier.height(8.dp))
        Text(stringResource(R.string.home_loading_text), Modifier.testTag("loading_text"), color = AppColors.SecondText, style = AppText.Small)
        Spacer(Modifier.height(20.dp))
        ProgressPlace(progress, onLoading, Modifier.testTag("loading_progress").widthIn(min = 480.dp).width(IntrinsicSize.Max))
    }
}

/**
 * The rows, from top to bottom. The page scrolls up and down, each row sideways. Every row and card has a key, so a row that
 * comes in above keeps what the user looks at in its place, and so does a card in a row.
 */
@Composable
private fun Rows(state: HomeState, model: HomeViewModel, onTopic: (ChannelList) -> Unit, onMovie: (MovieId) -> Unit) {
    val page = rememberLazyListState()
    page.stayAtStart()
    LazyColumn(
        Modifier.testTag("list:home").fillMaxSize(),
        state = page,
        contentPadding = PaddingValues(top = 17.dp, bottom = MARGIN),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        section(tag = "continue", title = R.string.common_continue_watching, keys = state.continueWatching.map { it.card.movie }) {
            itemsIndexed(state.continueWatching, key = { _, movie -> movie.card.movie.value }) { index, movie ->
                ContinueCard(movie, Modifier.testTag("continue_${index + 1}").clickable { onMovie(movie.card.movie) })
            }
        }
        val profile = state.profile
        if (profile != null) {
            channels(tag = "recent", title = R.string.home_recent, channels = state.recent, list = ChannelList.Recent(profile), model = model)
            channels(tag = "favorite", title = R.string.home_favorites, channels = state.favorites, list = ChannelList.Favorites(profile), model = model)
        }
        section(tag = "topics", title = R.string.home_topics, keys = state.topics.map { it.list }) {
            itemsIndexed(state.topics, key = { _, topic -> topic.list.toString() }) { index, topic ->
                TopicTile(topic, Modifier.testTag("topic_${index + 1}")) { onTopic(topic.list) }
            }
        }
        section(tag = "movies", title = R.string.home_movies, keys = state.movies.map { it.movie }) {
            itemsIndexed(state.movies, key = { _, card -> card.movie.value }) { index, card ->
                Poster(
                    card, Modifier.testTag("movie_${index + 1}").width(PosterWidth).clickable { onMovie(card.movie) },
                    withFacts = false,
                )
            }
        }
    }
}

/** A row of channels. A tap plays one, and channel up and down then go through [list]. */
private fun LazyListScope.channels(tag: String, title: Int, channels: List<ChannelCard>, list: ChannelList, model: HomeViewModel) {
    val titleTag = if (list is ChannelList.Favorites) "favorites_title" else "${tag}_title"
    section(tag, title, channels.map { it.title }, titleTag) {
        itemsIndexed(channels, key = { _, channel -> channel.title.value }) { index, channel ->
            ChannelTile(channel, Modifier.testTag("${tag}_${index + 1}")) { model.watch(channel.title, list) }
        }
    }
}

/** A heading and its cards. A row without cards is not there. [keys] are those of the cards, in their order. */
private fun LazyListScope.section(
    tag: String, title: Int, keys: List<Any>, titleTag: String = "${tag}_title", cards: LazyListScope.() -> Unit,
) {
    if (keys.isEmpty()) return
    item(key = tag) {
        val row = rememberLazyListState()
        row.stayAtStart()
        Column {
            Text(
                stringResource(title), Modifier.padding(start = MARGIN).testTag(titleTag),
                color = AppColors.Text, style = AppText.Heading,
            )
            LazyRow(
                Modifier.testTag("list:$tag").fillMaxWidth().padding(top = 10.dp),
                state = row,
                contentPadding = PaddingValues(horizontal = MARGIN),
                horizontalArrangement = Arrangement.spacedBy(CARD_GAP),
                content = cards,
            )
        }
    }
}

/**
 * Keeps a list that was not scrolled at its start when something comes in before the first entry, so that a new row or the
 * channel that was just watched is seen. Without this the list would hold on to the entry that was first and hide the new one.
 * Once scrolled, the keys keep the place. Call it in composition, where the new entries are read.
 */
private fun LazyListState.stayAtStart() = Snapshot.withoutReadObservation {
    if (firstVisibleItemIndex == 0 && firstVisibleItemScrollOffset == 0 && !isScrollInProgress) requestScrollToItem(0)
}
