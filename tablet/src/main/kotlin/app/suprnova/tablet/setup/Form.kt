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

/**
 * The fields and buttons. Enter, or the action key of the on-screen keyboard, leads from a field to the next one, and
 * from the last one it does the same as Continue.
 */
@Composable
private fun Fields(model: SetupViewModel, form: SetupState.Form) {
    // One for each address, then username, password and account name.
    val fields = remember(form.addresses.size) { List(form.addresses.size + 3) { FocusRequester() } }
    val focus = LocalFocusManager.current
    fun next(index: Int): () -> Unit = { fields[index + 1].requestFocus() }
    fun submit() {
        // Closes the keyboard, so that the messages of the login check can be seen.
        focus.clearFocus()
        model.submit()
    }

    form.addresses.forEachIndexed { index, field ->
        if (index > 0) Spacer(Modifier.height(8.dp))
        // A new field after a removed one, so that no typed text moves to another address.
        key(form.addresses.size, index) {
            Address(model, form, index, field, fields[index], next(index))
        }
    }
    Spacer(Modifier.height(8.dp))
    AppButton(stringResource(R.string.common_add_address), model::addAddress, Modifier.testTag("add_address"), AppIcons.Add)

    val username = form.addresses.size
    Spacer(Modifier.height(10.dp))
    AppTextField(
        stringResource(R.string.common_username), form.username.text, model::setUsername, fields[username], next(username),
        Modifier.testTag("username"), error = form.username.error?.let { textOf(it) }, marked = form.username.marked,
        enabled = !form.checking,
    )
    Spacer(Modifier.height(10.dp))
    AppTextField(
        stringResource(R.string.common_password), form.password.text, model::setPassword, fields[username + 1],
        next(username + 1), Modifier.testTag("password"), password = true,
        error = form.password.error?.let { textOf(it) }, marked = form.password.marked, enabled = !form.checking,
    )
    Spacer(Modifier.height(10.dp))
    AppTextField(
        stringResource(R.string.setup_account_name), form.accountName.text, model::setAccountName, fields[username + 2],
        ::submit, Modifier.testTag("account_name"), imeAction = ImeAction.Done,
        error = form.accountName.error?.let { textOf(it) }, marked = form.accountName.marked, enabled = !form.checking,
    )
    form.message?.let {
        Spacer(Modifier.height(8.dp))
        Text(textOf(it), Modifier.testTag("message").fillMaxWidth(), style = AppText.Small, color = AppColors.Error)
    }
    Spacer(Modifier.height(if (form.message == null) 18.dp else 8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        AppButton(stringResource(R.string.common_continue), ::submit, Modifier.testTag("continue"), AppIcons.Check, primary = true)
        if (form.checking) {
            val loading = stringResource(R.string.common_loading)
            Spacer(Modifier.width(16.dp))
            CircularProgressIndicator(
                Modifier.testTag("progress").size(20.dp).semantics { contentDescription = loading },
                color = AppColors.Accent, strokeWidth = 3.dp,
            )
        }
    }
}

@Composable
private fun Address(
    model: SetupViewModel, form: SetupState.Form, index: Int, field: Field, focus: FocusRequester, onNext: () -> Unit,
) {
    val several = form.addresses.size > 1
    val suffix = if (several) "_${index + 1}" else ""
    val label = if (index == 0) stringResource(R.string.common_server_address)
    else stringResource(R.string.common_server_address_number, numberText(index + 1))
    Row {
        Column(Modifier.weight(1f)) {
            AppTextField(
                label, field.text, { model.setAddress(index, it) }, focus, onNext, Modifier.testTag("server_address$suffix"),
                keyboardType = KeyboardType.Uri, placeholder = ADDRESS_START,
                error = field.error?.let { textOf(it) }, marked = field.marked, enabled = !form.checking,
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
                { model.removeAddress(index) }, Modifier.padding(top = 34.dp).testTag("remove_address$suffix"),
            )
        }
    }
}
