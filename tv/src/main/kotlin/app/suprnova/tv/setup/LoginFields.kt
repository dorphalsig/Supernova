package app.suprnova.tv.setup

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Message
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.textOf
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.AppTextField

/*
 * The parts of the login form that the setup and Settings share.
 */

/** The text that the frames show in an empty address field. It is only drawn, the view model keeps the field empty. */
private const val ADDRESS_START = "http://"

/** A field or button of the login, so that each form can give it its own ways of the focus. */
internal sealed interface LoginPart {
    data class Address(val index: Int) : LoginPart
    data class Remove(val index: Int) : LoginPart
    data object AddAddress : LoginPart
    data object Username : LoginPart
    data object Password : LoginPart
}

/** The addresses, the username and the password of a login. [modifierOf] gives each part the modifier of its form. */
@Composable
internal fun LoginFields(
    addresses: List<Field>, username: Field, password: Field, enabled: Boolean,
    onAddress: (Int, String) -> Unit, onAddAddress: () -> Unit, onRemoveAddress: (Int) -> Unit,
    onUsername: (String) -> Unit, onPassword: (String) -> Unit,
    passwordLabel: Int, usernameGap: Dp,
    modifierOf: @Composable (LoginPart) -> Modifier,
) {
    addresses.forEachIndexed { index, field ->
        if (index > 0) Spacer(Modifier.height(8.dp))
        // A new field after a removed one, so that no typed text moves to another address.
        key(addresses.size, index) {
            Address(
                index, addresses.size, field, enabled, onAddress, onRemoveAddress,
                modifierOf(LoginPart.Address(index)), modifierOf(LoginPart.Remove(index)),
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    AppButton(
        stringResource(R.string.common_add_address), onAddAddress,
        Modifier.testTag("add_address").then(modifierOf(LoginPart.AddAddress)), AppIcons.Add,
    )
    Spacer(Modifier.height(usernameGap))
    FormField(R.string.common_username, username, onUsername, "username", enabled, modifierOf(LoginPart.Username))
    Spacer(Modifier.height(12.dp))
    FormField(passwordLabel, password, onPassword, "password", enabled, modifierOf(LoginPart.Password), password = true)
}

/**
 * The message of a form, then the [buttons] of its end, with a progress beside them while the login is checked. In a long
 * language, a button that has no room beside the others stands below them.
 */
@Composable
internal fun FormEnd(message: Message?, checking: Boolean, gap: Dp, buttons: @Composable () -> Unit) {
    message?.let {
        Spacer(Modifier.height(8.dp))
        Text(textOf(it), Modifier.testTag("message").fillMaxWidth(), style = AppText.Small, color = AppColors.Error)
    }
    Spacer(Modifier.height(if (message == null) gap else 8.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        buttons()
        if (checking) Progress(Modifier.padding(top = 10.dp))
    }
}

@Composable
private fun Address(
    index: Int, count: Int, field: Field, enabled: Boolean, onChange: (Int, String) -> Unit, onRemove: (Int) -> Unit,
    modifier: Modifier, removeModifier: Modifier,
) {
    val several = count > 1
    val suffix = if (several) "_${index + 1}" else ""
    val label = if (index == 0) stringResource(R.string.common_server_address)
    else stringResource(R.string.common_server_address_number, numberText(index + 1))
    val focus = LocalFocusManager.current
    // Right leads to the button that removes the address, and does not only move the cursor.
    val toRemove = Modifier.onPreviewKeyEvent {
        if (!several || it.key != Key.DirectionRight) return@onPreviewKeyEvent false
        if (it.type == KeyEventType.KeyDown) focus.moveFocus(FocusDirection.Right)
        true
    }
    Row {
        Column(Modifier.weight(1f)) {
            Box {
                AppTextField(
                    label, field.text, { onChange(index, it) },
                    Modifier.testTag("server_address$suffix").then(modifier).then(toRemove),
                    error = field.error?.let { textOf(it) }, marked = field.marked, enabled = enabled,
                )
                if (field.text.isEmpty()) {
                    Text(ADDRESS_START, Modifier.offset(14.dp, 36.dp), style = AppText.Body, color = AppColors.Text)
                }
            }
            field.note?.let {
                Spacer(Modifier.height(4.dp))
                Text(textOf(it), Modifier.testTag("address_note$suffix"), style = AppText.Small, color = AppColors.SecondText)
            }
        }
        if (several) {
            Spacer(Modifier.width(12.dp))
            RemoveButton(index, { onRemove(index) }, removeModifier.padding(top = 28.dp).testTag("remove_address$suffix"))
        }
    }
}

@Composable
internal fun FormField(
    label: Int, field: Field, onChange: (String) -> Unit, tag: String, enabled: Boolean, modifier: Modifier,
    password: Boolean = false,
) {
    AppTextField(
        stringResource(label), field.text, onChange, modifier.testTag(tag), password = password,
        error = field.error?.let { textOf(it) }, marked = field.marked, enabled = enabled,
    )
}

/** A button with only an icon, in the look of [AppButton]. */
@Composable
private fun RemoveButton(index: Int, onClick: () -> Unit, modifier: Modifier) {
    val description = stringResource(R.string.common_remove_address, numberText(index + 1))
    Button(
        onClick = onClick,
        modifier = modifier.size(40.dp).semantics { contentDescription = description },
        scale = ButtonDefaults.scale(focusedScale = 1.1f),
        colors = ButtonDefaults.colors(
            containerColor = AppColors.High.copy(alpha = 0.8f),
            contentColor = AppColors.Text.copy(alpha = 0.8f),
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
        ),
        contentPadding = PaddingValues(10.dp),
    ) {
        Icon(SetupIcons.Delete, contentDescription = null, Modifier.size(20.dp))
    }
}

/** A still ring with an open part, which says that the login is being checked. */
@Composable
private fun Progress(modifier: Modifier) {
    val description = stringResource(R.string.common_loading)
    Canvas(
        modifier.testTag("progress").size(20.dp).semantics {
            contentDescription = description
            progressBarRangeInfo = ProgressBarRangeInfo.Indeterminate
        },
    ) {
        drawArc(AppColors.Accent, startAngle = -90f, sweepAngle = 270f, useCenter = false, style = Stroke(3.dp.toPx()))
    }
}
