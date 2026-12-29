package app.suprnova.tablet.frame

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.sp

/** The colors of the app, see "Common rules" of the build spec. */
object AppColors {
    val Background = Color(0xFF121212)
    val Raised = Color(0xFF1E1D21)
    val High = Color(0xFF2E2C34)
    val Text = Color(0xFFF3F1F6)
    val SecondText = Color(0xFFBDB9C6)
    val Accent = Color(0xFF9E7BFF)
    val OnAccent = Color(0xFF160A33)
    val Focus = Color(0xFFFFFFFF)
    val OnFocus = Color(0xFF141218)
    val Error = Color(0xFFFFB4AB)
    val Border = Color(0xFF938F99)
    val Live = Color(0xFF03DAC6)
}

/** The text styles of the frames. All use Roboto, the font of the device. */
object AppText {
    private fun style(size: Int, line: Int, weight: FontWeight = FontWeight.Normal, spacing: Float = 0f) =
        TextStyle(
            fontSize = size.sp, lineHeight = line.sp, fontWeight = weight, letterSpacing = spacing.sp,
            // A single line is as high as its line height, as in Figma.
            lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
        )

    /** Title of a movie on its page. */
    val Display = style(45, 52, FontWeight.Bold)

    /** Title of a screen. */
    val Title = style(28, 34, FontWeight.Medium)

    /** Heading of a page beside a button, and of a section. */
    val Heading = style(20, 26, FontWeight.Medium)

    /** Running text, and the text of a field. */
    val Body = style(16, 24)

    /** Heading of a paragraph. */
    val Row = style(16, 20, FontWeight.Medium)

    /** Label of a button or field. */
    val Label = style(14, 20, FontWeight.Medium, 0.1f)

    /** Name of an entry of the rail or the bottom bar. */
    val Navigation = style(12, 16, FontWeight.Medium, 0.3f)

    /** Second line, such as a note or an error. */
    val Small = style(14, 20)
}

/** Material 3 in the colors of the app. */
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
            error = AppColors.Error,
            outline = AppColors.Border,
        ),
        content = content,
    )
}
