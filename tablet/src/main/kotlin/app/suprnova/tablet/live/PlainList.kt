package app.suprnova.tablet.live

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.screens.qualityName
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.GridRow
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.LetterBubble
import app.suprnova.tablet.frame.rememberLetterBubble
import app.suprnova.tablet.frame.SmallPictureMargin
import app.suprnova.tablet.frame.smallPictureSize
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first

/** The model is asked for more channels when this many rows are left at one end (screens.md, "Rows load in pages"). */
private const val ROWS_LEFT_FOR_MORE = 10

/** The channels of the open list. A tap on a channel watches it. */
@Composable
internal fun PlainList(state: LiveTvState, onWatch: (TitleId) -> Unit, onMore: (forward: Boolean) -> Unit, modifier: Modifier = Modifier) {
    // Another list begins at its first row. Turning the tablet keeps the place.
    val opened = state.list.toString()
    val list = rememberSaveable(opened, saver = LazyListState.Saver) { LazyListState() }
    val rows = state.rows

    LaunchedEffect(list, rows, state.firstRow) {
        snapshotFlow { list.layoutInfo.visibleItemsInfo.let { it.firstOrNull()?.index to it.lastOrNull()?.index } }
            .distinctUntilChanged()
            .collect { (first, last) ->
                if (first == null || last == null) return@collect
                if (first < ROWS_LEFT_FOR_MORE && state.firstRow > 0) onMore(false)
                if (rows.lastIndex - last < ROWS_LEFT_FOR_MORE) onMore(true)
            }
    }

    // The list moves to the channel that the player has moved to, once. After that the finger decides.
    val target = state.focused ?: state.playing
    val at = rows.indexOfFirst { it.channel.title == target }
    var followed by rememberSaveable(opened) { mutableStateOf<Long?>(null) }
    LaunchedEffect(list, target, at >= 0) {
        if (at < 0 || followed == target?.value) return@LaunchedEffect
        val visible = snapshotFlow { list.layoutInfo.visibleItemsInfo }.first { it.isNotEmpty() }
        // One row above stays in sight.
        if (visible.none { it.index == at }) list.scrollToItem((at - 1).coerceAtLeast(0))
        followed = target?.value
    }

    // Free space at the end, so that the last row can be scrolled above the small picture. It is there also without one.
    val screenWidth = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    val free = smallPictureSize(screenWidth).height + SmallPictureMargin

    Box(modifier.testTag("screen:live_list").fillMaxSize()) {
        LazyColumn(
            // Not a part of a screen: it only holds them, and a tap beside the open topics must find a place next to them.
            Modifier.testTag("list:channels").fillMaxSize(),
            state = list,
            contentPadding = PaddingValues(bottom = free),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.channel.title.value }) { index, row ->
                Column {
                    if (state.list.hasStates && (index == 0 || rows[index - 1].state != row.state)) StateHeading(row.state)
                    ChannelRow(
                        row, isPlaying = row.channel.title == state.playing, onClick = { onWatch(row.channel.title) },
                        Modifier.testTag("row_${index + 1}"),
                    )
                }
            }
            val firstVisible = list.layoutInfo.visibleItemsInfo.firstOrNull()?.index?.let(rows::getOrNull)
            val letter = firstVisible?.channel?.name?.firstOrNull { it.isLetterOrDigit() }?.uppercase()
            LetterBubble(rememberLetterBubble(letter, list.isScrollInProgress), Modifier.align(Alignment.CenterEnd).padding(end = 8.dp))
        }
    }
}

private val ChannelList.hasStates get() = this is ChannelList.InTopic && topic == Topic.LOCAL

/** The name of a state above its first channel. The channels without a state come last. */
@Composable
private fun StateHeading(state: String?) = Text(
    state ?: stringResource(R.string.live_other_states),
    Modifier.padding(vertical = 8.dp), color = AppColors.SecondText, style = AppText.Label, maxLines = 1,
)

/** Logo, name and number, provider category and quality. */
@Composable
private fun ChannelRow(row: GridRow, isPlaying: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val channel = row.channel
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(64.dp),
        shape = RoundedCornerShape(8.dp),
        color = AppColors.Raised,
        contentColor = AppColors.Text,
    ) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            LocalChannelLogo.current.Show(channel.logo, Modifier.size(48.dp, 36.dp))
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(channel.name, style = AppText.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val number = channel.number?.toString().orEmpty()
                Text(
                    if (isPlaying) stringResource(R.string.live_number_playing, number) else number,
                    color = if (isPlaying) AppColors.Live else AppColors.SecondText, style = AppText.Small, maxLines = 1,
                )
            }
            Text(
                channel.category, Modifier.weight(1f).padding(horizontal = 16.dp),
                style = AppText.Body, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                qualityName(channel.quality), Modifier.width(72.dp).padding(end = 8.dp),
                color = AppColors.SecondText, style = AppText.Small, textAlign = TextAlign.End, maxLines = 1,
            )
        }
    }
}
