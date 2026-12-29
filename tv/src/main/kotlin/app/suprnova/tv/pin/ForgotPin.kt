package app.suprnova.tv.pin

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.textOf
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.AppTextField
import app.suprnova.tv.setup.FormEnd

/**
 * The form of "Forgot PIN" that asks for the login of the saved account, frames 09c, 09d and 09e. It stands at the top, so
 * that the keyboard of the TV covers neither the fields nor the error below them.
 *
 * Every way of the focus is named, because a focused field counts only as its cursor: behind a long text a search would
 * pass the nearest button.
 */
@Composable
internal fun ProveOwnerForm(model: PinViewModel, form: PinState.ProveOwner) {
    val username = remember { FocusRequester() }
    val password = remember { FocusRequester() }
    val submit = remember { FocusRequester() }
    val cancel = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (!form.checking) username.requestFocus() }
    // The fields are off during the check, so the focus must not stay on one.
    LaunchedEffect(form.checking) { if (form.checking) submit.requestFocus() }
    // After a wrong login the focus is on the password, to type it again.
    LaunchedEffect(form.message) { if (form.message != null && form.password.marked) password.requestFocus() }
    // A text about the two fields stands below the password, any other one has its own place.
    val message = form.message?.let { textOf(it) }
    val belowPassword = message.takeIf { form.password.marked }

    Box(Modifier.testTag("screen:pin_login").fillMaxSize()) {
        Column(Modifier.padding(start = 108.dp, top = 120.dp).width(300.dp)) {
            Icon(AppIcons.Lock, contentDescription = null, Modifier.size(56.dp), tint = AppColors.Text)
            Spacer(Modifier.height(20.dp))
            Text(stringResource(R.string.pin_forgot), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.pin_prove_text, form.accountName), Modifier.testTag("text"), style = AppText.Body,
                color = AppColors.SecondText,
            )
        }
        Column(Modifier.offset(472.dp, 120.dp).width(440.dp)) {
            AppTextField(
                stringResource(R.string.common_username), form.username.text, model::setUsername,
                Modifier.testTag("username").focusRequester(username).ways(down = password),
                marked = form.username.marked, enabled = !form.checking,
            )
            Spacer(Modifier.height(12.dp))
            AppTextField(
                stringResource(R.string.common_password), form.password.text, model::setPassword,
                Modifier.testTag("password").focusRequester(password).ways(up = username, down = submit),
                password = true, error = belowPassword, marked = form.password.marked, enabled = !form.checking,
            )
            if (message != null && belowPassword == null) {
                Spacer(Modifier.height(16.dp))
                Text(
                    message, Modifier.testTag("message").fillMaxWidth().heightIn(min = 40.dp), style = AppText.Small,
                    color = AppColors.Error,
                )
            }
            FormEnd(message = null, form.checking, gap = 20.dp) {
                val wait = form.waitSeconds
                // Never turned off: a button that is off loses the look of the focus. The view model ignores the press.
                AppButton(
                    if (wait == null) stringResource(R.string.common_continue)
                    else stringResource(R.string.pin_continue_wait, waitText(wait)),
                    model::submitLogin,
                    Modifier.testTag("continue").focusRequester(submit).ways(up = password, right = cancel),
                    AppIcons.Check,
                )
                AppButton(
                    stringResource(R.string.common_cancel), model::back,
                    Modifier.testTag("cancel").focusRequester(cancel).ways(up = password, left = submit),
                    AppIcons.Back,
                )
            }
        }
    }
}

/** Where the arrow keys lead from a part of the form. A way without a part leads nowhere. */
private fun Modifier.ways(
    up: FocusRequester = FocusRequester.Cancel, down: FocusRequester = FocusRequester.Cancel,
    left: FocusRequester = FocusRequester.Cancel, right: FocusRequester = FocusRequester.Cancel,
) = focusProperties {
    this.up = up
    this.down = down
    this.left = left
    this.right = right
}
