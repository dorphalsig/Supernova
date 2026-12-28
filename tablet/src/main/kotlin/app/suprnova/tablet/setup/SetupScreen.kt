package app.suprnova.tablet.setup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.Tunables
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText

/** The setup: the notice about little memory, the login form and the two PIN entries. */
@Composable
fun SetupScreen(model: SetupViewModel, onFinished: () -> Unit) {
    when (val state = model.state.collectAsStateWithLifecycle().value) {
        SetupState.MemoryNotice -> MemoryNotice(model::continueAfterMemoryNotice)
        is SetupState.Form -> LoginForm(model, state)
        is SetupState.ChoosePin -> ChoosePin(model, state)
        SetupState.Finished -> LaunchedEffect(Unit) { onFinished() }
    }
}

/**
 * The one centered column of the setup screens. It scrolls, and it ends above the on-screen keyboard and the system bars,
 * so that the field in use stays visible.
 */
@Composable
internal fun SetupColumn(screen: String, modifier: Modifier = Modifier, center: Boolean = false, content: @Composable () -> Unit) {
    Box(
        Modifier.testTag("screen:$screen").fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        contentAlignment = if (center) Alignment.Center else Alignment.TopCenter,
    ) {
        Column(
            Modifier.verticalScroll(rememberScrollState()).widthIn(max = 560.dp).fillMaxWidth().then(modifier),
            verticalArrangement = Arrangement.Top,
        ) { content() }
    }
}

@Composable
private fun MemoryNotice(onContinue: () -> Unit) {
    val gigabyte = 1_024L * 1_024 * 1_024
    val needed = (Tunables.LOW_MEMORY + gigabyte - 1) / gigabyte
    SetupColumn("setup_notice", center = true) {
        Icon(AppIcons.Warning, contentDescription = null, Modifier.size(40.dp), tint = AppColors.Text)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_low_memory_title), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.setup_low_memory_text, numberText(needed)), Modifier.testTag("text"),
            style = AppText.Body, color = AppColors.SecondText,
        )
        Spacer(Modifier.height(20.dp))
        AppButton(stringResource(R.string.common_continue), onContinue, Modifier.testTag("continue"), AppIcons.Check, primary = true)
    }
}
