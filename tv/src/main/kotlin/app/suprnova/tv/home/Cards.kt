package app.suprnova.tv.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.screens.channelFacts
import app.suprnova.core.screens.listName
import app.suprnova.core.screens.numberText
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.MovieCard
import app.suprnova.core.storage.MovieInProgress
import app.suprnova.core.storage.TopicRow
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.movies.ContinueCard
import app.suprnova.tv.movies.Poster
import app.suprnova.tv.movies.PosterWidth
import app.suprnova.tv.movies.WideWidth

/** A channel card and a topic card have the same size, frames 01c and 01d. */
private val CARD_WIDTH = 196.dp
private val CARD_HEIGHT = 60.dp

/** A card with a white border while it has the focus. It does not grow. [modifier] carries the test tag. */
@Composable
internal fun FocusCard(
    modifier: Modifier, onClick: () -> Unit, color: Color = AppColors.High, content: @Composable () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    // A surface of the TV library, because it takes the focus in every input mode.
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = ClickableSurfaceDefaults.shape(shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = color, contentColor = AppColors.Text,
            focusedContainerColor = color, focusedContentColor = AppColors.Text,
        ),
        border = ClickableSurfaceDefaults.border(
            focusedBorder = if (color == Color.Transparent) Border.None else Border(BorderStroke(2.dp, AppColors.Focus), shape = shape),
        ),
    ) { content() }
}

/** Logo, name, and below it the number and the quality. */
@Composable
internal fun ChannelTile(channel: ChannelCard, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(modifier.width(CARD_WIDTH).heightIn(min = CARD_HEIGHT), onClick) {
        Row(Modifier.heightIn(min = CARD_HEIGHT).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            LocalChannelLogo.current.Show(channel.logo, Modifier.size(48.dp, 36.dp).clip(RoundedCornerShape(4.dp)))
            TwoLines(channel.name, channelFacts(channel.number, channel.quality), Modifier.padding(start = 10.dp))
        }
    }
}

/** The name of a topic and how many channels it has. */
@Composable
internal fun TopicTile(topic: TopicRow, modifier: Modifier, onClick: () -> Unit) {
    FocusCard(modifier.width(CARD_WIDTH).heightIn(min = CARD_HEIGHT), onClick) {
        Row(Modifier.heightIn(min = CARD_HEIGHT).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val channels = pluralStringResource(R.plurals.live_channel_count, topic.channels, numberText(topic.channels))
            TwoLines(listName(topic.list), channels, Modifier.width(CARD_WIDTH))
        }
    }
}

/** The poster of Movies without its second line. */
@Composable
internal fun MovieTile(card: MovieCard, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    FocusCard(modifier.width(PosterWidth).onFocusChanged { focused = it.isFocused }, onClick, color = Color.Transparent) {
        Poster(card, focused, withFacts = false)
    }
}

/** The wide card of "Continue watching", as on Movies. */
@Composable
internal fun ContinueTile(movie: MovieInProgress, modifier: Modifier, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    FocusCard(modifier.width(WideWidth).onFocusChanged { focused = it.isFocused }, onClick, color = Color.Transparent) {
        ContinueCard(movie, focused)
    }
}

@Composable
private fun TwoLines(first: String, second: String?, modifier: Modifier) {
    Column(modifier, verticalArrangement = Arrangement.Center) {
        Text(first, color = AppColors.Text, style = AppText.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (second != null) {
            Text(second, color = AppColors.SecondText, style = AppText.Small, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}
