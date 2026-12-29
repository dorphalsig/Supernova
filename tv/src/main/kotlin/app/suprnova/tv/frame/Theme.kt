package app.suprnova.tv.frame

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme

/** The colors of the app, see "Common rules" of the build spec. */
object AppColors {
    val Background = Color(0xFF121212)
    val Raised = Color(0xFF1E1D21)
    val High = Color(0xFF2E2C34)
    val Text = Color(0xFFF3F1F6)
    val SecondText = Color(0xFFBDB9C6)
    val Accent = Color(0xFF9E7BFF)
    val OnAccent = Color(0xFF160A33)
    val Live = Color(0xFF03DAC6)
    val Focus = Color(0xFFFFFFFF)
    val OnFocus = Color(0xFF141218)
    val Error = Color(0xFFFFB4AB)
    val LogoPlate = Color(0xFFECEAF0)
    val Border = Color(0xFF938F99)
}

/** The text styles of the frames. All use Roboto, the font of the device. */
object AppText {
    private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f) =
        TextStyle(
            fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp,
            // A single line is as high as its line height, as in Figma.
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )

    /** The name of a movie on its page. */
    val Display = style(40, 46, FontWeight.Bold)

    /** Title of a screen. */
    val Title = style(28, 34, FontWeight.Medium)

    /** Running text, such as the privacy notice. */
    val Body = style(16, 24)

    /** Label of a row, a message, a menu entry. */
    val Row = style(16, 24, FontWeight.Medium, 0.2f)

    /** Label of a button, chip or field. */
    val Label = style(14, 20, FontWeight.Medium, 0.1f)

    /** Second line, such as a time. */
    val Small = style(14, 20, spacing = 0.2f)

    /** Heading of a page beside a button, and of a section. */
    val Heading = style(20, 26, FontWeight.Medium)

    /** A key of the number pad. */
    val Key = style(20, 26, FontWeight.Medium)
}

@Composable
fun AppTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = AppColors.Accent,
            onPrimary = AppColors.OnAccent,
            background = AppColors.Background,
            onBackground = AppColors.Text,
            surface = AppColors.Background,
            onSurface = AppColors.Text,
            surfaceVariant = AppColors.High,
            onSurfaceVariant = AppColors.SecondText,
            inverseSurface = AppColors.Focus,
            inverseOnSurface = AppColors.OnFocus,
            error = AppColors.Error,
            border = AppColors.Border,
        ),
        content = content,
    )
}
