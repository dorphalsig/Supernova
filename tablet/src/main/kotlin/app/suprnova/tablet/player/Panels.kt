package app.suprnova.tablet.player

import androidx.compose.runtime.Composable
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.storage.OpenList
import app.suprnova.tablet.frame.NotBuilt

/** Info bar, channel list, options and problems of the player, a later story. */
@Composable
fun PlayerPanels(model: PlayerViewModel, onSchedule: (TitleId, OpenList) -> Unit, onCheckLogin: () -> Unit, onBack: () -> Unit) {
    NotBuilt()
}
