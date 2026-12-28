package app.suprnova.tablet.frame

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.suprnova.core.screens.LocalVideoArea
import app.suprnova.core.screens.VideoPlace

/** The one video surface of the app. It stays in the tree, only its size and place change. */
@Composable
fun VideoLayer(place: VideoPlace) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val modifier = when (place) {
            VideoPlace.HIDDEN -> Modifier.size(0.dp)
            // The small picture of the frames T1 and, on a narrower screen, P1.
            VideoPlace.SMALL -> Modifier.align(Alignment.BottomEnd).padding(24.dp)
                .then(if (maxWidth >= 1000.dp) Modifier.size(280.dp, 157.5.dp) else Modifier.size(240.dp, 135.dp))
            VideoPlace.FULL -> Modifier.fillMaxSize()
        }
        LocalVideoArea.current.Show(modifier)
    }
}
