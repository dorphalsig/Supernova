package app.suprnova.tv.frame

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.SelectableSurfaceDefaults
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import app.suprnova.core.R

/** The button of the frames. [modifier] carries the test tag. */
@Composable
fun AppButton(
    text: String, onClick: () -> Unit, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true,
    // Frames 15 and 15p keep the narrower start of a button with an icon on "Privacy" and "Back", which have none.
    startPadding: Dp = if (icon == null) 16.dp else 12.dp,
    // More than one where the place is narrow and a long language needs it.
    lines: Int = 1,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        scale = ButtonDefaults.scale(focusedScale = 1.1f),
        colors = ButtonDefaults.colors(
            containerColor = AppColors.High.copy(alpha = 0.8f),
            contentColor = AppColors.Text.copy(alpha = 0.8f),
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
        ),
        contentPadding = PaddingValues(start = startPadding, end = 16.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, style = AppText.Label, maxLines = lines, overflow = TextOverflow.Ellipsis)
    }
}

/** "Check login and address", the way to the login form from a problem of the provider. */
@Composable
fun CheckLoginButton(onClick: () -> Unit, modifier: Modifier = Modifier) = AppButton(
    stringResource(R.string.common_check_login), onClick, modifier.testTag("check_login"), AppIcons.Settings,
)

/** A choice in a row of chips. */
@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        selected = selected,
        onClick = onClick,
        modifier = modifier.height(36.dp),
        shape = SelectableSurfaceDefaults.shape(shape),
        scale = SelectableSurfaceDefaults.scale(focusedScale = 1.1f),
        colors = SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AppColors.SecondText,
            selectedContainerColor = AppColors.Accent,
            selectedContentColor = AppColors.OnAccent,
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
            focusedSelectedContainerColor = AppColors.Focus,
            focusedSelectedContentColor = AppColors.OnFocus,
        ),
        border = SelectableSurfaceDefaults.border(
            border = Border(BorderStroke(1.dp, AppColors.Border), shape = shape),
            selectedBorder = Border.None,
            focusedBorder = Border.None,
            focusedSelectedBorder = Border.None,
        ),
    ) {
        Box(Modifier.height(36.dp).padding(horizontal = 16.dp), contentAlignment = Alignment.Center) {
            Text(text, style = AppText.Label, maxLines = 1)
        }
    }
}

/** A row of a list or a menu, with an optional value at the end. */
@Composable
fun ListRow(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    value: String? = null,
    selected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
) {
    val shape = RoundedCornerShape(8.dp)
    Surface(
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick,
        modifier = modifier.height(48.dp),
        shape = SelectableSurfaceDefaults.shape(shape),
        scale = SelectableSurfaceDefaults.scale(focusedScale = 1.05f),
        colors = SelectableSurfaceDefaults.colors(
            containerColor = Color.Transparent,
            contentColor = AppColors.Text,
            selectedContainerColor = AppColors.High,
            selectedContentColor = AppColors.Text,
            focusedContainerColor = AppColors.Focus,
            focusedContentColor = AppColors.OnFocus,
            focusedSelectedContainerColor = AppColors.Focus,
            focusedSelectedContentColor = AppColors.OnFocus,
        ),
    ) {
        Row(Modifier.height(48.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = AppText.Row, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (value != null) {
                Spacer(Modifier.width(8.dp))
                // Grey, except on the white of the focus.
                val content = LocalContentColor.current
                Text(value, style = AppText.Label, color = if (content == AppColors.OnFocus) content else AppColors.SecondText, maxLines = 1)
            }
        }
    }
}
