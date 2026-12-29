package app.suprnova.tablet.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import app.suprnova.core.common.Message
import app.suprnova.core.R
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.textOf
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIconButton
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.AppTextField

/** The text that the frames show in an empty address field. It is only drawn, the view model keeps the field empty. */
private const val ADDRESS_START = "http://"

/** The login form, frames T13 to T13f, in one centered column. The Privacy page of T13h opens from it. */
@Composable
internal fun LoginForm(model: SetupViewModel, form: SetupState.Form) {
    // Saved, so that the page stays open when the tablet is turned. The typed text is safe in the view model.
    var privacy by rememberSaveable { mutableStateOf(false) }
    if (privacy) {
        PrivacyPage { privacy = false }
        return
    }
    BackHandler(enabled = form.checking) { model.back() }
    SetupColumn("setup_form", Modifier.padding(top = 8.dp, bottom = 16.dp)) {
        Welcome { privacy = true }
        Spacer(Modifier.height(20.dp))
        Fields(model, form)
    }
}

/** The title, the line about privacy and the button to the page that says more. */
@Composable
private fun Welcome(onPrivacy: () -> Unit) {
    Text(stringResource(R.string.setup_welcome), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Text(
            stringResource(R.string.setup_privacy_line), Modifier.weight(1f).testTag("privacy_line"),
            style = AppText.Small, color = AppColors.SecondText,
        )
        AppButton(stringResource(R.string.setup_privacy), onPrivacy, Modifier.testTag("privacy"), startPadding = 12.dp)
    }
}

/**
 * The Privacy page, frame T13h: each service that the app uses, what it is for and what it gets. [onBack] is called for the
 * arrow and for Back.
 */
@Composable
internal fun PrivacyPage(onBack: () -> Unit) {
    BackHandler { onBack() }
    SetupColumn("setup_privacy", Modifier.padding(top = 8.dp, bottom = 16.dp)) {
        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            val back = stringResource(R.string.common_back)
            IconButton(onBack, Modifier.size(48.dp).testTag("back").semantics { contentDescription = back }) {
                Icon(AppIcons.Back, contentDescription = null, Modifier.size(24.dp), tint = AppColors.Text)
            }
            Spacer(Modifier.width(16.dp))
            Text(stringResource(R.string.setup_privacy), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
        }
        Column(Modifier.padding(start = 24.dp, top = 28.dp, end = 24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
            PrivacyPoint("text_1", R.string.setup_privacy_device_title, R.string.setup_privacy_device_text)
            PrivacyPoint("text_2", R.string.setup_privacy_provider_title, R.string.setup_privacy_provider_text)
            PrivacyPoint("text_3", R.string.setup_privacy_guides_title, R.string.setup_privacy_guides_text)
            PrivacyPoint("text_4", R.string.setup_privacy_list_title, R.string.setup_privacy_list_text)
            Text(
                stringResource(R.string.setup_privacy_address_note), Modifier.testTag("address_note"),
                style = AppText.Small, color = AppColors.SecondText,
            )
        }
    }
}

/** One paragraph of the page. [tag] names its heading. */
@Composable
private fun PrivacyPoint(tag: String, title: Int, text: Int) {
    Column {
        Text(stringResource(title), Modifier.testTag(tag), style = AppText.Row, color = AppColors.Text)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(text), style = AppText.Small, color = AppColors.SecondText)
    }
}

/** The fields and buttons of the setup. */
@Composable
private fun Fields(model: SetupViewModel, form: SetupState.Form) {
    val accountName = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    fun submit() {
        // Closes the keyboard, so that the messages of the login check can be seen.
        focus.clearFocus()
        model.submit()
    }

    LoginFields(
        form.addresses, form.username, form.password, enabled = !form.checking,
        model::setAddress, model::addAddress, model::removeAddress, model::setUsername, model::setPassword,
        passwordLabel = stringResource(R.string.common_password), after = accountName, onDone = ::submit,
    )
    Spacer(Modifier.height(10.dp))
    AppTextField(
        stringResource(R.string.setup_account_name), form.accountName.text, model::setAccountName, accountName,
        ::submit, Modifier.testTag("account_name"), imeAction = ImeAction.Done,
        error = form.accountName.error?.let { textOf(it) }, marked = form.accountName.marked, enabled = !form.checking,
    )
    FormEnd(form.message, form.checking) {
        AppButton(stringResource(R.string.common_continue), ::submit, Modifier.testTag("continue"), AppIcons.Check, primary = true)
    }
}

/**
 * The addresses, the username and the password of a login. Enter, or the action key of the on-screen keyboard, leads from a
 * field to the next one. From the password it leads to [after], or without it calls [onDone].
 */
@Composable
internal fun LoginFields(
    addresses: List<Field>, username: Field, password: Field, enabled: Boolean,
    onAddress: (Int, String) -> Unit, onAddAddress: () -> Unit, onRemoveAddress: (Int) -> Unit,
    onUsername: (String) -> Unit, onPassword: (String) -> Unit,
    passwordLabel: String, after: FocusRequester? = null, usernameGap: Dp = 10.dp, onDone: () -> Unit,
) {
    // One for each address, then username and password.
    val fields = remember(addresses.size) { List(addresses.size + 2) { FocusRequester() } }
    fun next(index: Int): () -> Unit = { fields[index + 1].requestFocus() }

    addresses.forEachIndexed { index, field ->
        if (index > 0) Spacer(Modifier.height(8.dp))
        // A new field after a removed one, so that no typed text moves to another address.
        key(addresses.size, index) {
            Address(index, addresses.size, field, enabled, onAddress, onRemoveAddress, fields[index], next(index))
        }
    }
    Spacer(Modifier.height(8.dp))
    AppButton(stringResource(R.string.common_add_address), onAddAddress, Modifier.testTag("add_address"), AppIcons.Add)

    val name = addresses.size
    Spacer(Modifier.height(usernameGap))
    AppTextField(
        stringResource(R.string.common_username), username.text, onUsername, fields[name], next(name),
        Modifier.testTag("username"), error = username.error?.let { textOf(it) }, marked = username.marked, enabled = enabled,
    )
    Spacer(Modifier.height(10.dp))
    AppTextField(
        passwordLabel, password.text, onPassword, fields[name + 1], { after?.requestFocus() ?: onDone() },
        Modifier.testTag("password"), imeAction = if (after == null) ImeAction.Done else ImeAction.Next, password = true,
        error = password.error?.let { textOf(it) }, marked = password.marked, enabled = enabled,
    )
}

/** The message of a form, then the [buttons] of its end, with a progress beside them while the login is checked. */
@Composable
internal fun FormEnd(message: Message?, checking: Boolean, gap: Dp = 18.dp, buttons: @Composable () -> Unit) {
    message?.let {
        Spacer(Modifier.height(8.dp))
        Text(textOf(it), Modifier.testTag("message").fillMaxWidth(), style = AppText.Small, color = AppColors.Error)
    }
    Spacer(Modifier.height(if (message == null) gap else 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        buttons()
        if (checking) {
            val loading = stringResource(R.string.common_loading)
            CircularProgressIndicator(
                Modifier.padding(start = 4.dp).testTag("progress").size(20.dp).semantics { contentDescription = loading },
                color = AppColors.Accent, strokeWidth = 3.dp,
            )
        }
    }
}

@Composable
private fun Address(
    index: Int, count: Int, field: Field, enabled: Boolean, onChange: (Int, String) -> Unit, onRemove: (Int) -> Unit,
    focus: FocusRequester, onNext: () -> Unit,
) {
    val several = count > 1
    val suffix = if (several) "_${index + 1}" else ""
    val label = if (index == 0) stringResource(R.string.common_server_address)
    else stringResource(R.string.common_server_address_number, numberText(index + 1))
    Row {
        Column(Modifier.weight(1f)) {
            AppTextField(
                label, field.text, { onChange(index, it) }, focus, onNext, Modifier.testTag("server_address$suffix"),
                keyboardType = KeyboardType.Uri, placeholder = ADDRESS_START,
                error = field.error?.let { textOf(it) }, marked = field.marked, enabled = enabled,
            )
            field.note?.let {
                Spacer(Modifier.height(4.dp))
                Text(textOf(it), Modifier.testTag("address_note$suffix"), style = AppText.Small, color = AppColors.SecondText)
            }
        }
        if (several) {
            Spacer(Modifier.width(12.dp))
            AppIconButton(
                AppIcons.Delete, stringResource(R.string.common_remove_address, numberText(index + 1)),
                { onRemove(index) }, Modifier.padding(top = 34.dp).testTag("remove_address$suffix"),
            )
        }
    }
}
