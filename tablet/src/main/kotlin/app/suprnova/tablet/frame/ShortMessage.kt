package app.suprnova.tablet.frame

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import app.suprnova.core.common.Message
import app.suprnova.core.screens.textOf

/**
 * The short message of a screen, at the bottom. It takes no touch. A screen calls it last, over its whole area.
 * The view model clears [message].
 */
@Composable
fun ShortMessage(message: Message?) {
    if (message == null) return
    val shape = RoundedCornerShape(8.dp)
    Box(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier.testTag("message").semantics { liveRegion = LiveRegionMode.Polite }
                .heightIn(min = 48.dp).background(AppColors.High, shape).border(1.dp, AppColors.Border, shape)
                .padding(horizontal = 24.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(textOf(message), style = AppText.Row, color = AppColors.Text)
        }
    }
}
