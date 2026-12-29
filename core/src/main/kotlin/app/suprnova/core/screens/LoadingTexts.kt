package app.suprnova.core.screens

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState

/** What the line of a part of the catalog says, the same on every screen that shows the progress of a load. */
@Composable
fun loadingText(part: CatalogPart, state: PartState): String = when {
    state !is PartState.Loading -> stringResource(plainText(state))
    state.sorting -> stringResource(R.string.loading_sorting)
    else -> countText(part, state)
}

/** How much of a part is stored, from 0 to 1, or null as long as nobody knows how much is still to come. */
fun loadedShare(state: PartState): Float? {
    if (state == PartState.Done) return 1f
    if (state !is PartState.Loading || state.sorting) return null
    val total = state.total?.takeIf { it > 0 } ?: return null
    return (state.stored.toFloat() / total).coerceIn(0f, 1f)
}

@Composable
private fun countText(part: CatalogPart, state: PartState.Loading): String {
    val total = state.total ?: 0
    return when {
        total > 0 -> pluralStringResource(ofTotal(part), total, numberText(state.stored), numberText(total))
        state.found > 0 -> pluralStringResource(found(part), state.found, numberText(state.found))
        state.stored > 0 -> pluralStringResource(soFar(part), state.stored, numberText(state.stored))
        else -> stringResource(R.string.common_loading)
    }
}

private fun ofTotal(part: CatalogPart): Int = when (part) {
    CatalogPart.CHANNELS -> R.plurals.loading_channels_of
    CatalogPart.MOVIES -> R.plurals.loading_movies_of
    CatalogPart.SERIES -> R.plurals.loading_series_of
    CatalogPart.GUIDE -> R.plurals.loading_guide_of
}

private fun found(part: CatalogPart): Int = when (part) {
    CatalogPart.CHANNELS -> R.plurals.loading_channels_found
    CatalogPart.MOVIES -> R.plurals.loading_movies_found
    CatalogPart.SERIES -> R.plurals.loading_series_found
    CatalogPart.GUIDE -> R.plurals.loading_guide_found
}

private fun soFar(part: CatalogPart): Int = when (part) {
    CatalogPart.CHANNELS -> R.plurals.loading_channels_so_far
    CatalogPart.MOVIES -> R.plurals.loading_movies_so_far
    CatalogPart.SERIES -> R.plurals.loading_series_so_far
    CatalogPart.GUIDE -> R.plurals.loading_guide_so_far
}

private fun plainText(state: PartState): Int = when (state) {
    PartState.Waiting -> R.string.loading_waiting
    PartState.WaitingForPlayback -> R.string.loading_waiting_playback
    is PartState.Loading -> R.string.common_loading
    PartState.Done -> R.string.loading_done
    is PartState.Failed -> when (state.problem) {
        SyncProblem.NO_ANSWER -> R.string.common_provider_not_answering
        SyncProblem.WRONG_LOGIN -> R.string.common_login_refused
        SyncProblem.EXPIRED -> R.string.common_account_expired
        SyncProblem.TOO_MANY_REQUESTS -> R.string.loading_too_many_requests
        SyncProblem.STORAGE_FULL -> R.string.loading_storage_full
        SyncProblem.LOGIN_UNREADABLE -> R.string.loading_login_unreadable
        else -> R.string.loading_part_failed
    }
}
