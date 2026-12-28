package app.suprnova.tablet.frame

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.VideoPlace

/** The distance of the small picture from the edges. */
internal val SmallPictureMargin = 24.dp

/** The size of the small picture of the frames T1 and, on a narrower screen, P1. */
internal fun smallPictureSize(screenWidth: Dp) = if (screenWidth >= 1000.dp) DpSize(280.dp, 157.5.dp) else DpSize(240.dp, 135.dp)

/** The one video surface of the app. It stays in the tree, only its size and place change. */
@Composable
fun VideoLayer(place: VideoPlace) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val modifier = when (place) {
            VideoPlace.HIDDEN -> Modifier.size(0.dp)
            VideoPlace.SMALL -> Modifier.align(Alignment.BottomEnd).padding(SmallPictureMargin).size(smallPictureSize(maxWidth))
            VideoPlace.FULL -> Modifier.fillMaxSize()
        }
        LocalVideoArea.current.Show(modifier)
    }
}
