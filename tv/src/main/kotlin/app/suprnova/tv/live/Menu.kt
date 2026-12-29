package app.suprnova.tv.live

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.screens.LiveTvState
import app.suprnova.core.screens.ScopeChoice
import app.suprnova.core.screens.group
import app.suprnova.core.screens.listName
import app.suprnova.core.screens.regionsInOrder
import app.suprnova.core.screens.scopeKind
import app.suprnova.core.screens.scopeName
import app.suprnova.core.screens.shortName
import app.suprnova.core.storage.ChannelList
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.MenuRow
import app.suprnova.tv.frame.ShowMenuRail
import app.suprnova.tv.frame.SidePanel
import app.suprnova.tv.frame.keepsFocus
import app.suprnova.tv.frame.onKey

/** The test tag of the button for the region. */
private const val REGION = "region"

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
    val scopes = regionsInOrder(state.scopes)
    val inUse = scopes.indexOfFirst { ScopeChoice.One(it) == state.scope }
    // Where the focus begins. The rows may change below it later.
    val start = remember { inUse.coerceAtLeast(0) }
    val focus = remember { FocusRequester() }

    SidePanel("live_regions", stringResource(R.string.live_show_channels_from), focus, first = start, onClose) {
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
