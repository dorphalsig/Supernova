package app.suprnova.tablet.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.screens.AccountForm
import app.suprnova.core.screens.SettingsState
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.dayText
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.timeText
import app.suprnova.core.sync.PartState
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppIcons
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.BarHeight
import app.suprnova.tablet.setup.FormEnd
import app.suprnova.tablet.setup.LoginFields
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** The width of the fields of the form, as in the frames. */
private val FORM_WIDTH = 560.dp

/**
 * Settings on the tablet, inside the menu of the app: the section Account and its form, frames T20, T20b, P4b and P4c.
 * Sideways the sections stand beside the open one. Upright the arrow does the same as Back. Only Account is built, so
 * [startAtRegions] is not used until S43. In the form Back is Cancel; every other Back is left to the frame.
 */
@Composable
fun SettingsScreen(model: SettingsViewModel, startAtRegions: Boolean, onLoading: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val form = state.form
    val cancel = { model.editAccount(false) }
    // Below the PIN prompt no command works, so Back belongs to the prompt then.
    BackHandler(enabled = form != null && !state.needsPin) { cancel() }
    // The keyboard must not stay open for a field below the prompt.
    val focus = LocalFocusManager.current
    LaunchedEffect(state.needsPin) { if (state.needsPin) focus.clearFocus() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        // Read without the keyboard, which would make an upright screen look like one held sideways.
        val sideways = maxWidth > maxHeight
        // The bar at the bottom lies between this screen and the lower edge, so the keyboard covers that much less.
        val keyboard = Modifier.consumeWindowInsets(PaddingValues(bottom = if (sideways) 0.dp else BarHeight))
            .windowInsetsPadding(WindowInsets.ime)
        Row(Modifier.fillMaxSize()) {
            if (sideways) Sections()
            Column(Modifier.weight(1f).testTag(if (form == null) "screen:settings_account" else "screen:settings_form")) {
                val heading = stringResource(if (form == null) R.string.settings_account else R.string.settings_edit_login)
                if (sideways) {
                    Text(
                        heading, Modifier.padding(start = 24.dp, top = 18.dp, end = 24.dp, bottom = 24.dp).testTag("heading"),
                        style = AppText.Heading, color = AppColors.Text,
                    )
                } else {
                    Header(heading, if (form == null) onBack else cancel)
                }
                // Each of the two starts at its top.
                val scroll = key(form == null) { rememberScrollState() }
                Column(
                    keyboard.fillMaxSize().verticalScroll(scroll).padding(
                        // The fields of the frames keep their width also on the smallest screens of both ways to hold it.
                        start = if (form != null && !sideways) 20.dp else 24.dp,
                        end = if (form == null) 24.dp else if (sideways) 16.dp else 20.dp,
                        bottom = 16.dp,
                    ),
                    horizontalAlignment = if (sideways) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    if (form == null) Facts(model, state, onLoading) else Form(model, form, cancel)
                }
            }
        }
    }
}

/** The left column of a tablet held sideways: the title and the sections that are built. */
@Composable
private fun Sections() {
    Column(Modifier.padding(start = 24.dp, top = 12.dp).width(240.dp).testTag("screen:settings_sections")) {
        Text(stringResource(R.string.common_settings), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
        Spacer(Modifier.height(22.dp))
        Box(
            Modifier.fillMaxWidth().testTag("section_1").clip(RoundedCornerShape(8.dp)).background(AppColors.High)
                // The only section is always the open one.
                .clickable(role = Role.Tab) {}.semantics { selected = true }.heightIn(min = 48.dp).padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(stringResource(R.string.settings_account), style = AppText.Row, color = AppColors.Text)
        }
    }
}

/** The arrow and the name of the open page on an upright tablet. */
@Composable
private fun Header(title: String, onBack: () -> Unit) {
    Row(Modifier.padding(start = 20.dp, top = 8.dp, end = 24.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        val back = stringResource(R.string.common_back)
        IconButton(onBack, Modifier.size(48.dp).testTag("back").semantics { contentDescription = back }) {
            Icon(AppIcons.Back, contentDescription = null, Modifier.size(24.dp), tint = AppColors.Text)
        }
        Spacer(Modifier.width(12.dp))
        Text(title, Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
    }
}

/** The facts of the account and the buttons of the section. The saved password is not part of any of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(model: SettingsViewModel, state: SettingsState, onLoading: () -> Unit) {
    val account = state.account ?: return
    Column(Modifier.fillMaxWidth()) {
        Fact(tag = "account", account.name, statusOf(account.status, account.expiresAt))
        Fact(tag = "username", stringResource(R.string.common_username), state.username.orEmpty())
        account.servers.sortedBy { it.number.value }.forEachIndexed { index, server ->
            val label = if (index == 0) stringResource(R.string.common_server_address)
            else stringResource(R.string.common_server_address_number, numberText(index + 1))
            Fact(tag = "server_${index + 1}", label, server.url.substringAfter("://"))
        }
        Spacer(Modifier.height(24.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            AppButton(
                stringResource(R.string.settings_refresh), model::refreshCatalog, Modifier.testTag("refresh"), AppIcons.Retry,
            )
            AppButton(
                stringResource(R.string.settings_edit_login), { model.editAccount(true) }, Modifier.testTag("edit_account"),
                AppIcons.Settings,
            )
            // The loading screen opens again while a part is not loaded.
            if (state.status?.parts?.values?.any { it != PartState.Done } == true) {
                AppButton(stringResource(R.string.live_show_progress), onLoading, Modifier.testTag("loading"), AppIcons.Download)
            }
        }
        state.status?.catalogSuccess?.let {
            Spacer(Modifier.height(20.dp))
            Text(refreshedText(it), Modifier.testTag("refreshed"), style = AppText.Small, color = AppColors.SecondText)
        }
    }
}

/** One row: what it is on the left, its value on the right. */
@Composable
private fun Fact(tag: String, label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).heightIn(min = 56.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, Modifier.weight(1f), style = AppText.Row, color = AppColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = AppText.Small, color = AppColors.SecondText)
    }
}

@Composable
private fun statusOf(status: AccountStatus, expiresAt: Long?): String = when (status) {
    AccountStatus.ACTIVE -> expiresAt?.let {
        stringResource(R.string.settings_status_active_until, dayText(dayOf(it)))
    } ?: stringResource(R.string.settings_status_active)
    AccountStatus.EXPIRED -> stringResource(R.string.settings_status_expired)
    AccountStatus.LOGIN_REFUSED -> stringResource(R.string.settings_status_refused)
}

@Composable
private fun refreshedText(at: Long): String {
    val day = dayOf(at)
    return if (day == LocalDate.now()) stringResource(R.string.settings_refreshed_today, timeText(at))
    else stringResource(R.string.settings_refreshed_on, dayText(day), timeText(at))
}

private fun dayOf(utcSeconds: Long): LocalDate = Instant.ofEpochSecond(utcSeconds).atZone(ZoneId.systemDefault()).toLocalDate()

/** The form of the login and the addresses. The view model keeps the text, so turning the tablet loses nothing. */
@Composable
private fun Form(model: SettingsViewModel, form: AccountForm, onCancel: () -> Unit) {
    val focus = LocalFocusManager.current
    fun save() {
        // Closes the keyboard, so that the messages of the login check can be seen.
        focus.clearFocus()
        model.saveAccount()
    }
    Column(Modifier.widthIn(max = FORM_WIDTH).fillMaxWidth()) {
        LoginFields(
            form.addresses, form.username, form.password, enabled = !form.checking,
            model::setAddress, model::addAddress, model::removeAddress, model::setUsername, model::setPassword,
            passwordLabel = stringResource(R.string.settings_new_password), usernameGap = 16.dp, onDone = ::save,
        )
        Spacer(Modifier.height(4.dp))
        Text(
            stringResource(R.string.settings_new_password_note), Modifier.testTag("password_note"),
            style = AppText.Small, color = AppColors.SecondText,
        )
        FormEnd(form.message, form.checking, gap = 26.dp) {
            AppButton(stringResource(R.string.settings_save), ::save, Modifier.testTag("save"), AppIcons.Check, primary = true)
            // Cancel also stops a running check.
            AppButton(stringResource(R.string.common_cancel), onCancel, Modifier.testTag("cancel"), AppIcons.Back)
        }
    }
}
