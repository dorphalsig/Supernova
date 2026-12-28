package app.suprnova.tablet.live

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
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
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.RailWidth

/** Below these widths of the screen the topics are closed, because the guide needs their place (screens.md, "Below 812 dp"). */
private val OpenTopicsSideways = 812.dp
private val OpenTopicsUpright = 720.dp

/** The place of the button for the region, and of the first topic, below the top. */
private val HeaderTop = 12.dp
private val TopicsTop = 68.dp

/**
 * The button for the region and the topics around [list]. On a wide screen the topics stand beside it (frames T1 and P1). On a
 * narrow one a second button opens them over it (frames T1i, P5 and P5b).
 *
 * @param onEditRegions the last row of the regions, or null while there are no settings
 * @param list gets the place that the topics and the buttons leave free
 */
@Composable
internal fun LiveBrowser(
    state: LiveTvState,
    onChooseScope: (ScopeChoice) -> Unit,
    onOpen: (ChannelList) -> Unit,
    onEditRegions: (() -> Unit)?,
    list: @Composable (Modifier) -> Unit,
) {
    var topicsOpen by rememberSaveable { mutableStateOf(false) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sideways = maxWidth > maxHeight
        // The rail takes its width from the screen only sideways.
        val isNarrow = if (sideways) maxWidth + RailWidth < OpenTopicsSideways else maxWidth < OpenTopicsUpright
        val edge = if (sideways) 24.dp else 16.dp
        val columnStart = if (sideways) 24.dp else 6.dp
        val columnWidth = if (sideways) 240.dp else 188.dp
        val listStart = when {
            isNarrow -> edge
            sideways -> columnStart + columnWidth + edge
            else -> columnStart + columnWidth + columnStart
        }

        // The grid comes with a later story. Until then the plain list stands in its place.
        Box(Modifier.testTag("screen:live_grid").fillMaxSize().padding(start = listStart, end = edge, top = if (isNarrow) TopicsTop else HeaderTop)) {
            list(Modifier)
        }
        val region: @Composable (Modifier) -> Unit = { RegionButton(state, onChooseScope, onEditRegions, it) }
        if (isNarrow) {
            Row(Modifier.padding(start = edge, top = HeaderTop, end = edge), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(Modifier.testTag("screen:live_topics")) { region(Modifier.widthIn(max = 184.dp)) }
                AppButton(listName(state.list), { topicsOpen = true }, Modifier.testTag("topics"), icon = AppIcons.Expand)
            }
            if (topicsOpen) {
                OpenTopics(state, rail = if (sideways) RailWidth else 0.dp, onOpen = { onOpen(it); topicsOpen = false }) { topicsOpen = false }
            }
        } else {
            Box(Modifier.testTag("screen:live_topics").width(listStart).fillMaxHeight()) {
                Box(Modifier.padding(start = edge, top = HeaderTop)) { region(Modifier.widthIn(max = columnWidth)) }
                Topics(state, onOpen, Modifier.padding(start = columnStart, top = TopicsTop).width(columnWidth))
            }
        }
    }
}

/** The topics of the region, with a line between two groups. The one of the open list is marked. */
@Composable
private fun Topics(state: LiveTvState, onOpen: (ChannelList) -> Unit, modifier: Modifier) {
    val open = state.list.shortName
    Column(modifier.fillMaxHeight().verticalScroll(rememberScrollState()).padding(bottom = 16.dp)) {
        state.topics.forEachIndexed { index, topic ->
            val before = state.topics.getOrNull(index - 1)
            if (before != null && before.list.group != topic.list.group) {
                Box(Modifier.fillMaxWidth().height(16.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.fillMaxWidth().height(1.dp).background(AppColors.Border.copy(alpha = 0.7f)))
                }
            }
            val name = topic.list.shortName
            key(name) {
                MenuRow(listName(topic.list), selected = name == open, onClick = { onOpen(topic.list) }, Modifier.testTag("topic_$name"))
            }
        }
    }
}

/**
 * The topics over the list, of frame P5b. A tap beside them or Back closes them. A window of its own, so that they also lie
 * over the small picture and the bottom bar.
 */
@Composable
private fun OpenTopics(state: LiveTvState, rail: Dp, onOpen: (ChannelList) -> Unit, onClose: () -> Unit) {
    Popup(popupPositionProvider = WholeWindow, onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        Box(Modifier.testTag("screen:live_topics_open").fillMaxSize()) {
            val back = stringResource(R.string.common_back)
            Box(
                Modifier.testTag("beside").fillMaxSize().background(AppColors.Background.copy(alpha = 0.7f))
                    .clickable(onClick = onClose).semantics { contentDescription = back },
            )
            Box(
                Modifier.windowInsetsPadding(WindowInsets.safeDrawing).padding(start = rail).testTag("panel").width(272.dp).fillMaxHeight()
                    // Takes the touches between the rows, which would otherwise close the topics.
                    .background(AppColors.Raised).pointerInput(Unit) {},
            ) {
                Topics(state, onOpen, Modifier.padding(start = 16.dp, top = 16.dp).width(240.dp))
            }
        }
    }
}

private object WholeWindow : PopupPositionProvider {
    override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize) =
        IntOffset.Zero
}

/** The button for the region, with the menu of frame T1g below it. */
@Composable
private fun RegionButton(state: LiveTvState, onChoose: (ScopeChoice) -> Unit, onEdit: (() -> Unit)?, modifier: Modifier) {
    var isOpen by remember { mutableStateOf(false) }
    Box {
        AppButton(scopeName(state.scope), { isOpen = true }, modifier.testTag("region"), icon = AppIcons.Expand)
        DropdownMenu(
            expanded = isOpen,
            onDismissRequest = { isOpen = false },
            modifier = Modifier.testTag("menu").width(304.dp),
            offset = DpOffset(0.dp, 8.dp),
            shape = RoundedCornerShape(8.dp),
            containerColor = AppColors.High,
        ) {
            Column(Modifier.testTag("screen:live_regions")) {
                val inMenu = Modifier.padding(horizontal = 8.dp)
                regionsInOrder(state.scopes).forEachIndexed { index, scope ->
                    val choice = ScopeChoice.One(scope)
                    MenuRow(
                        scopeName(choice), selected = choice == state.scope,
                        onClick = { isOpen = false; onChoose(choice) },
                        inMenu.testTag("region_${index + 1}"),
                        value = scopeKind(scope), isMarked = true,
                    )
                }
                if (onEdit != null) {
                    MenuRow(
                        stringResource(R.string.live_edit_regions), selected = false,
                        onClick = { isOpen = false; onEdit() },
                        inMenu.testTag("edit_regions"),
                    )
                }
            }
        }
    }
}

/**
 * A row of the topics or of the regions. It grows with a text that is too long for one line.
 *
 * @param isMarked a selected row has a check mark, as in the menu of the regions, instead of a box around it
 */
@Composable
private fun MenuRow(label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier, value: String? = null, isMarked: Boolean = false) {
    Row(
        modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected && !isMarked) AppColors.High else Color.Transparent)
            .selectable(selected = selected, onClick = onClick, role = Role.Button)
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = AppColors.Text, style = AppText.Row)
        if (value != null) Text(value, color = AppColors.SecondText, style = AppText.Label, maxLines = 1)
        if (selected && isMarked) Icon(AppIcons.Check, contentDescription = null, Modifier.size(24.dp), tint = AppColors.Text)
    }
}
