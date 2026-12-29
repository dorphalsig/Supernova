package app.suprnova.tablet.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import app.suprnova.core.R

internal val RailWidth = 96.dp
internal val BarHeight = 88.dp

/**
 * The main navigation around Live TV, Movies and Settings: the rail of frame 38:2519 sideways, a bar at the bottom upright. [content] keeps
 * its place in the tree when the tablet turns, so it loses nothing. Settings is there only with [withSettings].
 */
@Composable
internal fun MainNavigation(
    onMoviesPage: Boolean,
    withSettings: Boolean,
    onLiveTv: () -> Unit,
    onMovies: () -> Unit,
    onSettings: () -> Unit,
    onSettingsPage: Boolean = false,
    // Settings leaves the keyboard to its form, so that the menu stays in its place.
    insets: WindowInsets = WindowInsets.safeDrawing,
    content: @Composable () -> Unit,
) {
    val onLiveTvPage = !onMoviesPage && !onSettingsPage
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(insets)) {
        val sideways = maxWidth > maxHeight
        Box(Modifier.fillMaxSize().padding(start = if (sideways) RailWidth else 0.dp, bottom = if (sideways) 0.dp else BarHeight)) {
            content()
        }
        val liveTv = stringResource(R.string.common_live_tv)
        val movies = stringResource(R.string.common_movies)
        val settings = stringResource(R.string.common_settings)
        if (sideways) {
            Box(Modifier.testTag("rail").width(RailWidth).fillMaxHeight()) {
                // A column, so that a name of two lines moves the next entry down.
                Column(Modifier.padding(top = 136.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Entry(AppIcons.LiveTv, liveTv, selected = onLiveTvPage, onLiveTv, Modifier.testTag("menu_live_tv").width(RailWidth))
                    Entry(AppIcons.Movie, movies, selected = onMoviesPage, onMovies, Modifier.testTag("menu_movies").width(RailWidth))
                }
                if (withSettings) {
                    Entry(
                        AppIcons.Settings, settings, selected = onSettingsPage, onSettings,
                        Modifier.align(Alignment.BottomStart).padding(bottom = 28.dp).testTag("menu_settings").width(RailWidth),
                    )
                }
            }
        } else {
            Row(
                Modifier.align(Alignment.BottomStart).testTag("bottom_bar").fillMaxWidth().height(BarHeight).background(AppColors.Raised)
                    // The entries of frame P1 stand a little above the middle.
                    .padding(bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Entry(AppIcons.LiveTv, liveTv, selected = onLiveTvPage, onLiveTv, Modifier.testTag("menu_live_tv").weight(1f))
                Entry(AppIcons.Movie, movies, selected = onMoviesPage, onMovies, Modifier.testTag("menu_movies").weight(1f))
                if (withSettings) Entry(AppIcons.Settings, settings, selected = onSettingsPage, onSettings, Modifier.testTag("menu_settings").weight(1f))
            }
        }
    }
}

@Composable
private fun Entry(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier) {
    val color = if (selected) AppColors.Text else AppColors.SecondText
    Column(
        modifier.heightIn(min = 56.dp).clickable(role = Role.Tab, onClick = onClick).semantics { this.selected = selected },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(56.dp, 32.dp).background(if (selected) AppColors.High else Color.Transparent, RoundedCornerShape(16.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(icon, contentDescription = null, Modifier.size(24.dp), tint = color)
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = color, style = AppText.Navigation, textAlign = TextAlign.Center)
    }
}
