package app.suprnova.core.images

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.suprnova.core.common.PosterSource

/** The picture of a movie, or its title on a plain area. Never an error. It fills the size that [modifier] gives. */
interface Poster { @Composable fun Show(source: PosterSource, modifier: Modifier) }

/** The title alone, for a test or a preview, and what the real poster shows without a picture. */
object TitlePoster : Poster {
    @Composable
    override fun Show(source: PosterSource, modifier: Modifier) {
        Box(modifier) { PlainTitle(source.title) }
    }
}

@Composable
internal fun PlainTitle(title: String) {
    Box(Modifier.fillMaxSize().background(Color(0xFF2E2C34)).padding(8.dp), contentAlignment = Alignment.Center) {
        BasicText(
            title,
            style = TextStyle(
                color = Color(0xFFF3F1F6), fontSize = 14.sp, lineHeight = 18.sp, textAlign = TextAlign.Center,
                lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None),
            ),
            maxLines = 4, overflow = TextOverflow.Ellipsis,
        )
    }
}
