package app.suprnova.tv.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text

/**
 * A panel at the right edge over the rest of the screen, such as the regions of Live TV. Back closes it.
 *
 * @param tag the name of the screen that the panel is
 * @param focus gets the focus when the panel opens. One of the [rows] carries it.
 * @param first the number of that row, counted from 0. The list begins so that it is in sight.
 * @param modifier for the panel itself, for example for a key that closes it
 */
@Composable
internal fun SidePanel(
    tag: String, title: String, focus: FocusRequester, first: Int, onClose: () -> Unit,
    modifier: Modifier = Modifier, rows: LazyListScope.() -> Unit,
) {
    // A window of its own lies over everything that the frame of the app draws above the screen.
    Popup(onDismissRequest = onClose, properties = PopupProperties(focusable = true)) {
        Box(Modifier.fillMaxSize().background(AppColors.Background.copy(alpha = 0.7f)).testTag("screen:$tag")) {
            Column(modifier.align(Alignment.TopEnd).testTag("panel").width(388.dp).fillMaxHeight().background(AppColors.Background)) {
                Text(
                    title, Modifier.padding(start = 32.dp, end = 48.dp, top = 32.dp, bottom = 6.dp).testTag("title"),
                    color = AppColors.Text, style = AppText.Title,
                )
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = rememberLazyListState(initialFirstVisibleItemIndex = (first - 1).coerceAtLeast(0)),
                    contentPadding = PaddingValues(start = 32.dp, end = 48.dp, top = 12.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    content = rows,
                )
                // In here, because the rows exist only now.
                LaunchedEffect(Unit) { focus.requestFocus() }
            }
        }
    }
}

/** A row of a menu or of a side panel. It grows with a text that is too long for one line. [modifier] gives its width and its test tag. */
@Composable
internal fun MenuRow(
    label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier,
    height: Dp = 48.dp, padding: Dp = 16.dp, value: String? = null, checked: Boolean = false, muted: Boolean = false,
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
            // A muted row is grey, except on the white of the focus.
            val own = LocalContentColor.current
            Text(label, Modifier.weight(1f), style = AppText.Row, color = if (muted && own != AppColors.OnFocus) AppColors.SecondText else own)
            if (value != null) {
                // Grey, except on the white of the focus.
                val content = LocalContentColor.current
                Text(value, style = AppText.Label, color = if (content == AppColors.OnFocus) content else AppColors.SecondText, maxLines = 1)
            }
            if (checked) {
                // The chosen row of a choice, which is also filled, has a colored check mark.
                val accent = selected && own != AppColors.OnFocus
                Icon(AppIcons.Check, contentDescription = null, Modifier.size(24.dp), tint = if (accent) AppColors.Accent else own)
            }
        }
    }
}
