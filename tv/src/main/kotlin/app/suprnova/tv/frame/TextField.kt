package app.suprnova.tv.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldDecorator
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text

/**
 * A labeled text field. The keyboard opens with OK, not by itself.
 *
 * @param error the message below the field. The field is marked red
 * @param marked red without a message
 * @param note a hint below the field that is no error
 */
@Composable
fun AppTextField(
    label: String,
    text: String,
    onTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    password: Boolean = false,
    error: String? = null,
    marked: Boolean = false,
    note: String? = null,
    enabled: Boolean = true,
    keyboardType: KeyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
) {
    // A password must not be written into the saved state of the activity. Its owner hands it in again.
    val state = if (password) remember { TextFieldState(text) } else rememberTextFieldState(text)
    OwnerSync(state, text, onTextChange)

    val focus = LocalFocusManager.current
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val red = error != null || marked
    val shape = RoundedCornerShape(8.dp)
    val outline = when {
        focused -> Modifier.border(3.dp, AppColors.Focus, shape)
        red -> Modifier.border(2.dp, AppColors.Error, shape)
        else -> Modifier
    }
    val field = Modifier.fillMaxWidth()
        // Up and Down leave the field. Without this they can move the cursor instead.
        .onPreviewKeyEvent {
            val direction = when (it.key) {
                Key.DirectionUp -> FocusDirection.Up
                Key.DirectionDown -> FocusDirection.Down
                else -> return@onPreviewKeyEvent false
            }
            if (it.type == KeyEventType.KeyDown) focus.moveFocus(direction)
            true
        }
        .semantics {
            contentDescription = label
            if (error != null) error(error)
        }
    val style = AppText.Body.copy(color = AppColors.Text)
    val cursor = SolidColor(AppColors.Text)
    val keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboardType, showKeyboardOnFocus = false)
    val box = TextFieldDecorator { inner ->
        Box(
            Modifier.fillMaxWidth().height(44.dp).background(AppColors.High, shape).then(outline).padding(horizontal = 14.dp),
            contentAlignment = Alignment.CenterStart,
        ) { inner() }
    }

    Column(modifier) {
        Text(label, style = AppText.Label, color = if (red) AppColors.Error else AppColors.SecondText, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        if (password) {
            BasicSecureTextField(
                state, field, enabled = enabled, textStyle = style, keyboardOptions = keyboard,
                interactionSource = interaction, cursorBrush = cursor, decorator = box,
                textObfuscationMode = TextObfuscationMode.Hidden,
            )
        } else {
            BasicTextField(
                state, field, enabled = enabled, textStyle = style, keyboardOptions = keyboard,
                interactionSource = interaction, cursorBrush = cursor, decorator = box,
                lineLimits = TextFieldLineLimits.SingleLine,
            )
        }
        val below = error ?: note
        if (below != null) {
            Spacer(Modifier.height(4.dp))
            Text(below, style = AppText.Small, color = if (error != null) AppColors.Error else AppColors.SecondText)
        }
    }
}

/**
 * Keeps [state] and the [text] of the owner equal. The owner may give a typed text back late, after the user has typed
 * on. Such an old text must not replace the newer one, so the field remembers what it handed over.
 */
@Composable
private fun OwnerSync(state: TextFieldState, text: String, onTextChange: (String) -> Unit) {
    val change by rememberUpdatedState(onTextChange)
    // The last content of the field that is known here. Other content comes from the user.
    var known by remember { mutableStateOf(text) }
    // What the owner got and has not given back yet, oldest first.
    val handedOver = remember { mutableListOf<String>() }
    LaunchedEffect(text) {
        val echo = handedOver.indexOf(text)
        if (echo >= 0) {
            // The owner can skip texts, so the older ones are done with too.
            handedOver.subList(0, echo + 1).clear()
        } else if (text != known) {
            // A change by the owner itself.
            handedOver.clear()
            known = text
            state.setTextAndPlaceCursorAtEnd(text)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != known) {
                known = it
                handedOver += it
                change(it)
            }
        }
    }
}
