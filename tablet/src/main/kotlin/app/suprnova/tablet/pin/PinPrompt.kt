package app.suprnova.tablet.pin

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import app.suprnova.core.R
import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.numberText
import app.suprnova.tablet.frame.AppColors
import app.suprnova.tablet.frame.AppText
import app.suprnova.tablet.frame.NotBuilt

/** The PIN prompt, a later story. */
@Composable
fun PinPrompt(model: PinViewModel, onCorrect: () -> Unit, onCancel: () -> Unit) {
    NotBuilt()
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
internal fun NumberPad(onDigit: (Int) -> Unit, onDelete: () -> Unit, modifier: Modifier = Modifier, extra: PadKey? = null) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        for (row in 0..2) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (column in 1..3) DigitKey(row * 3 + column, onDigit)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (extra == null) {
                Spacer(Modifier.size(KeyWidth, KeyHeight))
            } else {
                PadButton(extra.onClick, Modifier.testTag(extra.tag)) {
                    Text(extra.label, style = AppText.Row, textAlign = TextAlign.Center, maxLines = 2)
                }
            }
            DigitKey(0, onDigit)
            val delete = stringResource(R.string.common_delete_digit)
            PadButton(onDelete, Modifier.testTag("key_delete").semantics { contentDescription = delete }) {
                Icon(Backspace, contentDescription = null, Modifier.size(24.dp))
            }
        }
    }
}

private val KeyWidth = 88.dp
private val KeyHeight = 68.dp

@Composable
private fun DigitKey(digit: Int, onDigit: (Int) -> Unit) {
    PadButton({ onDigit(digit) }, Modifier.testTag("key_$digit")) {
        Text(numberText(digit), style = AppText.Row.copy(fontSize = 20.sp, lineHeight = 26.sp))
    }
}

@Composable
private fun PadButton(onClick: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = modifier.size(KeyWidth, KeyHeight),
        shape = RoundedCornerShape(8.dp),
        color = AppColors.Raised,
        contentColor = AppColors.Text,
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
