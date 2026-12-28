package app.suprnova.tablet.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.textOf
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.pin.NumberPad
import app.suprnova.tablet.pin.PIN_LENGTH
import app.suprnova.tablet.pin.PadKey
import app.suprnova.tablet.pin.PinBoxes
import app.suprnova.tablet.pin.pathIcon

private val Lock by lazy {
    pathIcon("lock", 24f, "M5.5 22C4.7 22 4 21.3 4 20.5V9.65C4 8.85 4.7 8.15 5.5 8.15H7.25V5.75C7.25 3.1 9.35 1 12 1S16.75 3.1 16.75 5.75V8.15H18.5C19.3 8.15 20 8.85 20 9.65V20.5C20 21.3 19.3 22 18.5 22ZM8.75 8.15H15.25V5.75C15.25 3.95 13.8 2.5 12 2.5S8.75 3.95 8.75 5.75Z")
}

/** The narrowest screen on which the number pad stands beside the text, as in the frames. Below, it stands under it. */
private val SIDE_BY_SIDE = 740.dp

/** The two PIN entries of the setup, frames T13c, T13d and T13g. */
@Composable
internal fun ChoosePin(model: SetupViewModel, state: SetupState.ChoosePin) {
    // Back from the first entry stays there, because the account is saved.
    BackHandler { model.back() }
    var digits by remember(state.repeat) { mutableStateOf("") }
    fun add(digit: Int) {
        digits += digit.toString()
        if (digits.length == PIN_LENGTH) {
            val pin = digits
            digits = ""
            model.enterPin(pin)
        }
    }
    val back = stringResource(R.string.common_back)
    val pad: @Composable (Modifier) -> Unit = { modifier ->
        NumberPad(
            onDigit = ::add, onDelete = { digits = digits.dropLast(1) }, modifier = modifier,
            extra = if (state.repeat) PadKey(back, "key_back", model::back) else null,
        )
    }
    val screen = if (state.repeat) "setup_pin_repeat" else "setup_pin"
    BoxWithConstraints(Modifier.testTag("screen:$screen").fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val middle = maxWidth / 2
        if (maxWidth >= SIDE_BY_SIDE) {
            // The places of the frames, measured from the middle of the screen.
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Entry(state, digits, Modifier.padding(start = middle - 370.dp, top = 258.dp, bottom = 16.dp).width(360.dp))
                pad(Modifier.padding(start = middle + 90.dp, top = 202.dp, bottom = 16.dp))
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Entry(state, digits, Modifier.widthIn(max = 360.dp).fillMaxWidth())
                Spacer(Modifier.height(32.dp))
                pad(Modifier)
            }
        }
    }
}

/** The lock, the texts, the boxes and the message of one entry. */
@Composable
private fun Entry(state: SetupState.ChoosePin, digits: String, modifier: Modifier) {
    Column(modifier) {
        Icon(Lock, contentDescription = null, Modifier.size(56.dp), tint = AppColors.Text)
        Spacer(Modifier.height(32.dp))
        Text(
            stringResource(if (state.repeat) R.string.setup_repeat_pin_title else R.string.setup_choose_pin_title),
            Modifier.testTag("title").fillMaxWidth(), style = AppText.Title, color = AppColors.Text,
        )
        Spacer(Modifier.height(2.dp))
        Text(
            stringResource(if (state.repeat) R.string.setup_repeat_pin_text else R.string.setup_choose_pin_text),
            style = AppText.Body, color = AppColors.SecondText,
        )
        Spacer(Modifier.height(38.dp))
        PinBoxes(digits.length)
        val message = state.message?.let { textOf(it) }
            ?: if (state.didNotMatch && digits.isEmpty()) stringResource(R.string.setup_pins_differ) else null
        if (message != null) {
            Spacer(Modifier.height(12.dp))
            Text(message, Modifier.testTag("message").fillMaxWidth(), style = AppText.Body, color = AppColors.Error)
        }
    }
}
