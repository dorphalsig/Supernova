package app.suprnova.tv.setup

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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.progressSemantics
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Feature
import app.suprnova.core.screens.LoadingState
import app.suprnova.core.screens.hasLoginProblem
import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.loadedShare
import app.suprnova.core.screens.loadingText
import app.suprnova.core.screens.partName
import app.suprnova.core.sync.CatalogPart
import app.suprnova.core.sync.PartState
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.CheckLoginButton

private val WIDTH = 480.dp

/** The first load: a line for each part of the catalog and the way to Live TV. */
@Composable
fun LoadingScreen(model: LoadingViewModel, features: Set<Feature>, onLiveTv: () -> Unit, onCheckLogin: () -> Unit) {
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
            if (Feature.SETTINGS in features && hasLoginProblem(state.parts)) {
                Spacer(Modifier.height(22.dp))
                CheckLoginButton(onCheckLogin)
            }
            if (state.canStart) {
                Spacer(Modifier.height(46.dp))
                AppButton(
                    stringResource(R.string.loading_start),
                    onClick = onLiveTv,
                    modifier = Modifier.testTag("start_live_tv").focusRequester(start), icon = SetupIcons.Live,
                )
                Note(state)
            }
        }
    }
}

@Composable
private fun Line(part: CatalogPart, state: PartState, onRetry: () -> Unit, focus: Modifier) {
    val tag = when (part) {
        CatalogPart.CHANNELS -> "line_channels"
        CatalogPart.MOVIES -> "line_movies"
        CatalogPart.SERIES -> "line_series"
        CatalogPart.GUIDE -> "line_guide"
    }
    Row(Modifier.fillMaxWidth().heightIn(min = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(partName(part), Modifier.testTag(tag), style = AppText.Row.copy(lineHeight = AppText.Label.lineHeight), color = AppColors.Text)
        Spacer(Modifier.width(16.dp))
        Text(loadingText(part, state), Modifier.weight(1f), style = AppText.Body, color = AppColors.SecondText, textAlign = TextAlign.End)
        if (state is PartState.Failed) {
            Spacer(Modifier.width(12.dp))
            AppButton(stringResource(R.string.common_retry), onRetry, Modifier.testTag("retry").then(focus))
        }
    }
    Spacer(Modifier.height(8.dp))
    Bar(state)
}

/** Filled as far as the part is stored. A piece moves along while nobody knows how much is still to come. */
@Composable
private fun Bar(state: PartState) {
    val share = loadedShare(state)
    val progress = when {
        share != null -> Modifier.progressSemantics(share)
        state is PartState.Loading -> Modifier.progressSemantics()
        else -> Modifier
    }
    ProgressTrack(share, progress) {
        if (share == null && state is PartState.Loading) MovingPiece()
    }
}

/** A thin bar, filled up to [share]. [content] draws over it. */
@Composable
internal fun ProgressTrack(share: Float?, modifier: Modifier, content: @Composable () -> Unit = {}) {
    Box(modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)).background(AppColors.Focus.copy(alpha = 0.3f))) {
        if (share != null) Box(Modifier.fillMaxWidth(share).fillMaxHeight().background(AppColors.Accent))
        content()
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
