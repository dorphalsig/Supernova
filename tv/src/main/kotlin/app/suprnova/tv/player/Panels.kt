package app.suprnova.tv.player

import androidx.compose.runtime.Composable
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.storage.OpenList

/** Info bar, channel list, options and problems. [PlayerScreen] calls it with the feature PLAYER_PANELS and then draws no problem itself. */
@Composable
fun PlayerPanels(model: PlayerViewModel, onSchedule: (TitleId, OpenList) -> Unit, onCheckLogin: () -> Unit, onBack: () -> Unit) {
}
