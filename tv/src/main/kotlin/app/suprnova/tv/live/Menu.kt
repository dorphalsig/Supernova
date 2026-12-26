package app.suprnova.tv.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Topic
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.ScopeChoice
import app.suprnova.core.storage.ChannelList
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.ShowMenuRail
import app.suprnova.tv.frame.keepsFocus
import java.text.Collator
import java.util.Locale

/** These areas are named after a language, not after a part of the world. */
private val LANGUAGE_AREAS = setOf("Arabic", "Kurdish")

/** The test tag of the button for the region. */
private const val REGION = "region"

/** Calls [action] when [key] goes down. A held key counts once, so that it does not run through several areas. */
internal fun Modifier.onKey(key: Key, action: () -> Unit) = onPreviewKeyEvent { event ->
    if (event.key != key) return@onPreviewKeyEvent false
    if (event.type == KeyEventType.KeyDown && event.nativeKeyEvent.repeatCount == 0) action()
    true
}

/**
 * The topics of frame 02d, with the button for the region above them. The focus begins on the topic of the open list. It returns
 * to the part that it left for the side menu or the regions.
 *
 * @param onOpen OK or Right on a topic
 * @param onMenu Left
 */
@Composable
internal fun Topics(state: LiveTvState, regionsOpen: Boolean, onOpen: (ChannelList) -> Unit, onRegions: () -> Unit, onMenu: () -> Unit) {
    val names = state.topics.map { it.list.shortName }
    val open = state.list.shortName
    // The part that has the focus, or had it before the side menu or the regions opened.
    var last by remember { mutableStateOf(open) }
    // A load can take a topic away, also the one of the open list.
    val here = if (last == REGION || last in names) last else open.takeIf { it in names } ?: names.firstOrNull() ?: REGION
    val focus = remember { FocusRequester() }
    fun Modifier.part(name: String) =
        testTag(if (name == REGION) REGION else "topic_$name").then(if (name == here) Modifier.focusRequester(focus) else Modifier)
            .onFocusChanged { if (it.isFocused) last = name }

    ShowMenuRail()
    LaunchedEffect(regionsOpen, last in names) { if (!regionsOpen) focus.requestFocus() }

    Box(
        Modifier.testTag("screen:live_topics").width(304.dp).fillMaxHeight().keepsFocus()
            // When the side menu closes, the frame of the app gives the focus to the page, not to a part of it.
            .focusProperties { onEnter = { focus.requestFocus() } }.focusGroup()
            .onKey(Key.DirectionLeft, onMenu),
    ) {
        AppButton(scopeName(state.scope), onRegions, Modifier.offset(108.dp, 28.dp).part(REGION).widthIn(max = 184.dp), icon = AppIcons.Expand)
        KeepsNextRowInSight {
            // Wider than the rows, which grow with the focus.
            Column(Modifier.padding(start = 96.dp, top = 68.dp).fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
                state.topics.forEachIndexed { index, topic ->
                    val before = state.topics.getOrNull(index - 1)
                    val isNewGroup = before != null && before.list.group != topic.list.group
                    if (isNewGroup) {
                        Box(Modifier.padding(start = 12.dp, top = 2.dp, bottom = 5.dp).size(160.dp, 1.dp).background(AppColors.Border.copy(alpha = 0.7f)))
                    }
                    key(names[index]) {
                        MenuRow(
                            listName(topic.list), selected = names[index] == open, onClick = { onOpen(topic.list) },
                            Modifier.part(names[index]).onKey(Key.DirectionRight) { onOpen(topic.list) }.width(184.dp),
                            height = 30.dp, padding = 12.dp,
                        )
                    }
                    if (index < state.topics.lastIndex) Box(Modifier.height(2.dp))
                }
            }
        }
    }
}

/**
 * The regions and languages of frame 02c, in a panel over the rest of Live TV. The focus begins on the region in use.
 *
 * The state does not say which regions are saved. So the panel cannot offer "All my regions" yet, and all regions stand by name.
 */
@Composable
internal fun Regions(state: LiveTvState, onChoose: (ScopeChoice) -> Unit, onEdit: (() -> Unit)?, onClose: () -> Unit) {
    val locale = LocalConfiguration.current.locales[0]
    val named = state.scopes.map { it.scope }.filter { it != Scope.Everything }.map { it to scopeName(ScopeChoice.One(it)) }
    val scopes = remember(named, locale) { named.sortedWith(compareBy(Collator.getInstance(locale)) { it.second }).map { it.first } + Scope.Everything }
    val inUse = scopes.indexOfFirst { ScopeChoice.One(it) == state.scope }
    // Where the focus begins. The rows may change below it later.
    val start = remember { inUse.coerceAtLeast(0) }
    val focus = remember { FocusRequester() }

    // A window of its own lies over the small picture and the side menu, which the frame of the app draws above the screen.
    Popup(onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        Box(Modifier.fillMaxSize().background(AppColors.Background.copy(alpha = 0.7f)).testTag("screen:live_regions")) {
            Column(Modifier.align(Alignment.TopEnd).testTag("panel").width(388.dp).fillMaxHeight().background(AppColors.Background)) {
                Text(
                    stringResource(R.string.live_show_channels_from),
                    Modifier.padding(start = 32.dp, end = 48.dp, top = 32.dp, bottom = 6.dp).testTag("title"),
                    color = AppColors.Text, style = AppText.Title,
                )
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = rememberLazyListState(initialFirstVisibleItemIndex = (start - 1).coerceAtLeast(0)),
                    contentPadding = PaddingValues(start = 32.dp, end = 48.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(scopes, key = { _, scope -> scope.key }) { index, scope ->
                        val choice = ScopeChoice.One(scope)
                        MenuRow(
                            scopeName(choice), selected = false, onClick = { onChoose(choice) },
                            Modifier.testTag("region_${index + 1}").then(if (index == start) Modifier.focusRequester(focus) else Modifier).fillMaxWidth(),
                            value = scopeKind(scope), checked = index == inUse,
                        )
                    }
                    if (onEdit != null) item {
                        MenuRow(
                            stringResource(R.string.live_edit_regions), selected = false, onClick = onEdit,
                            Modifier.testTag("edit_regions").fillMaxWidth(),
                        )
                    }
                }
                // In here, because the rows exist only now.
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        }
    }
}

/** A row of the topics or of the regions. It grows with a text that is too long for one line. [modifier] gives its width and its test tag. */
@Composable
private fun MenuRow(
    label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier,
    height: Dp = 48.dp, padding: Dp = 16.dp, value: String? = null, checked: Boolean = false,
) {
    Surface(
        // For the screen reader, the region in use is selected too.
        selected = selected || checked,
        onClick = onClick,
        modifier = modifier,
        shape = SelectableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = SelectableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AppColors.Text,
            selectedContainerColor = if (selected) AppColors.High else Color.Transparent,
            selectedContentColor = AppColors.Text,
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
            focusedSelectedContainerColor = AppColors.Focus,
            focusedSelectedContentColor = AppColors.OnFocus,
        ),
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = height).padding(horizontal = padding),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(label, Modifier.weight(1f), style = AppText.Row)
            if (value != null) {
                // Grey, except on the white of the focus.
                val content = LocalContentColor.current
                Text(value, style = AppText.Label, color = if (content == AppColors.OnFocus) content else AppColors.SecondText, maxLines = 1)
            }
            if (checked) Icon(AppIcons.Check, contentDescription = null, Modifier.size(24.dp))
        }
    }
}

/** Scrolls only as far as the focus needs, with one more row in sight. On a TV, Compose would scroll earlier than frame 02d shows. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun KeepsNextRowInSight(content: @Composable () -> Unit) {
    val margin = with(LocalDensity.current) { 42.dp.toPx() }
    val spec = remember(margin) {
        object : BringIntoViewSpec {
            override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = when {
                offset < margin -> offset - margin
                offset + size > containerSize - margin -> offset + size - containerSize + margin
                else -> 0f
            }
        }
    }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content)
}

/** The parts of the menu between the two lines of the frame. */
private val ChannelList.group: Int get() = when {
    this !is ChannelList.InTopic -> 0
    topic.number < Topic.LOCAL.number -> 1
    else -> 2
}

/** The name for the test tag. It is the same for each region and chip of a topic. */
internal val ChannelList.shortName: String get() = when (this) {
    is ChannelList.Favorites -> "favorites"
    is ChannelList.Recent -> "recent"
    is ChannelList.All -> "all"
    is ChannelList.InTopic -> topic.name.lowercase(Locale.ROOT)
}

/** The name of a list, as in the menu. */
@Composable
internal fun listName(list: ChannelList): String = stringResource(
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

@Composable
private fun scopeName(choice: ScopeChoice): String = when (choice) {
    ScopeChoice.MyRegions -> stringResource(R.string.common_all_my_regions)
    is ScopeChoice.One -> when (val scope = choice.scope) {
        Scope.Everything -> stringResource(R.string.common_everything)
        is Scope.Country -> countryName(scope.code)
        is Scope.Area -> when (scope.name) {
            "Arabic" -> stringResource(R.string.common_area_arabic)
            "South Asia" -> stringResource(R.string.common_area_south_asia)
            "Ex-Yugoslavia" -> stringResource(R.string.common_area_ex_yugoslavia)
            "Latin America" -> stringResource(R.string.common_area_latin_america)
            "Africa" -> stringResource(R.string.common_area_africa)
            "Kurdish" -> stringResource(R.string.common_area_kurdish)
            "Caribbean" -> stringResource(R.string.common_area_caribbean)
            else -> scope.name
        }
    }
}

@Composable
internal fun countryName(code: String): String = Locale("", code).getDisplayCountry(LocalConfiguration.current.locales[0])

@Composable
private fun scopeKind(scope: Scope): String? = when (scope) {
    Scope.Everything -> null
    is Scope.Country -> stringResource(R.string.live_region)
    is Scope.Area -> stringResource(if (scope.name in LANGUAGE_AREAS) R.string.live_language else R.string.live_region)
}
