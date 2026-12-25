package app.suprnova.tv.live

import androidx.compose.runtime.Composable
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.storage.OpenList

@Composable
fun LiveTvScreen(
    model: LiveTvViewModel,
    features: Set<Feature>,
    onFullScreen: () -> Unit,
    onSchedule: (TitleId, OpenList) -> Unit,
    onLoading: () -> Unit,
    onMenu: () -> Unit,
    onEditRegions: () -> Unit,
    onLeaveApp: () -> Unit,
) {
}
