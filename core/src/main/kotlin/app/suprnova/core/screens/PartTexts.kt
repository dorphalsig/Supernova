package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState

// The line of one part of the catalog, on the loading screen and in the progress place of Home, on the TV and the tablet.

/** The name of a part of the catalog. */
@Composable
fun partName(part: CatalogPart): String = stringResource(
    when (part) {
        CatalogPart.CHANNELS -> R.string.loading_channels
        CatalogPart.MOVIES -> R.string.loading_movies
        CatalogPart.SERIES -> R.string.loading_series
        CatalogPart.GUIDE -> R.string.loading_guide
    },
)

/** The status of a part. A part that loads says how much is stored, as soon as anything is. */
@Composable
fun partText(part: CatalogPart, state: PartState): String {
    if (state !is PartState.Loading || state.stored == 0) return stringResource(statusText(state))
    val soFar = when (part) {
        CatalogPart.CHANNELS -> R.plurals.loading_channels_so_far
        CatalogPart.MOVIES -> R.plurals.loading_movies_so_far
        CatalogPart.SERIES -> R.plurals.loading_series_so_far
        CatalogPart.GUIDE -> R.plurals.loading_guide_so_far
    }
    return pluralStringResource(soFar, state.stored, numberText(state.stored))
}

private fun statusText(state: PartState): Int = when (state) {
    PartState.Waiting -> R.string.loading_waiting
    PartState.WaitingForPlayback -> R.string.loading_waiting_playback
    is PartState.Loading -> R.string.common_loading
    PartState.Done -> R.string.loading_done
    is PartState.Failed -> problemText(state.problem)
}
