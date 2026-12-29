package app.suprnova.tablet.setup

import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import app.suprnova.core.R
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.textOf
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.pin.NumberPad
import app.suprnova.tablet.pin.PIN_LENGTH
import app.suprnova.tablet.pin.PinScreen
import app.suprnova.tablet.pin.PadKey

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
    PinScreen(
        screen = if (state.repeat) "screen:setup_pin_repeat" else "screen:setup_pin",
        title = stringResource(if (state.repeat) R.string.setup_repeat_pin_title else R.string.setup_choose_pin_title),
        text = stringResource(if (state.repeat) R.string.setup_repeat_pin_text else R.string.setup_choose_pin_text),
        textColor = AppColors.SecondText,
        entered = digits.length,
        message = state.message?.let { textOf(it) }
            ?: if (state.didNotMatch && digits.isEmpty()) stringResource(R.string.setup_pins_differ) else null,
        pad = pad,
    )
}
