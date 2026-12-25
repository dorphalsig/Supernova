package app.suprnova.core.images

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import app.suprnova.core.common.LogoSource

/** The two letters of a channel on the light logo plate. The app shows it until the guide feature brings logos. */
object LetterLogo : ChannelLogo {
    @Composable
    override fun Show(source: LogoSource, modifier: Modifier) {
        Box(modifier.background(Color(0xFFECEAF0)), contentAlignment = Alignment.Center) {
            BasicText(source.letters, style = TextStyle(color = Color(0xFF141218), fontSize = 14.sp))
        }
    }
}
