package app.suprnova.tv.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocal
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.Page

/** How many parts of the screen ask for the closed menu at the left edge. */
internal class MenuRail {
    var requests by mutableIntStateOf(0)
}

internal val LocalMenuRail = staticCompositionLocalOf { MenuRail() }

/**
 * Shows the closed side menu at the left edge, as long as the caller is on the screen. A screen calls it where its Figma frame
 * has the menu, and keeps the left 96 dp free. The frame draws the menu, and `onMenu` opens it.
 */
@Composable
fun ShowMenuRail() {
    val rail = LocalMenuRail.current
    DisposableEffect(rail) {
        rail.requests++
        onDispose { rail.requests-- }
    }
}

/** The side menu of a page: there while it is open or a part of the screen shows [ShowMenuRail]. */
@Composable
internal fun MainMenu(
    rail: MenuRail,
    open: Boolean,
    withSettings: Boolean,
    page: String,
    onHome: () -> Unit,
    onLiveTv: () -> Unit,
    onMovies: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
) {
    if (open || rail.requests > 0) SideMenu(open, withSettings, page, onHome, onLiveTv, onMovies, onSettings, onClose)
}

/**
 * The side menu of Home, Live TV and Movies: open with the focus on the entry of [page], or closed as a rail that cannot take
 * the focus. It has the tag `side_menu`, its entries `menu_home`, `menu_live_tv`, `menu_movies` and `menu_settings`, and the
 * open menu also `screen:live_menu`.
 */
@Composable
internal fun SideMenu(
    open: Boolean,
    withSettings: Boolean,
    page: String,
    onHome: () -> Unit,
    onLiveTv: () -> Unit,
    onMovies: () -> Unit,
    onSettings: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val activeFocus = remember { FocusRequester() }
    LaunchedEffect(open) { if (open) activeFocus.requestFocus() }
    val container = if (open) {
        Modifier.width(300.dp).background(AppColors.Raised)
            .keepsFocus()
            .focusGroup()
            .onPreviewKeyEvent {
                // Right closes the menu.
                if (it.key != Key.DirectionRight) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) onClose()
                true
            }
    } else {
        Modifier.width(96.dp)
    }
    Box(modifier.testTag("side_menu").then(container).fillMaxHeight()) {
        @Composable
        fun Entry(active: Boolean, onClick: () -> Unit, icon: ImageVector, label: String, tag: String, at: Modifier) {
            val focus = if (active) Modifier.focusRequester(activeFocus) else Modifier
            if (open) {
                Surface(
                    onClick = onClick,
                    modifier = at.padding(start = 32.dp).testTag(tag).then(focus).size(256.dp, 48.dp),
                    shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(24.dp)),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
                    colors = ClickableSurfaceDefaults.colors(
                        containerColor = Color.Transparent,
                        contentColor = AppColors.Text,
                        focusedContainerColor = AppColors.Focus,
                        focusedContentColor = AppColors.OnFocus,
                    ),
                ) {
                    Row(Modifier.size(256.dp, 48.dp).padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(icon, contentDescription = null, Modifier.size(24.dp))
                        Text(label, Modifier.padding(start = 8.dp), style = AppText.Row, maxLines = 1)
                    }
                }
            } else {
                Box(
                    at.padding(start = 32.dp).testTag(tag).size(56.dp, 48.dp)
                        .background(if (active) AppColors.High else Color.Transparent, RoundedCornerShape(24.dp))
                        .semantics { contentDescription = label },
                ) {
                    Icon(
                        icon, contentDescription = null, Modifier.padding(start = 16.dp, top = 12.dp).size(24.dp),
                        tint = AppColors.Text.copy(alpha = if (active) 1f else 0.4f),
                    )
                }
            }
        }
        // A box of its own for the tag of the screen: Compose keeps only the first tag of an element.
        Box(if (open) Modifier.testTag("screen:live_menu").fillMaxSize() else Modifier) {
            Entry(page == Page.HOME, onHome, AppIcons.Home, stringResource(R.string.common_home), "menu_home", Modifier.offset(y = 168.dp))
            Entry(page == Page.LIVE_TV, onLiveTv, AppIcons.Broadcast, stringResource(R.string.common_live_tv), "menu_live_tv", Modifier.offset(y = 216.dp))
            Entry(page == Page.MOVIES, onMovies, AppIcons.Movie, stringResource(R.string.common_movies), "menu_movies", Modifier.offset(y = 264.dp))
            if (withSettings) {
                Entry(false, onSettings, AppIcons.Settings, stringResource(R.string.common_settings), "menu_settings", Modifier.offset(y = 472.dp))
            }
        }
    }
}
