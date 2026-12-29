package app.suprnova.tablet.pin

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import app.suprnova.core.R
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.textOf
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.AppTextField
import app.suprnova.tablet.setup.FormEnd
import app.suprnova.tablet.setup.SetupColumn

/**
 * The form of "Forgot PIN" that asks for the login of the saved account, frames T15, T15b and T15c. The view model keeps the
 * typed text, so it stays when the tablet is turned, and the password is in no saved state.
 */
@Composable
internal fun ProveOwnerForm(model: PinViewModel, form: PinState.ProveOwner) {
    val username = remember { FocusRequester() }
    val password = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val canSubmit = form.waitSeconds == null && !form.checking
    fun submit() {
        if (!canSubmit) return
        // Closes the keyboard, so that the result of the check can be seen.
        focus.clearFocus()
        model.submitLogin()
    }
    // A text about the two fields stands below the password, any other one has its own place.
    val message = form.message?.let { textOf(it) }
    val belowPassword = message.takeIf { form.password.marked }

    // The heights of the password with its label and of the message below. A field in use keeps them above the keyboard.
    var passwordHeight by remember { mutableIntStateOf(0) }
    var messageHeight by remember { mutableIntStateOf(0) }
    val gap = with(LocalDensity.current) { 10.dp.roundToPx() }

    SetupColumn("pin_login", Modifier.padding(top = 112.dp, bottom = 16.dp)) {
        Icon(Lock, contentDescription = null, Modifier.size(56.dp), tint = AppColors.Text)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.pin_forgot), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.pin_prove_text, form.accountName), Modifier.testTag("text"), style = AppText.Body,
            color = AppColors.SecondText,
        )
        Spacer(Modifier.height(24.dp))
        AppTextField(
            stringResource(R.string.common_username), form.username.text, model::setUsername, username,
            { password.requestFocus() }, Modifier.testTag("username"), marked = form.username.marked, enabled = !form.checking,
            reachBelow = { gap + passwordHeight + if (belowPassword == null && message != null) messageHeight else 0 },
        )
        Spacer(Modifier.height(10.dp))
        AppTextField(
            stringResource(R.string.common_password), form.password.text, model::setPassword, password, ::submit,
            Modifier.testTag("password").onSizeChanged { passwordHeight = it.height }, imeAction = ImeAction.Done,
            password = true, error = belowPassword, marked = form.password.marked, enabled = !form.checking,
            reachBelow = { if (belowPassword == null && message != null) messageHeight else 0 },
        )
        if (message != null && belowPassword == null) {
            Column(Modifier.onSizeChanged { messageHeight = it.height }) {
                Spacer(Modifier.height(12.dp))
                Text(
                    message, Modifier.testTag("message").fillMaxWidth().heightIn(min = 40.dp), style = AppText.Small,
                    color = AppColors.Error,
                )
            }
        }
        FormEnd(message = null, form.checking, gap = 20.dp) {
            val wait = form.waitSeconds
            AppButton(
                if (wait == null) stringResource(R.string.common_continue)
                else stringResource(R.string.pin_continue_wait, waitText(wait)),
                ::submit, Modifier.testTag("continue"), AppIcons.Check, primary = true, enabled = canSubmit,
            )
            AppButton(stringResource(R.string.common_cancel), model::back, Modifier.testTag("cancel"), AppIcons.Back)
        }
    }
}
