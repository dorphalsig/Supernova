package app.suprnova.tablet.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.storage.ChannelList
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText

/** Home on the tablet. So far it has only its title; the rows come with the next step of S54. */
@Composable
fun HomeScreen(
    model: HomeViewModel, onPlayer: () -> Unit, onTopic: (ChannelList) -> Unit, onMovie: (MovieId) -> Unit,
    onLoading: () -> Unit, onMenu: () -> Unit, onLeaveApp: () -> Unit,
) {
    LaunchedEffect(model) { model.playerOpens.collect { onPlayer() } }
    BackHandler { onLeaveApp() }
    Box(Modifier.testTag("screen:home").fillMaxSize()) {
        Text(stringResource(R.string.common_home), Modifier.padding(start = 24.dp, top = 16.dp).testTag("title"), color = AppColors.Text, style = AppText.Title)
    }
}
