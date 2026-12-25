package app.suprnova.tv.frame

import androidx.compose.foundation.layout.Box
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
    Box(Modifier.fillMaxSize()) {
        val modifier = when (place) {
            VideoPlace.HIDDEN -> Modifier.size(0.dp)
            VideoPlace.SMALL -> Modifier.align(Alignment.TopEnd).padding(top = 24.dp, end = 48.dp).size(160.dp, 90.dp)
            VideoPlace.FULL -> Modifier.fillMaxSize()
        }
        LocalVideoArea.current.Show(modifier)
    }
}
