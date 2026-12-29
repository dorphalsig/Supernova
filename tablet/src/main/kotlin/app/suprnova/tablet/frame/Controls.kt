package app.suprnova.tablet.frame

import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntSize
import app.suprnova.core.R
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.SecureTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusProperties
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop

/**
 * The button of the frames. [primary] is the white one that carries a screen on. [modifier] carries the test tag.
 * The button is 40 dp high as in the frames. A finger reaches it on 48 dp, because Compose widens the touch area.
 */
@Composable
fun AppButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, primary: Boolean = false,
    // Frame T13 keeps the narrower start of a button with an icon on "Privacy", which has none.
    startPadding: Dp = if (icon == null) 16.dp else 12.dp,
    enabled: Boolean = true,
) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Button(
            onClick = onClick,
            modifier = modifier,
            enabled = enabled,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (primary) AppColors.Focus else AppColors.High.copy(alpha = 0.8f),
                contentColor = if (primary) AppColors.OnFocus else AppColors.Text.copy(alpha = 0.8f),
            ),
            contentPadding = PaddingValues(start = startPadding, end = 16.dp),
        ) {
            if (icon != null) {
                Icon(icon, contentDescription = null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
            }
            Text(text, style = AppText.Label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** "Check login and address", the way to the login form from a problem of the provider. */
@Composable
fun CheckLoginButton(onClick: () -> Unit) =
    AppButton(stringResource(R.string.common_check_login), onClick, Modifier.testTag("check_login"), AppIcons.Settings)

/** A round button with only an icon. [description] is what a screen reader says. */
@Composable
fun AppIconButton(icon: ImageVector, description: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        FilledIconButton(
            onClick = onClick,
            modifier = modifier.size(40.dp).semantics { contentDescription = description },
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = AppColors.High.copy(alpha = 0.8f),
                contentColor = AppColors.Text.copy(alpha = 0.8f),
            ),
        ) {
            Icon(icon, contentDescription = null, Modifier.size(20.dp))
        }
    }
}

/**
 * A labeled Material 3 text field. It starts with [text] and then reports each change of the user. The owner of the text
 * never changes it, it only keeps it. [error] stands below the field and marks it red,
 * [marked] marks it without a message.
 *
 * @param onAction Enter on a keyboard, or the action key of the on-screen keyboard
 */
@Composable
fun AppTextField(
    label: String,
    text: String,
    onTextChange: (String) -> Unit,
    focus: FocusRequester,
    onAction: () -> Unit,
    modifier: Modifier = Modifier,
    imeAction: ImeAction = ImeAction.Next,
    password: Boolean = false,
    keyboardType: KeyboardType = if (password) KeyboardType.Password else KeyboardType.Text,
    placeholder: String? = null,
    error: String? = null,
    marked: Boolean = false,
    enabled: Boolean = true,
    // How far below the box, in pixels, something belongs to the field that the keyboard must not cover either.
    reachBelow: () -> Int = { 0 },
) {
    // Not saved with the state of the activity, so that no password is written there. The owner has the text.
    val state = remember { TextFieldState(text) }
    val change by rememberUpdatedState(onTextChange)
    LaunchedEffect(state) { snapshotFlow { state.text.toString() }.drop(1).collect { change(it) } }

    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val red = error != null || marked
    val shape = RoundedCornerShape(8.dp)
    val outline = when {
        focused -> Modifier.border(2.dp, AppColors.Focus, shape)
        red -> Modifier.border(2.dp, AppColors.Error, shape)
        else -> Modifier
    }
    // When the keyboard makes the form smaller, Compose scrolls the focused area back into view. A text field names only its
    // cursor as that area, so the keyboard covered the lower edge of the box. The area is the whole field and, below it, its
    // error and what [reachBelow] names.
    var box by remember { mutableStateOf(IntSize.Zero) }
    var errorHeight by remember { mutableIntStateOf(0) }
    val wholeField = Modifier.focusProperties {
        val below = reachBelow() + if (error != null) errorHeight else 0
        focusRect = if (below == 0) FocusProperties.UnsetFocusRect
        else Rect(0f, 0f, box.width.toFloat(), (box.height + below).toFloat())
    }
    val field = Modifier.fillMaxWidth().heightIn(min = 56.dp).then(outline).focusRequester(focus).then(wholeField)
        .onSizeChanged { box = it }.semantics {
        contentDescription = label
        if (error != null) error(error)
    }
    val colors = TextFieldDefaults.colors(
        focusedContainerColor = AppColors.High, unfocusedContainerColor = AppColors.High,
        disabledContainerColor = AppColors.High,
        focusedTextColor = AppColors.Text, unfocusedTextColor = AppColors.Text, disabledTextColor = AppColors.SecondText,
        focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        disabledIndicatorColor = Color.Transparent, cursorColor = AppColors.Text,
    )
    val keyboard = KeyboardOptions(autoCorrectEnabled = false, keyboardType = keyboardType, imeAction = imeAction)
    val padding = PaddingValues(horizontal = 14.dp, vertical = 16.dp)
    val hint: (@Composable () -> Unit)? = placeholder?.let { { Text(it, style = AppText.Body, color = AppColors.Text) } }

    Column(modifier) {
        Text(label, style = AppText.Label, color = if (red) AppColors.Error else AppColors.SecondText, maxLines = 1)
        Spacer(Modifier.height(6.dp))
        if (password) {
            SecureTextField(
                state, field, enabled = enabled, textStyle = AppText.Body, keyboardOptions = keyboard,
                onKeyboardAction = { onAction() }, textObfuscationMode = TextObfuscationMode.Hidden,
                placeholder = hint, shape = shape, colors = colors, contentPadding = padding, interactionSource = interaction,
            )
        } else {
            TextField(
                state, field, enabled = enabled, textStyle = AppText.Body, keyboardOptions = keyboard,
                onKeyboardAction = { onAction() }, lineLimits = TextFieldLineLimits.SingleLine,
                placeholder = hint, shape = shape, colors = colors, contentPadding = padding, interactionSource = interaction,
            )
        }
        if (error != null) {
            Column(Modifier.onSizeChanged { errorHeight = it.height }) {
                Spacer(Modifier.height(4.dp))
                Text(error, style = AppText.Small, color = AppColors.Error)
            }
        }
    }
}
