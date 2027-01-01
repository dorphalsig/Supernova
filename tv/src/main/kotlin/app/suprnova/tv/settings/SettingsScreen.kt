package app.suprnova.tv.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import app.suprnova.tv.frame.ShortMessage
import app.suprnova.core.screens.SaveLogDialog
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.AccountStatus
import app.suprnova.core.screens.AccountForm
import app.suprnova.core.screens.SettingsState
import app.suprnova.core.screens.SettingsViewModel
import app.suprnova.core.screens.dayText
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.timeText
import app.suprnova.core.sync.PartState
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.ListRow
import app.suprnova.tv.setup.FormEnd
import app.suprnova.tv.setup.LoginFields
import app.suprnova.tv.setup.LoginPart
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Settings on the TV: the section Account with its form, frames 17m and 17n, and About, frame 17q. The left column has the
 * sections that are built, and the chosen one stands beside it. Regions is not built, so [startAtRegions] is not used until
 * S43. Back goes from the form as Cancel does, from a section to the list of sections, and from there out of Settings
 * with [onBack].
 */
@Composable
fun SettingsScreen(model: SettingsViewModel, startAtRegions: Boolean, onLoading: () -> Unit, onBack: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    val form = state.form
    var chosen by rememberSaveable { mutableStateOf(Section.ACCOUNT) }
    // The form belongs to Account, also when "Check login and address" opened it.
    val shownSection = if (form != null) Section.ACCOUNT else chosen
    // The entries of the left column, and where the focus enters the section: the first address, "Edit" or "Save log".
    val rows = remember { Section.entries.associateWith { FocusRequester() } }
    val section = rows.getValue(shownSection)
    val entry = remember { FocusRequester() }
    var inSection by remember { mutableStateOf(false) }
    var formWasOpen by remember { mutableStateOf(false) }
    // Counts the choices in the left column. The section has to be drawn before it can take the focus.
    var entered by remember { mutableIntStateOf(0) }
    val open = form != null
    LaunchedEffect(open) { if (open) chosen = Section.ACCOUNT }
    LaunchedEffect(entered) { if (entered > 0) entry.requestFocus() }

    // Below the PIN prompt no command works, so Back and the focus belong to the prompt then.
    // Where the focus is counts at the press itself: a second Back can come before the next frame, and still has to leave.
    BackHandler(enabled = !state.needsPin) {
        when {
            open -> model.editAccount(false)
            inSection -> section.requestFocus()
            else -> onBack()
        }
    }
    LaunchedEffect(open, state.needsPin) {
        if (state.needsPin) return@LaunchedEffect
        when {
            open -> entry.requestFocus()
            // Save or Cancel closed the form, so the focus stays in the section.
            formWasOpen && state.account != null -> entry.requestFocus()
            else -> section.requestFocus()
        }
        formWasOpen = open
    }

    Box(Modifier.fillMaxSize()) {
        Column(Modifier.padding(start = 48.dp, top = 28.dp).width(240.dp).testTag("screen:settings_sections")) {
            Text(stringResource(R.string.common_settings), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
            Spacer(Modifier.height(14.dp))
            Section.entries.forEach { one ->
                fun enter() {
                    // Another section ends the form, as Cancel does.
                    if (form != null && one != Section.ACCOUNT) model.editAccount(false)
                    chosen = one
                    entered++
                }
                ListRow(
                    stringResource(one.title), onClick = ::enter,
                    Modifier.fillMaxWidth().testTag("section_${one.number}").focusRequester(rows.getValue(one))
                        .onPreviewKeyEvent {
                            if (it.key != Key.DirectionRight) return@onPreviewKeyEvent false
                            if (it.type == KeyEventType.KeyDown) enter()
                            true
                        },
                    selected = one == shownSection,
                )
                Spacer(Modifier.height(4.dp))
            }
        }
        Column(
            Modifier.offset(x = 328.dp).width(584.dp)
                .testTag(if (open) "screen:settings_form" else "screen:settings_${shownSection.name.lowercase()}")
                .onFocusChanged { inSection = it.hasFocus },
        ) {
            Text(
                stringResource(if (open) R.string.settings_edit_login else shownSection.title),
                Modifier.padding(top = 34.dp).testTag("heading"), style = AppText.Heading, color = AppColors.Text,
            )
            // Each of the two starts at its top.
            val scroll = key(open, shownSection) { rememberScrollState() }
            Column(Modifier.fillMaxSize().verticalScroll(scroll).padding(top = 16.dp, bottom = 27.dp)) {
                when {
                    form != null -> Form(model, form, section, entry)
                    shownSection == Section.ACCOUNT -> Facts(model, state, section, entry, onLoading)
                    else -> About(model, state, section, entry)
                }
            }
        }
        SaveLogDialog(model)
        ShortMessage(state.message)
    }
}

/** The sections that are built. [number] is the place of the entry among the four of the finished screen. */
private enum class Section(val number: Int, val title: Int) {
    ACCOUNT(1, R.string.settings_account), ABOUT(4, R.string.settings_about),
}

/** The version and "Save log". The rest of the section comes with S45. */
@Composable
private fun About(model: SettingsViewModel, state: SettingsState, section: FocusRequester, save: FocusRequester) {
    Text(
        stringResource(R.string.settings_version, state.appVersion), Modifier.testTag("version"),
        style = AppText.Body, color = AppColors.Text,
    )
    Spacer(Modifier.height(20.dp))
    AppButton(
        stringResource(R.string.settings_save_log), model::saveLog,
        Modifier.testTag("save_log").focusRequester(save).leads(left = section), AppIcons.Download,
    )
    Spacer(Modifier.height(12.dp))
    Text(
        stringResource(R.string.settings_save_log_note), Modifier.testTag("save_log_note"),
        style = AppText.Body, color = AppColors.SecondText,
    )
    state.logPath?.let {
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.settings_log_path, it), Modifier.testTag("log_path"), style = AppText.Body, color = AppColors.Text)
    }
}

/** An arrow key that has a target here leads to it, also out of a text field, where it would only move the cursor. */
private fun Modifier.leads(
    up: FocusRequester? = null, down: FocusRequester? = null, left: FocusRequester? = null, right: FocusRequester? = null,
) = onPreviewKeyEvent {
    val target = when (it.key) {
        Key.DirectionUp -> up
        Key.DirectionDown -> down
        Key.DirectionLeft -> left
        Key.DirectionRight -> right
        else -> null
    } ?: return@onPreviewKeyEvent false
    if (it.type == KeyEventType.KeyDown) target.requestFocus()
    true
}

/** The facts of the account and the buttons of the section. The saved password is not part of any of them. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Facts(
    model: SettingsViewModel, state: SettingsState, section: FocusRequester, edit: FocusRequester, onLoading: () -> Unit,
) {
    val account = state.account ?: return
    Fact(tag = "account", account.name, statusOf(account.status, account.expiresAt))
    Fact(tag = "username", stringResource(R.string.common_username), state.username.orEmpty())
    account.servers.sortedBy { it.number.value }.forEachIndexed { index, server ->
        val label = if (index == 0) stringResource(R.string.common_server_address)
        else stringResource(R.string.common_server_address_number, numberText(index + 1))
        Fact(tag = "server_${index + 1}", label, server.url.substringAfter("://"))
    }
    Spacer(Modifier.height(20.dp))
    // The loading screen opens again while a part is not loaded.
    val unfinished = state.status?.parts?.values?.any { it != PartState.Done } == true
    var onLoadingButton by remember { mutableStateOf(false) }
    // The button that had the focus is gone when the load finishes. Read while it is still there.
    val hadFocus = remember(unfinished) { onLoadingButton }
    LaunchedEffect(unfinished) { if (!unfinished && hadFocus) edit.requestFocus() }
    // A longer language puts the second button below the first.
    FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        AppButton(
            stringResource(R.string.settings_refresh), model::refreshCatalog,
            Modifier.testTag("refresh").leads(left = section), AppIcons.Replay,
        )
        AppButton(
            stringResource(R.string.settings_edit_login), { model.editAccount(true) },
            Modifier.testTag("edit_account").focusRequester(edit), AppIcons.Settings,
        )
    }
    if (unfinished) {
        Spacer(Modifier.height(12.dp))
        AppButton(
            stringResource(R.string.live_show_progress), onLoading,
            Modifier.testTag("loading").onFocusChanged { onLoadingButton = it.isFocused }.leads(left = section),
            AppIcons.Download,
        )
    }
    state.status?.catalogSuccess?.let {
        Spacer(Modifier.height(18.dp))
        Text(refreshedText(it), Modifier.testTag("refreshed"), style = AppText.Body, color = AppColors.SecondText)
    }
}

/** One row: what it is on the left, its value on the right. */
@Composable
private fun Fact(tag: String, label: String, value: String) {
    Row(
        Modifier.fillMaxWidth().testTag(tag).height(52.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(label, Modifier.weight(1f), style = AppText.Row, color = AppColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, style = AppText.Body, color = AppColors.SecondText, maxLines = 1)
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

/**
 * The form of the login and the addresses. Every way up and down is named, because a focused field counts only as its
 * cursor: behind a long text a search would pass the nearest button. Left leads to the [section] of the form.
 */
@Composable
private fun Form(model: SettingsViewModel, form: AccountForm, section: FocusRequester, first: FocusRequester) {
    val count = form.addresses.size
    val addresses = remember(count) { List(count) { if (it == 0) first else FocusRequester() } }
    val add = remember { FocusRequester() }
    val username = remember { FocusRequester() }
    val password = remember { FocusRequester() }
    val save = remember { FocusRequester() }
    var known by remember { mutableIntStateOf(count) }
    // The button that removed an address is gone, or stands at another address now.
    LaunchedEffect(count) {
        if (count < known) first.requestFocus()
        known = count
    }
    // The fields are off during the check, so the focus must not stay on one.
    LaunchedEffect(form.checking) { if (form.checking) save.requestFocus() }

    LoginFields(
        form.addresses, form.username, form.password, enabled = !form.checking,
        model::setAddress, model::addAddress, model::removeAddress, model::setUsername, model::setPassword,
        passwordLabel = R.string.settings_new_password, usernameGap = 16.dp,
    ) { part ->
        when (part) {
            is LoginPart.Address -> Modifier.focusRequester(addresses[part.index]).leads(
                up = addresses.getOrNull(part.index - 1), down = addresses.getOrNull(part.index + 1) ?: add, left = section,
            )
            is LoginPart.Remove -> Modifier
            LoginPart.AddAddress -> Modifier.focusRequester(add).leads(up = addresses.last(), down = username, left = section)
            LoginPart.Username -> Modifier.focusRequester(username).leads(up = add, down = password, left = section)
            LoginPart.Password -> Modifier.focusRequester(password).leads(up = username, down = save, left = section)
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        stringResource(R.string.settings_new_password_note), Modifier.testTag("password_note"),
        style = AppText.Body, color = AppColors.SecondText,
    )
    FormEnd(form.message, form.checking, gap = 14.dp) {
        AppButton(
            stringResource(R.string.settings_save), model::saveAccount,
            Modifier.testTag("save").focusRequester(save).leads(up = password, left = section), AppIcons.Check,
        )
        // Cancel also stops a running check.
        AppButton(
            stringResource(R.string.common_cancel), { model.editAccount(false) },
            Modifier.testTag("cancel").leads(up = password), AppIcons.Back,
        )
    }
}
