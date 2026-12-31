package app.suprnova.tablet.frame

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun rememberLetterBubble(letter: String?, isScrolling: Boolean): String? {
    var shown by remember { mutableStateOf<String?>(null) }
    var previous by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(letter, isScrolling) {
        if (letter == null) {
            previous = null
        } else if (letter != previous) {
            val before = previous
            previous = letter
            if (before != null) {
                shown = letter
            }
        }
        if (!isScrolling && shown != null) {
            val last = shown
            delay(650)
            if (shown == last) shown = null
        }
    }
    return shown
}

@Composable
internal fun LetterBubble(letter: String?, modifier: Modifier = Modifier) {
    letter?.let {
        Surface(
            modifier = modifier.testTag("letter_bubble").size(56.dp),
            shape = CircleShape,
            color = AppColors.High,
            shadowElevation = 8.dp,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(it, color = AppColors.Text, style = AppText.Heading)
            }
        }
    }
}
