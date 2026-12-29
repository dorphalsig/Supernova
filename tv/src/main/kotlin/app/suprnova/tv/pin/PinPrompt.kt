package app.suprnova.tv.pin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.NumberPad
import app.suprnova.tv.frame.PIN_LENGTH
import app.suprnova.tv.frame.PadKey
import app.suprnova.tv.frame.PinBoxes

/**
 * The PIN prompt before Settings and its wait, frames 09b, 09h and 22. [onCancel] is also called for Back. "Forgot PIN" and
 * the screens behind it come with S41.
 */
@Composable
fun PinPrompt(model: PinViewModel, onCorrect: () -> Unit, onCancel: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    fun cancel() {
        model.cancel()
        onCancel()
    }
    BackHandler { cancel() }
    val correct by rememberUpdatedState(onCorrect)
    LaunchedEffect(state == PinState.Correct) { if (state == PinState.Correct) correct() }

    val wait = state as? PinState.Wait
    // Not saved with the state of the activity, so that no digit is written there.
    var digits by remember(wait != null) { mutableStateOf("") }
    fun add(digit: Int) {
        digits += digit.toString()
        if (digits.length == PIN_LENGTH) {
            val pin = digits
            // The boxes are empty again while the PIN is tried, and after a wrong one.
            digits = ""
            model.enter(pin)
        }
    }
    Box(Modifier.testTag("screen:pin").fillMaxSize()) {
        Column(Modifier.padding(start = 108.dp, top = 176.dp).width(360.dp)) {
            Icon(AppIcons.Lock, contentDescription = null, Modifier.size(56.dp), tint = AppColors.Text)
            Spacer(Modifier.height(32.dp))
            Text(
                stringResource(if (wait != null) R.string.pin_wait_title else R.string.pin_enter_title),
                Modifier.testTag("title").fillMaxWidth(), style = AppText.Title, color = AppColors.Text,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                if (wait != null) stringResource(R.string.pin_wait_text, waitText(wait.seconds))
                else stringResource(R.string.pin_enter_for_settings),
                style = AppText.Body, color = if (wait != null) AppColors.Error else AppColors.SecondText,
            )
            Spacer(Modifier.height(38.dp))
            PinBoxes(digits.length)
            val message = when {
                state == PinState.Unreadable -> R.string.pin_unreadable
                (state as? PinState.Enter)?.wrong == true && digits.isEmpty() -> R.string.pin_wrong
                else -> null
            }
            if (message != null) {
                Spacer(Modifier.height(12.dp))
                Text(stringResource(message), Modifier.testTag("message").fillMaxWidth(), style = AppText.Body, color = AppColors.Error)
            }
        }
        NumberPad(
            onDigit = ::add, onDelete = { digits = digits.dropLast(1) }, modifier = Modifier.offset(568.dp, 120.dp),
            extra = PadKey(stringResource(R.string.common_cancel), "key_cancel", ::cancel), enabled = wait == null,
        )
    }
}

/** The time left of a wait, in minutes and seconds. */
@Composable
private fun waitText(seconds: Long): String {
    val rest = (seconds % 60).toInt()
    return stringResource(R.string.pin_wait_time, (seconds / 60).toInt(), rest / 10, rest % 10)
}
