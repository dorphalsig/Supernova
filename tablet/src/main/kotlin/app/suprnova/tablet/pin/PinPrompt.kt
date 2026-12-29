package app.suprnova.tablet.pin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.suprnova.core.R
import app.suprnova.core.screens.PinState
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.core.screens.textOf
import app.suprnova.tablet.frame.AppButton
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText

/**
 * The PIN prompt before Settings and its wait, frames T18, T18b and T18e, and the way of "Forgot PIN": the form of
 * [ProveOwnerForm] and the choice of the new PIN, frames T18c and T18d. [onCancel] is also called for Back at the prompt.
 */
@Composable
fun PinPrompt(model: PinViewModel, onCorrect: () -> Unit, onCancel: () -> Unit) {
    val state by model.state.collectAsStateWithLifecycle()
    fun cancel() {
        model.cancel()
        onCancel()
    }
    BackHandler {
        // The state of the view model, not the drawn one: a second Back can come before the next frame.
        when (model.state.value) {
            is PinState.ProveOwner, is PinState.ChooseNewPin -> model.back()
            else -> cancel()
        }
    }
    val correct by rememberUpdatedState(onCorrect)
    LaunchedEffect(state == PinState.Correct) { if (state == PinState.Correct) correct() }
    val now = state
    if (now is PinState.ProveOwner) return ProveOwnerForm(model, now)

    val wait = now as? PinState.Wait
    val new = now as? PinState.ChooseNewPin
    // Empty again with each step. Not saved with the state of the activity, so that no digit is written there.
    var digits by remember(wait != null, new?.repeat) { mutableStateOf("") }
    fun add(digit: Int) {
        digits += digit.toString()
        if (digits.length == PIN_LENGTH) {
            val pin = digits
            // The boxes are empty again while the PIN is tried, and after a wrong one.
            digits = ""
            model.enter(pin)
        }
    }
    val message = when {
        new != null -> new.message?.let { textOf(it) }
            ?: if (new.didNotMatch && digits.isEmpty()) stringResource(R.string.setup_pins_differ) else null
        now == PinState.Unreadable -> stringResource(R.string.pin_unreadable)
        (now as? PinState.Enter)?.wrong == true && digits.isEmpty() -> stringResource(R.string.pin_wrong)
        else -> null
    }
    val extra = if (new != null) PadKey(stringResource(R.string.common_back), "key_back", model::back)
    else PadKey(stringResource(R.string.common_cancel), "key_cancel", ::cancel)
    PinScreen(
        screen = when {
            new == null -> "screen:pin"
            new.repeat -> "screen:pin_repeat"
            else -> "screen:pin_new"
        },
        title = stringResource(
            when {
                new?.repeat == true -> R.string.pin_new_repeat_title
                new != null -> R.string.pin_new_title
                wait != null -> R.string.pin_wait_title
                else -> R.string.pin_enter_title
            },
        ),
        text = when {
            new?.repeat == true -> stringResource(R.string.setup_repeat_pin_text)
            new != null -> stringResource(R.string.pin_new_text)
            wait != null -> stringResource(R.string.pin_wait_text, waitText(wait.seconds))
            else -> stringResource(R.string.pin_enter_for_settings)
        },
        textColor = if (wait != null) AppColors.Error else AppColors.SecondText,
        entered = digits.length,
        message = message,
    ) { modifier ->
        Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
            NumberPad(
                onDigit = ::add, onDelete = { digits = digits.dropLast(1) }, extra = extra, enabled = wait == null,
            )
            // Also during a wait and with an unreadable PIN, so that nobody is stuck here.
            if (new == null) {
                Spacer(Modifier.height(20.dp))
                AppButton(stringResource(R.string.pin_forgot), model::forgotPin, Modifier.testTag("forgot_pin"), Lock)
            }
        }
    }
}

/** The time left of a wait, in minutes and seconds. */
@Composable
internal fun waitText(seconds: Long): String {
    val rest = (seconds % 60).toInt()
    return stringResource(R.string.pin_wait_time, (seconds / 60).toInt(), rest / 10, rest % 10)
}

/** The narrowest screen on which the number pad stands beside the text, as in the frames. Below, it stands under it. */
private val SIDE_BY_SIDE = 740.dp

internal val Lock by lazy {
    pathIcon("lock", 24f, "M5.5 22C4.7 22 4 21.3 4 20.5V9.65C4 8.85 4.7 8.15 5.5 8.15H7.25V5.75C7.25 3.1 9.35 1 12 1S16.75 3.1 16.75 5.75V8.15H18.5C19.3 8.15 20 8.85 20 9.65V20.5C20 21.3 19.3 22 18.5 22ZM8.75 8.15H15.25V5.75C15.25 3.95 13.8 2.5 12 2.5S8.75 3.95 8.75 5.75Z")
}

/**
 * The layout of a PIN entry, the same in the setup and in the prompt: the lock, the texts, the boxes with [entered] digits and
 * the [message], with the number [pad] beside or below them.
 */
@Composable
internal fun PinScreen(
    screen: String, title: String, text: String, textColor: Color, entered: Int, message: String?,
    pad: @Composable (Modifier) -> Unit,
) {
    val entry: @Composable (Modifier) -> Unit = { modifier ->
        Column(modifier) {
            Icon(Lock, contentDescription = null, Modifier.size(56.dp), tint = AppColors.Text)
            Spacer(Modifier.height(32.dp))
            Text(title, Modifier.testTag("title").fillMaxWidth(), style = AppText.Title, color = AppColors.Text)
            Spacer(Modifier.height(2.dp))
            Text(text, style = AppText.Body, color = textColor)
            Spacer(Modifier.height(38.dp))
            PinBoxes(entered)
            if (message != null) {
                Spacer(Modifier.height(12.dp))
                Text(message, Modifier.testTag("message").fillMaxWidth(), style = AppText.Body, color = AppColors.Error)
            }
        }
    }
    BoxWithConstraints(Modifier.testTag(screen).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val middle = maxWidth / 2
        if (maxWidth >= SIDE_BY_SIDE) {
            // The places of the frames, measured from the middle of the screen.
            Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                entry(Modifier.padding(start = middle - 370.dp, top = 258.dp, bottom = 16.dp).width(360.dp))
                pad(Modifier.padding(start = middle + 90.dp, top = 202.dp, bottom = 16.dp))
            }
        } else {
            Column(
                Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 48.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                entry(Modifier.widthIn(max = 360.dp).fillMaxWidth())
                Spacer(Modifier.height(32.dp))
                pad(Modifier)
            }
        }
    }
}

/** How many digits a PIN has. */
internal const val PIN_LENGTH = 4

/** The key at the bottom left of the number pad, such as Back or Cancel. [tag] is its test tag. */
internal class PadKey(val label: String, val tag: String, val onClick: () -> Unit)

/** An icon of the Figma frames with a square viewport of [size], for those that the frame of the app does not have. */
internal fun pathIcon(name: String, size: Float, path: String): ImageVector =
    ImageVector.Builder(name, defaultWidth = size.dp, defaultHeight = size.dp, viewportWidth = size, viewportHeight = size)
        .addPath(addPathNodes(path), pathFillType = PathFillType.EvenOdd, fill = SolidColor(Color.White))
        .build()

private val Backspace by lazy {
    pathIcon("backspace", 24f, "M14 13.05L16.27 15.32C16.57 15.62 17.02 15.62 17.32 15.32S17.62 14.55 17.32 14.25L15.05 12L17.3 9.75C17.6 9.45 17.6 9 17.3 8.7S16.52 8.4 16.22 8.7L14 10.95L11.72 8.67C11.42 8.37 10.97 8.37 10.67 8.67S10.37 9.45 10.67 9.75L12.95 12L10.67 14.25C10.37 14.55 10.37 15 10.67 15.3S11.45 15.6 11.75 15.3ZM8.75 20C8.3 20 7.8 19.75 7.55 19.4L2.67 12.9C2.27 12.36 2.27 11.64 2.67 11.1L7.52 4.6C7.8 4.2 8.25 4 8.72 4H20.52C21.34 4 22.02 4.68 22.02 5.5V18.5C22.02 19.32 21.34 20 20.52 20Z")
}

/** The number pad of the PIN screens, 280 dp wide. The keys have the tags `key_0` to `key_9` and `key_delete`. */
@Composable
internal fun NumberPad(
    onDigit: (Int) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, extra: PadKey? = null, enabled: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (column in 1..3) DigitKey(row * 3 + column, enabled, onDigit)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (extra == null) {
                Spacer(Modifier.size(KeyWidth, KeyHeight))
            } else {
                PadButton(extra.onClick, Modifier.testTag(extra.tag), enabled = true) {
                    Text(extra.label, style = AppText.Row, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
            DigitKey(0, enabled, onDigit)
            val delete = stringResource(R.string.common_delete_digit)
            PadButton(onDelete, Modifier.testTag("key_delete").semantics { contentDescription = delete }, enabled) {
                Icon(Backspace, contentDescription = null, Modifier.size(24.dp))
            }
        }
    }
}

private val KeyWidth = 88.dp
private val KeyHeight = 68.dp

@Composable
private fun DigitKey(digit: Int, enabled: Boolean, onDigit: (Int) -> Unit) {
    PadButton({ onDigit(digit) }, Modifier.testTag("key_$digit"), enabled) {
        Text(numberText(digit), style = AppText.Row.copy(fontSize = 20.sp, lineHeight = 26.sp))
    }
}

@Composable
private fun PadButton(onClick: () -> Unit, modifier: Modifier, enabled: Boolean, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.size(KeyWidth, KeyHeight),
        shape = RoundedCornerShape(8.dp),
        color = AppColors.Raised,
        contentColor = if (enabled) AppColors.Text else AppColors.Text.copy(alpha = 0.3f),
    ) {
        Box(Modifier.size(KeyWidth, KeyHeight), contentAlignment = Alignment.Center) { content() }
    }
}

/** The four boxes of a PIN with a dot for each digit [entered]. The boxes have the tags `digit_1` to `digit_4`. */
@Composable
internal fun PinBoxes(entered: Int, modifier: Modifier = Modifier) {
    val description = stringResource(R.string.common_digits_entered, numberText(entered), numberText(PIN_LENGTH))
    val shape = RoundedCornerShape(8.dp)
    Row(modifier.semantics { contentDescription = description }, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        repeat(PIN_LENGTH) { index ->
            // The box of the next digit has the stronger border.
            val next = index == entered
            Box(
                Modifier.testTag("digit_${index + 1}").size(56.dp, 64.dp)
                    .background(AppColors.Raised, shape)
                    .border(if (next) 2.dp else 1.dp, if (next) AppColors.Text else AppColors.SecondText, shape),
                contentAlignment = Alignment.Center,
            ) {
                if (index < entered) Box(Modifier.size(14.dp).background(AppColors.Text, CircleShape))
            }
        }
    }
}
