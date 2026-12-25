package app.suprnova.tv.live

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Quality
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.timeText
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.GridRow
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import java.util.Locale

/** The model is asked for more channels when this many rows are left at one end (screens.md, "Rows load in pages"). */
private const val ROWS_LEFT_FOR_MORE = 10

private val Medium14 = AppText.Label.copy(letterSpacing = 0.sp)
private val Regular14 = AppText.Small.copy(letterSpacing = 0.sp)
private val Medium16 = AppText.Row.copy(lineHeight = 20.sp, letterSpacing = 0.sp)

/** The plain list of frame 02g: details of the focused channel, the list's name and chips as text, and the channels. */
@Composable
internal fun PlainList(state: LiveTvState, model: LiveTvViewModel) {
    val rows = state.rows
    val list = rememberLazyListState()
    // The channel with the focus, and its place in [rows].
    var here by remember { mutableStateOf<TitleId?>(null) }
    var place by remember { mutableIntStateOf(0) }
    // The channel that is to get the focus, until its row has taken it.
    var goTo by remember { mutableStateOf<TitleId?>(null) }
    val wanted = state.focused ?: state.playing

    // The focus follows the model, and stays at its place if its channel leaves the list.
    LaunchedEffect(rows, wanted) {
        if (rows.isEmpty()) return@LaunchedEffect
        val at = { title: TitleId? -> rows.indexOfFirst { it.channel.title == title } }
        val index = when {
            wanted != here && at(wanted) >= 0 -> at(wanted)
            at(here) >= 0 -> return@LaunchedEffect
            else -> place.coerceAtMost(rows.lastIndex)
        }
        // One row above stays in sight.
        if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem((index - 1).coerceAtLeast(0))
        goTo = rows[index].channel.title
    }

    Box(Modifier.fillMaxSize().testTag("screen:live_list")) {
        Header(state, rows.find { it.channel.title == (here ?: wanted) } ?: rows.firstOrNull())
        LazyColumn(
            Modifier.padding(start = 48.dp, end = 48.dp, top = 200.dp).fillMaxSize(),
            state = list,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.channel.title.value }) { index, row ->
                val title = row.channel.title
                val focus = remember { FocusRequester() }
                if (goTo == title) {
                    LaunchedEffect(Unit) {
                        focus.requestFocus()
                        goTo = null
                    }
                }
                ChannelRow(
                    row,
                    onClick = { model.watch(title) },
                    Modifier.testTag("row_${index + 1}").focusRequester(focus).onFocusChanged {
                        if (!it.isFocused) return@onFocusChanged
                        here = title
                        place = index
                        model.focus(title, state.now)
                        if (index < ROWS_LEFT_FOR_MORE && state.firstRow > 0) model.showMore(forward = false)
                        if (rows.lastIndex - index < ROWS_LEFT_FOR_MORE) model.showMore(forward = true)
                    },
                )
            }
        }
    }
}

/** Details of the channel with the focus, the clock, the name of the list and its chips. */
@Composable
private fun Header(state: LiveTvState, row: GridRow?) {
    val program = row?.programs?.firstOrNull { state.now >= it.start && state.now < it.stop }
    if (row != null) {
        val title = when {
            program == null -> row.channel.name
            program.locked -> stringResource(R.string.common_locked_program)
            else -> program.name ?: stringResource(R.string.common_no_guide)
        }
        Line(title, 48, 28, 570, AppText.Title, tag = "details_title")
        if (program != null) {
            val range = stringResource(R.string.common_time_range, timeText(program.start), timeText(program.stop))
            Line(stringResource(R.string.common_two_parts, row.channel.name, range), 48, 64, 680, AppText.Body, tag = "details_line")
            if (!program.locked) {
                Line(program.description.orEmpty(), 48, 90, 680, AppText.Body, AppColors.SecondText, tag = "details_text")
            }
        }
    }
    // A typed number takes the place of the clock until it is tuned.
    Line(state.typedNumber ?: timeText(state.now), 586, 32, 150, AppText.Key, align = TextAlign.End)

    Row(Modifier.offset(48.dp, 126.dp).width(912.dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.live_list_heading, listName(state.list)),
            Modifier.widthIn(min = 188.dp).padding(end = 4.dp),
            color = AppColors.Text, style = AppText.Key, maxLines = 1,
        )
        val chips = state.chips.mapNotNull { chip -> chipName(chip)?.let { chip to it } }
        if (chips.isNotEmpty()) {
            val all = stringResource(R.string.live_chip_all)
            // Text only: choosing a chip comes with the menu (T56).
            LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp), userScrollEnabled = false) {
                item { ChipText(all, selected = state.chip == null) }
                items(chips.size) { ChipText(chips[it].second, selected = state.chip == chips[it].first) }
            }
        }
    }

    val count = state.topics.find { it.list == state.list }?.channels
    val topic = (state.list as? ChannelList.InTopic)?.topic
    val allOfTopic = when (topic) {
        Topic.OTHER -> R.string.live_all_other
        Topic.ALWAYS_ON -> R.string.live_all_always_on
        else -> null
    }
    if (count != null && allOfTopic != null && state.chip == null) {
        Line(stringResource(allOfTopic, numberText(count)), 48, 172, 300, Medium14, AppColors.SecondText)
    }
}

/** One line of the frame at its fixed place. */
@Composable
private fun Line(
    text: String, x: Int, y: Int, width: Int, style: TextStyle,
    color: Color = AppColors.Text, align: TextAlign = TextAlign.Start, tag: String? = null,
) {
    Text(
        text,
        Modifier.offset(x.dp, y.dp).then(if (tag == null) Modifier else Modifier.testTag(tag)).width(width.dp),
        color = color, style = style, textAlign = align, maxLines = 1, overflow = TextOverflow.Ellipsis,
    )
}

@Composable
private fun ChipText(text: String, selected: Boolean) {
    val shape = RoundedCornerShape(8.dp)
    val look = if (selected) Modifier.background(AppColors.Accent, shape) else Modifier.border(BorderStroke(1.dp, AppColors.Border), shape)
    Box(look.height(36.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
        Text(text, color = if (selected) AppColors.OnAccent else AppColors.SecondText, style = AppText.Label, maxLines = 1)
    }
}

/** Number, name, category and quality. The place left of the name is for the logo (T76). */
@Composable
private fun ChannelRow(row: GridRow, onClick: () -> Unit, modifier: Modifier) {
    val channel = row.channel
    Surface(
        onClick = onClick,
        modifier = modifier.width(864.dp).height(48.dp),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(6.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Raised,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
        ),
    ) {
        // Grey, except on the white of the focus.
        val content = LocalContentColor.current
        val second = if (content == AppColors.OnFocus) content else AppColors.SecondText
        Box(Modifier.fillMaxSize()) {
            Line(channel.name, 56, 4, 340, Medium16, content)
            Line(channel.number?.toString().orEmpty(), 56, 24, 300, Regular14, second)
            Line(channel.category, 428, 14, 280, Medium16, content)
            Line(qualityName(channel.quality), 752, 14, 100, Regular14, second, TextAlign.End)
        }
    }
}

@Composable
private fun listName(list: ChannelList): String = stringResource(
    when (list) {
        is ChannelList.Favorites -> R.string.common_favorites
        is ChannelList.Recent -> R.string.common_recently_watched
        is ChannelList.All -> R.string.common_all_topics
        is ChannelList.InTopic -> when (list.topic) {
            Topic.ENTERTAINMENT -> R.string.common_topic_entertainment
            Topic.MOVIES -> R.string.common_topic_movies
            Topic.SPORTS -> R.string.common_topic_sports
            Topic.NEWS -> R.string.common_topic_news
            Topic.KIDS -> R.string.common_topic_kids
            Topic.DOCUMENTARY -> R.string.common_topic_documentary
            Topic.LIFESTYLE -> R.string.common_topic_lifestyle
            Topic.MUSIC -> R.string.common_topic_music
            Topic.RELIGION -> R.string.common_topic_religion
            Topic.SHOPPING -> R.string.common_topic_shopping
            Topic.LOCAL -> R.string.common_topic_local
            Topic.ALWAYS_ON -> R.string.common_topic_always_on
            Topic.RADIO -> R.string.common_topic_radio
            // Slots are no list of their own.
            Topic.OTHER, Topic.EVENT_SLOT, Topic.UNNAMED_SLOT -> R.string.common_topic_other
        }
    },
)

/** The chips of this frame and of an area. The other kinds come with the menu (T56). */
@Composable
private fun chipName(chip: Chip): String? = when (chip) {
    is Chip.ProviderCategory -> chip.name
    is Chip.OfCountry -> Locale("", chip.code).getDisplayCountry(LocalConfiguration.current.locales[0])
    else -> null
}

@Composable
private fun qualityName(quality: Quality): String = when (quality) {
    Quality.NONE -> ""
    Quality.SD -> stringResource(R.string.common_quality_sd)
    Quality.HD -> stringResource(R.string.common_quality_hd)
    Quality.FHD -> stringResource(R.string.common_quality_fhd)
    Quality.UHD_4K -> stringResource(R.string.common_quality_4k)
    Quality.UHD_8K -> stringResource(R.string.common_quality_8k)
}
