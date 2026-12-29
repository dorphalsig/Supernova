package app.suprnova.tv.home

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.MovieId
import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.storage.ChannelList
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.ShowMenuRail
import app.suprnova.tv.frame.onKey

/**
 * Home on the TV. So far it has only its title, which holds the focus, so that Left opens the menu; the rows come with the next
 * step of S54.
 */
@Composable
fun HomeScreen(
    model: HomeViewModel, onPlayer: () -> Unit, onTopic: (ChannelList) -> Unit, onMovie: (MovieId) -> Unit,
    onLoading: () -> Unit, onMenu: () -> Unit, onLeaveApp: () -> Unit,
) {
    LaunchedEffect(model) { model.playerOpens.collect { onPlayer() } }
    ShowMenuRail()
    BackHandler { onLeaveApp() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(Modifier.testTag("screen:home").fillMaxSize().onKey(Key.DirectionLeft, onMenu).focusRequester(focus).focusable()) {
        Text(stringResource(R.string.common_home), Modifier.offset(108.dp, 32.dp).testTag("title"), color = AppColors.Text, style = AppText.Title)
    }
}
