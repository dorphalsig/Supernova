package app.suprnova.tablet.live

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.ScreenStatus
import app.suprnova.core.storage.OpenList
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText

/**
 * Live TV on the tablet: the region, the topics and the list that the model opens. Until the grid is there, every list shows
 * as a plain list. Without channels it shows the layout of frame T1f. The frame draws the rail or the bottom bar around it.
 */
@Composable
fun LiveTvScreen(
    model: LiveTvViewModel, features: Set<Feature>, onFullScreen: () -> Unit, onSchedule: (TitleId, OpenList) -> Unit,
    onLoading: () -> Unit, onCheckLogin: () -> Unit, onMenu: () -> Unit, onEditRegions: () -> Unit, onLeaveApp: () -> Unit,
) {
    val state by model.state.collectAsStateWithLifecycle()
    // Without an open menu, sheet or list, Back leaves the app.
    BackHandler { onLeaveApp() }
    val browser: @Composable () -> Unit = {
        LiveBrowser(
            state, onChooseScope = model::chooseScope, onOpen = model::open,
            onEditRegions = onEditRegions.takeIf { Feature.SAVED_REGIONS in features },
        ) { modifier ->
            // The player opens through `playerOpens`, which the frame follows. So a tap only tells the model.
            PlainList(state, onWatch = { model.watch(it) }, onMore = model::showMore, modifier)
        }
    }
    when (state.status) {
        ScreenStatus.READY -> browser()
        ScreenStatus.STILL_LOADING_CATALOG -> NoChannels(isLoading = true, onLoading)
        ScreenStatus.EMPTY -> NoChannels(isLoading = false, onLoading)
        // The first page is on its way. A region without any topic stays here, so another one must be within reach.
        ScreenStatus.LOADING -> if (state.scopes.isNotEmpty()) browser()
    }
}

/** Frame T1f. A provider without channels has no progress to show. */
@Composable
private fun NoChannels(isLoading: Boolean, onLoading: () -> Unit) {
    Column(
        Modifier.testTag("screen:live_empty").fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 24.dp, top = 276.dp, end = 24.dp, bottom = 16.dp),
    ) {
        Icon(AppIcons.Clock, contentDescription = null, Modifier.size(40.dp), tint = AppColors.Text)
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(if (isLoading) R.string.live_still_loading else R.string.live_no_channels),
            Modifier.testTag("title").widthIn(max = 700.dp), color = AppColors.Text, style = AppText.Title,
        )
        if (isLoading) {
            Spacer(Modifier.height(24.dp))
            AppButton(
                stringResource(R.string.live_show_progress), onLoading, Modifier.testTag("show_progress"),
                icon = AppIcons.Download, primary = true,
            )
        }
    }
}
