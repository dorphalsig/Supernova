package app.suprnova.tablet.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.screens.LocalChannelLogo
import app.suprnova.core.screens.listName
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.qualityName
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.TopicRow
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText

/** A channel card and a topic card have the same size, frames T21 and T21b. */
private val CARD_WIDTH = 196.dp
private val CARD_HEIGHT = 60.dp

private fun Modifier.card(onClick: () -> Unit) =
    width(CARD_WIDTH).heightIn(min = CARD_HEIGHT).clip(RoundedCornerShape(8.dp)).background(AppColors.High).clickable(onClick = onClick)
        .padding(horizontal = 12.dp)

/** Logo, name, and below it the number and the quality. */
@Composable
internal fun ChannelTile(channel: ChannelCard, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.card(onClick), verticalAlignment = Alignment.CenterVertically) {
        LocalChannelLogo.current.Show(channel.logo, Modifier.size(48.dp, 36.dp).clip(RoundedCornerShape(4.dp)))
        val number = channel.number?.toString()
        val quality = qualityName(channel.quality).ifEmpty { null }
        val second = if (number != null && quality != null) stringResource(R.string.common_two_parts, number, quality)
        else number ?: quality
        TwoLines(channel.name, second, Modifier.padding(start = 10.dp))
    }
}

/** The name of a topic and how many channels it has. */
@Composable
internal fun TopicTile(topic: TopicRow, modifier: Modifier, onClick: () -> Unit) {
    Row(modifier.card(onClick), verticalAlignment = Alignment.CenterVertically) {
        val channels = pluralStringResource(R.plurals.live_channel_count, topic.channels, numberText(topic.channels))
        TwoLines(listName(topic.list), channels, Modifier.width(CARD_WIDTH))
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
