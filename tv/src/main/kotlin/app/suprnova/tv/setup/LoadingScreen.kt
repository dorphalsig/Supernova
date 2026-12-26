package app.suprnova.tv.setup

import android.icu.text.ListFormatter
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.LoadingState
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText

private val WIDTH = 480.dp

/** The first load: a line for each part of the catalog, the way to Live TV and the notice about pictures. */
@Composable
fun LoadingScreen(model: LoadingViewModel, onLiveTv: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val start = remember { FocusRequester() }
    val retry = remember { FocusRequester() }
    val failed = CatalogPart.entries.filter { state.parts[it] is PartState.Failed }
    var focused by remember { mutableStateOf(false) }

    // The button takes the focus when it appears.
    LaunchedEffect(state.canStart) { if (state.canStart) start.requestFocus() }
    // A Retry button that had the focus is gone, or the first one appeared.
    LaunchedEffect(failed) {
        if (!focused) {
            if (state.canStart) start.requestFocus() else if (failed.isNotEmpty()) retry.requestFocus()
        }
    }

    Box(Modifier.testTag("screen:loading").fillMaxSize().onFocusChanged { focused = it.hasFocus }) {
        Column(Modifier.offset(x = 240.dp).width(WIDTH).verticalScroll(rememberScrollState()).padding(top = 32.dp, bottom = 16.dp)) {
            Text(stringResource(R.string.loading_title), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
            Spacer(Modifier.height(18.dp))
            CatalogPart.entries.filter { it in state.parts }.forEachIndexed { index, part ->
                if (index > 0) Spacer(Modifier.height(22.dp))
                val focus = if (part == failed.firstOrNull()) Modifier.focusRequester(retry) else Modifier
                Line(part, state.parts.getValue(part), { model.retry(part) }, focus)
            }
            if (state.canStart) {
                Spacer(Modifier.height(46.dp))
                AppButton(
                    stringResource(R.string.loading_start),
                    onClick = {
                        model.startLiveTv()
                        onLiveTv()
                    },
                    modifier = Modifier.testTag("start_live_tv").focusRequester(start), icon = SetupIcons.Live,
                )
                Note(state)
            }
            if (state.pictureHosts.isNotEmpty()) PictureNotice(state.pictureHosts)
        }
    }
}

@Composable
private fun Line(part: CatalogPart, state: PartState, onRetry: () -> Unit, focus: Modifier) {
    val (name, tag) = when (part) {
        CatalogPart.CHANNELS -> R.string.loading_channels to "line_channels"
        CatalogPart.MOVIES -> R.string.loading_movies to "line_movies"
        CatalogPart.SERIES -> R.string.loading_series to "line_series"
        CatalogPart.GUIDE -> R.string.loading_guide to "line_guide"
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(name), Modifier.testTag(tag), style = AppText.Row.copy(lineHeight = AppText.Label.lineHeight), color = AppColors.Text)
        Spacer(Modifier.width(16.dp))
        Text(status(part, state), Modifier.weight(1f), style = AppText.Body, color = AppColors.SecondText, textAlign = TextAlign.End)
        if (state is PartState.Failed) {
            Spacer(Modifier.width(12.dp))
            AppButton(stringResource(R.string.common_retry), onRetry, Modifier.testTag("retry").then(focus))
        }
    }
    Spacer(Modifier.height(8.dp))
    Bar(state)
}

/** The status of a line. A part that loads says how much is stored, as soon as anything is. */
@Composable
private fun status(part: CatalogPart, state: PartState): String {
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

/** Full when the part is done. While it loads, a piece moves along, because nobody knows how much is still to come. */
@Composable
private fun Bar(state: PartState) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(AppColors.Focus.copy(alpha = 0.3f))) {
        if (state == PartState.Done) Box(Modifier.fillMaxSize().background(AppColors.Accent))
        if (state is PartState.Loading) MovingPiece()
    }
}

@Composable
private fun MovingPiece() {
    val piece = WIDTH * 0.4f
    // From the left edge to the right edge and back.
    val place by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1_500, easing = LinearEasing), RepeatMode.Reverse))
    Box(Modifier.offset { IntOffset(((WIDTH - piece) * place).roundToPx(), 0) }.width(piece).height(4.dp).background(AppColors.Accent))
}

@Composable
private fun Note(state: LoadingState) {
    Spacer(Modifier.height(12.dp))
    Text(
        stringResource(if (state.waitsForPlayback) R.string.loading_playback_note else R.string.loading_start_note),
        style = AppText.Small, color = AppColors.SecondText,
    )
}

@Composable
private fun PictureNotice(hosts: List<String>) {
    val names = ListFormatter.getInstance(LocalConfiguration.current.locales[0]).format(hosts)
    Spacer(Modifier.height(16.dp))
    Box(
        Modifier.testTag("picture_notice").fillMaxWidth().background(AppColors.Raised, RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(pluralStringResource(R.plurals.loading_picture_notice, hosts.size, names), style = AppText.Small, color = AppColors.Text)
    }
}
