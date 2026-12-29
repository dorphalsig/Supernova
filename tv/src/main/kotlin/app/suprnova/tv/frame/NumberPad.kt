package app.suprnova.tv.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R
import app.suprnova.core.screens.numberText

/** The key at the bottom left of the number pad, such as Back or Cancel. [tag] is its test tag. */
class PadKey(val label: String, val tag: String, val onClick: () -> Unit)

private val DIGIT_KEYS = listOf(
    listOf(Key.Zero, Key.NumPad0), listOf(Key.One, Key.NumPad1), listOf(Key.Two, Key.NumPad2),
    listOf(Key.Three, Key.NumPad3), listOf(Key.Four, Key.NumPad4), listOf(Key.Five, Key.NumPad5),
    listOf(Key.Six, Key.NumPad6), listOf(Key.Seven, Key.NumPad7), listOf(Key.Eight, Key.NumPad8),
    listOf(Key.Nine, Key.NumPad9),
).flatMapIndexed { digit, keys -> keys.map { it to digit } }.toMap()

/**
 * The number pad of the PIN screens. The keys have the tags `key_0` to `key_9` and `key_delete`. The focus starts on 1.
 * The number keys of the remote also work. While not [enabled], only [extra] can be chosen and has the focus.
 *
 * @param below a button under the pad, in its middle. The number keys also work while it has the focus
 */
@Composable
fun NumberPad(
    onDigit: (Int) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, extra: PadKey? = null, enabled: Boolean = true,
    below: (@Composable () -> Unit)? = null,
) {
    val first = remember { FocusRequester() }
    val other = remember { FocusRequester() }
    LaunchedEffect(enabled) { if (enabled) first.requestFocus() else if (extra != null) other.requestFocus() }
    Column(
        modifier.onPreviewKeyEvent {
            val digit = DIGIT_KEYS[it.key]
            val delete = it.key == Key.Backspace || it.key == Key.Delete
            if (digit == null && !delete) return@onPreviewKeyEvent false
            if (enabled && it.type == KeyEventType.KeyDown && it.nativeKeyEvent.repeatCount == 0) {
                if (digit != null) onDigit(digit) else onDelete()
            }
            true
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (row in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (column in 1..3) {
                val digit = row * 3 + column
                DigitKey(digit, enabled, onDigit, if (digit == 1) Modifier.focusRequester(first) else Modifier)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (extra == null) {
                Spacer(Modifier.size(88.dp, 68.dp))
            } else {
                PadButton(extra.onClick, Modifier.testTag(extra.tag).focusRequester(other)) {
                    Text(extra.label, style = AppText.Key.copy(fontSize = 16.sp), textAlign = TextAlign.Center, maxLines = 2)
                }
            }
            DigitKey(0, enabled, onDigit)
            val delete = stringResource(R.string.common_delete_digit)
            PadButton(onDelete, Modifier.testTag("key_delete").semantics { contentDescription = delete }, enabled) {
                Icon(AppIcons.Backspace, contentDescription = null, Modifier.size(24.dp))
            }
        }
        if (below != null) Box(Modifier.padding(top = 12.dp)) { below() }
    }
}

@Composable
private fun DigitKey(digit: Int, enabled: Boolean, onDigit: (Int) -> Unit, modifier: Modifier = Modifier) {
    PadButton({ onDigit(digit) }, modifier.testTag("key_$digit"), enabled) { Text(numberText(digit), style = AppText.Key) }
}

@Composable
private fun PadButton(onClick: () -> Unit, modifier: Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        enabled = enabled,
        // A key that does nothing takes no focus.
        modifier = modifier.size(88.dp, 68.dp).focusProperties { canFocus = enabled },
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(8.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = AppColors.Raised,
            contentColor = AppColors.Text,
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
        ),
    ) {
        Box(Modifier.size(88.dp, 68.dp), contentAlignment = Alignment.Center) { content() }
    }
}

/** The four boxes of a PIN with a dot for each digit [entered]. The boxes have the tags `digit_1` to `digit_4`. */
@Composable
fun PinBoxes(entered: Int, modifier: Modifier = Modifier) {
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

const val PIN_LENGTH = 4
