package app.suprnova.tv.player

import androidx.compose.runtime.Composable
import app.suprnova.core.common.Feature
import app.suprnova.core.common.TitleId
import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.storage.OpenList

@Composable
fun PlayerScreen(model: PlayerViewModel, features: Set<Feature>, onSchedule: (TitleId, OpenList) -> Unit, onBack: () -> Unit) {
}
