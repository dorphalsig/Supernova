package app.suprnova.tv.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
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
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.screens.qualityName
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.countryName
import app.suprnova.core.screens.listName
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.timeText
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.GridRow
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.onKey

/** The model is asked for more channels when this many rows are left at one end (screens.md, "Rows load in pages"). */
private const val ROWS_LEFT_FOR_MORE = 10

private val Medium14 = AppText.Label.copy(letterSpacing = 0.sp)
private val Regular14 = AppText.Small.copy(letterSpacing = 0.sp)
private val Medium16 = AppText.Row.copy(lineHeight = 20.sp, letterSpacing = 0.sp)

/**
 * The plain list of frame 02g: details of the focused channel, the list's name and chips as text, and the channels.
 *
 * @param besideTopics the open topics have the focus, and the list stands right of them as in frame 02d. When they close, the
 * list takes the focus
 * @param onTopics Left, or Back
 */
@Composable
internal fun PlainList(state: LiveTvState, model: LiveTvViewModel, besideTopics: Boolean, onTopics: () -> Unit) {
    val left = if (besideTopics) 316 else 48
    val rows = state.rows
    val list = rememberLazyListState()
    // The channel with the focus, and its place in [rows].
    var here by remember { mutableStateOf<TitleId?>(null) }
    var place by remember { mutableIntStateOf(0) }
    // The channel that the effect below sends the focus to, until a row has the focus.
    var goTo by remember { mutableStateOf<TitleId?>(null) }
    val wanted = state.focused ?: state.playing

    // The rows as they are composed now. A row that leaves the list still runs its callback with the rows that it was in.
    val current by rememberUpdatedState(rows)
    /** Takes the channel at [index] as the one with the focus. */
    fun take(index: Int) {
        here = current[index].channel.title
        place = index
        model.focus(current[index].channel.title, state.now)
        if (index < ROWS_LEFT_FOR_MORE && state.firstRow > 0) model.showMore(forward = false)
        if (current.lastIndex - index < ROWS_LEFT_FOR_MORE) model.showMore(forward = true)
    }

    // The focus follows the model, and stays at its place if its channel leaves the list. While [here] is not in the list, no row
    // takes the focus: below Android 9 the system gives it to some row while the list is laid out, which is no move of the owner.
    // This effect ends that one frame later and names the channel itself. Nothing waits for a certain row: any row that gets the
    // focus ends [goTo], and each new list starts the effect again, which then picks a row of that list.
    LaunchedEffect(rows, wanted, besideTopics) {
        if (besideTopics) {
            // The next visit begins where the model says, or at the first row.
            here = null
            place = 0
            goTo = null
        }
        if (rows.isEmpty()) return@LaunchedEffect
        val at = { title: TitleId? -> rows.indexOfFirst { it.channel.title == title } }
        val isGone = here != null && at(here) < 0
        // The list may be laid out only after this effect has started. One frame later it is, and only then is it known which rows
        // are on the screen and which row the system gave the focus to.
        if (isGone || goTo != null) withFrameNanos {}
        val index = when {
            wanted != here && at(wanted) >= 0 -> at(wanted)
            // The focus may still be on its way, and its row may have scrolled off the screen with this list.
            at(here) >= 0 -> if (goTo == null) return@LaunchedEffect else at(here)
            else -> place.coerceAtMost(rows.lastIndex)
        }
        // One row above stays in sight.
        if (list.layoutInfo.visibleItemsInfo.none { it.index == index }) list.scrollToItem((index - 1).coerceAtLeast(0))
        goTo = if (besideTopics) null else rows[index].channel.title
        // The row may have the focus already, and then it reports nothing.
        if (isGone) take(index)
    }

    if (!besideTopics) BackHandler { onTopics() }
    // Never `canFocus = true`: it would also give the focus to the list itself, not only to its rows.
    val focus = if (besideTopics) Modifier.focusProperties { canFocus = false } else Modifier
    Box(Modifier.fillMaxSize().testTag("screen:live_list").onKey(Key.DirectionLeft, onTopics).then(focus)) {
        Header(state, left, rows.find { it.channel.title == (here ?: wanted) } ?: rows.firstOrNull())
        LazyColumn(
            Modifier.padding(start = left.dp, end = 48.dp, top = 200.dp).fillMaxSize(),
            state = list,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            itemsIndexed(rows, key = { _, row -> row.channel.title.value }) { index, row ->
                val title = row.channel.title
                val focus = remember { FocusRequester() }
                if (goTo == title) {
                    LaunchedEffect(Unit) {
                        if (focus.requestFocus()) goTo = null
                    }
                }
                if (state.list.hasStates && (index == 0 || rows[index - 1].state != row.state)) {
                    StateHeading(row.state)
                }
                ChannelRow(
                    row,
                    onClick = { model.watch(title) },
                    isNarrow = besideTopics,
                    Modifier.testTag("row_${index + 1}").focusRequester(focus).onFocusChanged {
                        if (!it.isFocused || here != null && current.none { row -> row.channel.title == here }) return@onFocusChanged
                        val at = current.indexOfFirst { row -> row.channel.title == title }
                        if (at < 0) return@onFocusChanged
                        goTo = null
                        take(at)
                    },
                )
            }
        }
    }
}

/** Details of the channel with the focus, the clock, the name of the list and its chips. */
@Composable
private fun Header(state: LiveTvState, left: Int, row: GridRow?) {
    val isNarrow = left > 48
    val lineWidth = if (isNarrow) 424 else 680
    val program = row?.programs?.firstOrNull { state.now >= it.start && state.now < it.stop }
    if (row != null) {
        val title = when {
            program == null -> row.channel.name
            program.locked -> stringResource(R.string.common_locked_program)
            else -> program.name ?: stringResource(R.string.common_no_guide)
        }
        Line(title, left, 28, if (isNarrow) 340 else 570, AppText.Title, tag = "details_title")
        if (program != null) {
            val range = stringResource(R.string.common_time_range, timeText(program.start), timeText(program.stop))
            Line(stringResource(R.string.common_two_parts, row.channel.name, range), left, 64, lineWidth, AppText.Body, tag = "details_line")
            if (!program.locked) {
                Line(program.description.orEmpty(), left, 90, lineWidth, AppText.Body, AppColors.SecondText, tag = "details_text")
            }
        }
    }
    // A typed number takes the place of the clock until it is tuned.
    Line(state.typedNumber ?: timeText(state.now), 586, 32, 150, AppText.Key, align = TextAlign.End)

    Row(Modifier.offset(left.dp, 126.dp).width((960 - left).dp).height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        // The open topics show the name already.
        if (!isNarrow) {
            Text(
                stringResource(R.string.live_list_heading, listName(state.list)),
                Modifier.widthIn(min = 188.dp).padding(end = 4.dp),
                color = AppColors.Text, style = AppText.Key, maxLines = 1,
            )
        }
        val chips = state.chips.mapNotNull { chip -> chipName(chip)?.let { chip to it } }
        if (chips.isNotEmpty()) {
            val all = stringResource(R.string.live_chip_all)
            // Text only: choosing a chip comes with S23.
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
        Line(stringResource(allOfTopic, numberText(count)), left, 172, 300, Medium14, AppColors.SecondText)
    }
}

private val ChannelList.hasStates get() = this is ChannelList.InTopic && topic == Topic.LOCAL

/** The name of a state above its first channel. The channels without a state come last. */
@Composable
private fun StateHeading(state: String?) = Text(
    state ?: stringResource(R.string.live_other_states),
    Modifier.padding(vertical = 4.dp).height(20.dp),
    color = AppColors.SecondText, style = Medium14, maxLines = 1,
)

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

/** Number, name, category and quality. The place left of the name is for the logo (S24). */
@Composable
private fun ChannelRow(row: GridRow, onClick: () -> Unit, isNarrow: Boolean, modifier: Modifier) {
    val channel = row.channel
    Surface(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(48.dp),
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
            Line(channel.name, 56, 4, if (isNarrow) 260 else 340, Medium16, content)
            Line(channel.number?.toString().orEmpty(), 56, 24, 300, Regular14, second)
            Line(channel.category, if (isNarrow) 332 else 428, 14, if (isNarrow) 150 else 280, Medium16, content)
            Line(qualityName(channel.quality), if (isNarrow) 484 else 752, 14, 100, Regular14, second, TextAlign.End)
        }
    }
}

/** The chips of this frame and of an area. The other kinds come with S23. */
@Composable
private fun chipName(chip: Chip): String? = when (chip) {
    is Chip.ProviderCategory -> chip.name
    is Chip.OfCountry -> countryName(chip.code)
    else -> null
}
