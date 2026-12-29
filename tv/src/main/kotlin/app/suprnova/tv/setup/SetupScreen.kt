package app.suprnova.tv.setup

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.common.Tunables
import app.suprnova.core.screens.Field
import app.suprnova.core.screens.SetupState
import app.suprnova.core.screens.SetupViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.textOf
import app.suprnova.tv.frame.AppButton
import app.suprnova.tv.frame.AppColors
import app.suprnova.tv.frame.AppIcons
import app.suprnova.tv.frame.AppText
import app.suprnova.tv.frame.AppTextField
import app.suprnova.tv.frame.NumberPad
import app.suprnova.tv.frame.PIN_LENGTH
import app.suprnova.tv.frame.PadKey
import app.suprnova.tv.frame.PinBoxes
import app.suprnova.tv.frame.onKey
import kotlinx.coroutines.launch

/** The setup: the notice about little memory, the login form and the two PIN entries. */
@Composable
fun SetupScreen(model: SetupViewModel, onFinished: () -> Unit) {
    when (val state = model.state.collectAsStateWithLifecycle().value) {
        SetupState.MemoryNotice -> MemoryNotice(model::continueAfterMemoryNotice)
        is SetupState.Form -> LoginForm(model, state)
        is SetupState.ChoosePin -> ChoosePin(model, state)
        SetupState.Finished -> LaunchedEffect(Unit) { onFinished() }
    }
}

@Composable
private fun MemoryNotice(onContinue: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val gigabyte = 1_024L * 1_024 * 1_024
    val needed = (Tunables.LOW_MEMORY + gigabyte - 1) / gigabyte
    Column(Modifier.testTag("screen:setup_notice").fillMaxSize().padding(start = 48.dp, top = 170.dp)) {
        Icon(SetupIcons.Warning, contentDescription = null, Modifier.size(40.dp), tint = AppColors.Text)
        Spacer(Modifier.height(16.dp))
        Text(stringResource(R.string.setup_low_memory_title), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.setup_low_memory_text, numberText(needed)), Modifier.testTag("text").width(560.dp),
            style = AppText.Body, color = AppColors.SecondText,
        )
        Spacer(Modifier.height(20.dp))
        AppButton(stringResource(R.string.common_continue), onContinue, Modifier.testTag("continue").focusRequester(focus), AppIcons.Check)
    }
}

@Composable
private fun LoginForm(model: SetupViewModel, form: SetupState.Form) {
    var privacy by rememberSaveable { mutableStateOf(false) }
    // Back from the page, the focus is on "Privacy" again and not on the address.
    var returned by remember { mutableStateOf(false) }
    if (privacy) {
        PrivacyPage {
            privacy = false
            returned = true
        }
        return
    }
    BackHandler(enabled = form.checking) { model.back() }
    val privacyButton = remember { FocusRequester() }
    // The part of the form that had the focus last, where Right from "Privacy" goes.
    val last = remember { mutableStateOf<FocusRequester?>(null) }
    Box(Modifier.testTag("screen:setup_form").fillMaxSize()) {
        Welcome(Modifier.padding(start = 48.dp, top = 30.dp).width(350.dp), privacyButton, last) { privacy = true }
        FormColumn(model, form, privacyButton, returned, last, Modifier.offset(x = 472.dp).width(440.dp))
    }
}

/** The title, the line about privacy and the button to the page that says more. */
@Composable
private fun Welcome(modifier: Modifier, button: FocusRequester, last: State<FocusRequester?>, onPrivacy: () -> Unit) {
    Column(modifier) {
        Text(stringResource(R.string.setup_welcome), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
        Spacer(Modifier.height(12.dp))
        Text(stringResource(R.string.setup_privacy_line), Modifier.testTag("privacy_line"), style = AppText.Body, color = AppColors.SecondText)
        Spacer(Modifier.height(12.dp))
        AppButton(
            stringResource(R.string.setup_privacy), onPrivacy,
            Modifier.testTag("privacy").focusRequester(button).onPreviewKeyEvent {
                val back = last.value
                if (it.key != Key.DirectionRight || back == null) return@onPreviewKeyEvent false
                if (it.type == KeyEventType.KeyDown) back.requestFocus()
                true
            },
            startPadding = 12.dp,
        )
    }
}

/**
 * The Privacy page, frame 15p: each service that the app uses, what it is for and what it gets. [onBack] is called for the
 * button and for Back.
 */
@Composable
internal fun PrivacyPage(onBack: () -> Unit) {
    BackHandler { onBack() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val scroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    var height by remember { mutableIntStateOf(0) }
    fun scrollBy(pages: Float) {
        scope.launch { scroll.animateScrollBy(pages * height) }
    }
    Column(Modifier.testTag("screen:setup_privacy").fillMaxSize().padding(start = 48.dp, top = 30.dp, bottom = 30.dp)) {
        // In English all of it fits. A longer language scrolls with Up and Down, and "Back" stays in place below.
        Column(Modifier.weight(1f, fill = false).onSizeChanged { height = it.height }.verticalScroll(scroll)) {
            Text(stringResource(R.string.setup_privacy), Modifier.testTag("title"), style = AppText.Title, color = AppColors.Text)
            Spacer(Modifier.height(16.dp))
            Column(Modifier.width(760.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                PrivacyPoint("text_1", R.string.setup_privacy_device_title, R.string.setup_privacy_device_text)
                PrivacyPoint("text_2", R.string.setup_privacy_provider_title, R.string.setup_privacy_provider_text)
                PrivacyPoint("text_3", R.string.setup_privacy_guides_title, R.string.setup_privacy_guides_text)
                PrivacyPoint("text_4", R.string.setup_privacy_list_title, R.string.setup_privacy_list_text)
                Text(
                    stringResource(R.string.setup_privacy_address_note), Modifier.testTag("address_note").fillMaxWidth(),
                    style = AppText.Body, color = AppColors.SecondText,
                )
            }
        }
        Spacer(Modifier.height(20.dp))
        AppButton(
            stringResource(R.string.common_back), onBack,
            Modifier.testTag("back").focusRequester(focus)
                .onKey(Key.DirectionUp) { scrollBy(-0.5f) }.onKey(Key.DirectionDown) { scrollBy(0.5f) },
            startPadding = 12.dp,
        )
    }
}

/** One paragraph of the page. [tag] names its heading. */
@Composable
private fun PrivacyPoint(tag: String, title: Int, text: Int) {
    Column {
        Text(stringResource(title), Modifier.testTag(tag), style = AppText.Row.copy(lineHeight = 20.sp), color = AppColors.Text)
        Spacer(Modifier.height(4.dp))
        Text(stringResource(text), style = AppText.Body, color = AppColors.SecondText)
    }
}

/** The fields and buttons of the form. [returned] says that the page was open: then [privacy] gets the first focus. */
@Composable
private fun FormColumn(
    model: SetupViewModel, form: SetupState.Form, privacy: FocusRequester, returned: Boolean,
    last: MutableState<FocusRequester?>, modifier: Modifier,
) {
    val firstAddress = remember { FocusRequester() }
    val continueButton = remember { FocusRequester() }
    var addresses by remember { mutableIntStateOf(form.addresses.size) }
    LaunchedEffect(Unit) {
        // After the page, the parts of the form are new ones.
        if (returned) last.value = firstAddress
        (if (returned) privacy else if (form.checking) continueButton else firstAddress).requestFocus()
    }
    // The fields are off during the check, so the focus must not stay on one.
    LaunchedEffect(form.checking) { if (form.checking && !returned) continueButton.requestFocus() }
    // The button that removed an address is gone, or stands at another address now.
    LaunchedEffect(form.addresses.size) {
        if (form.addresses.size < addresses) firstAddress.requestFocus()
        addresses = form.addresses.size
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState()).padding(top = 28.dp, bottom = 10.dp),
    ) {
        LoginFields(
            form.addresses, form.username, form.password, enabled = !form.checking,
            model::setAddress, model::addAddress, model::removeAddress, model::setUsername, model::setPassword,
            passwordLabel = R.string.common_password, usernameGap = 12.dp,
        ) { part ->
            when (part) {
                is LoginPart.Remove -> Modifier
                is LoginPart.Address ->
                    (if (part.index == 0) Modifier.focusRequester(firstAddress) else Modifier).formPart(last, privacy)
                else -> Modifier.formPart(last, privacy)
            }
        }
        Spacer(Modifier.height(12.dp))
        FormField(R.string.setup_account_name, form.accountName, model::setAccountName, "account_name", !form.checking, Modifier.formPart(last, privacy))
        FormEnd(form.message, form.checking, gap = 20.dp) {
            AppButton(stringResource(R.string.common_continue), model::submit, Modifier.testTag("continue").focusRequester(continueButton).formPart(last, privacy), AppIcons.Check)
        }
    }
}

/**
 * A field or button of the form: notes in [last] that it had the focus, and leads with Left to [privacy], from a field
 * too, which does not only move its cursor. The button is asked for by name: a focused field counts as large as its
 * cursor, and behind a long text a search to the left finds a button of the form. The buttons that remove an address are
 * no such parts, so Left leads from them to their address.
 */
@Composable
private fun Modifier.formPart(last: MutableState<FocusRequester?>, privacy: FocusRequester): Modifier {
    val requester = remember { FocusRequester() }
    return focusRequester(requester).onFocusChanged { if (it.hasFocus) last.value = requester }.onPreviewKeyEvent {
        if (it.key != Key.DirectionLeft) return@onPreviewKeyEvent false
        if (it.type == KeyEventType.KeyDown) privacy.requestFocus()
        true
    }
}

@Composable
private fun ChoosePin(model: SetupViewModel, state: SetupState.ChoosePin) {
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
    val screen = if (state.repeat) "setup_pin_repeat" else "setup_pin"
    Box(Modifier.testTag("screen:$screen").fillMaxSize()) {
        Column(Modifier.padding(start = 108.dp, top = 176.dp).width(360.dp)) {
            Icon(AppIcons.Lock, contentDescription = null, Modifier.size(56.dp), tint = AppColors.Text)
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
        val back = stringResource(R.string.common_back)
        // A new pad for each entry starts on 1 again, and the focus is not lost with the Back key.
        key(state.repeat) {
            NumberPad(
                onDigit = ::add, onDelete = { digits = digits.dropLast(1) }, modifier = Modifier.offset(568.dp, 120.dp),
                extra = if (state.repeat) PadKey(back, "key_back", model::back) else null,
            )
        }
    }
}
