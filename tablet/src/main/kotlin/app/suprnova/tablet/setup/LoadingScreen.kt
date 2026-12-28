package app.suprnova.tablet.setup

import android.icu.text.ListFormatter
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.screens.LoadingState
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.pin.pathIcon

private val WIDTH = 560.dp

private val Live by lazy {
    pathIcon("live", 22f, "M3.2 17.42C2.45 17.42 1.83 16.8 1.83 16.04V4.13C1.83 3.36 2.45 2.75 3.2 2.75H18.8C19.55 2.75 20.17 3.36 20.17 4.13" +
        "V16.04C20.17 16.8 19.55 17.42 18.8 17.42H14.44V18.56C14.44 18.96 14.13 19.25 13.75 19.25H8.25C7.86 19.25 7.56 18.96 7.56 18.56V17.42Z" +
        "M9.83 13.31L13.98 10.66C14.4 10.38 14.4 9.79 13.98 9.51L9.83 6.85C9.4 6.6 8.78 6.83 8.78 7.45V12.72C8.78 13.34 9.4 13.6 9.83 13.31Z")
}

/** The first load, frames T14 and T14b: a line for each part of the catalog, the way to Live TV and the notice about pictures. */
@Composable
fun LoadingScreen(model: LoadingViewModel, onLiveTv: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    Box(
        Modifier.testTag("screen:loading").fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = Alignment.TopCenter,
    ) {
        // A narrower screen than the column makes it narrower, and the bars with it.
        BoxWithConstraints(Modifier.verticalScroll(rememberScrollState()).widthIn(max = WIDTH).fillMaxWidth()) {
            val width = maxWidth
            Column(Modifier.padding(top = 112.dp, bottom = 16.dp)) {
                Text(stringResource(R.string.loading_title), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
                Spacer(Modifier.height(30.dp))
                CatalogPart.entries.filter { it in state.parts }.forEachIndexed { index, part ->
                    if (index > 0) Spacer(Modifier.height(30.dp))
                    Line(part, state.parts.getValue(part), width) { model.retry(part) }
                }
                if (state.canStart) {
                    Spacer(Modifier.height(48.dp))
                    AppButton(
                        stringResource(R.string.loading_start),
                        onClick = {
                            model.startLiveTv()
                            onLiveTv()
                        },
                        modifier = Modifier.testTag("start_live_tv"), icon = Live, primary = true,
                    )
                    Note(state)
                }
                if (state.pictureHosts.isNotEmpty()) PictureNotice(state.pictureHosts)
            }
        }
    }
}

@Composable
private fun Line(part: CatalogPart, state: PartState, width: Dp, onRetry: () -> Unit) {
    val (name, tag) = when (part) {
        CatalogPart.CHANNELS -> R.string.loading_channels to "line_channels"
        CatalogPart.MOVIES -> R.string.loading_movies to "line_movies"
        CatalogPart.SERIES -> R.string.loading_series to "line_series"
        CatalogPart.GUIDE -> R.string.loading_guide to "line_guide"
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(name), Modifier.testTag(tag), style = AppText.Row, color = AppColors.Text)
        Spacer(Modifier.width(16.dp))
        Text(
            status(part, state), Modifier.weight(1f), style = AppText.Body.copy(lineHeight = AppText.Row.lineHeight),
            color = AppColors.SecondText, textAlign = TextAlign.End,
        )
        if (state is PartState.Failed) {
            Spacer(Modifier.width(12.dp))
            AppButton(stringResource(R.string.common_retry), onRetry, Modifier.testTag("retry"))
        }
    }
    Spacer(Modifier.height(14.dp))
    Bar(state, width)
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
private fun Bar(state: PartState, width: Dp) {
    Box(Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(AppColors.Focus.copy(alpha = 0.3f))) {
        if (state == PartState.Done) Box(Modifier.fillMaxSize().background(AppColors.Accent))
        if (state is PartState.Loading) MovingPiece(width)
    }
}

@Composable
private fun MovingPiece(width: Dp) {
    val piece = width * 0.4f
    // From the left edge to the right edge and back.
    val place by rememberInfiniteTransition().animateFloat(0f, 1f, infiniteRepeatable(tween(1_500, easing = LinearEasing), RepeatMode.Reverse))
    Box(Modifier.offset { IntOffset(((width - piece) * place).roundToPx(), 0) }.width(piece).height(4.dp).background(AppColors.Accent))
}

@Composable
private fun Note(state: LoadingState) {
    Spacer(Modifier.height(18.dp))
    Text(
        stringResource(if (state.waitsForPlayback) R.string.loading_playback_note else R.string.loading_start_note),
        style = AppText.Small, color = AppColors.SecondText,
    )
}

@Composable
private fun PictureNotice(hosts: List<String>) {
    val names = ListFormatter.getInstance(LocalConfiguration.current.locales[0]).format(hosts)
    Spacer(Modifier.height(24.dp))
    Box(
        Modifier.testTag("picture_notice").fillMaxWidth().background(AppColors.Raised, RoundedCornerShape(8.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text(pluralStringResource(R.plurals.loading_picture_notice, hosts.size, names), style = AppText.Small, color = AppColors.Text)
    }
}
