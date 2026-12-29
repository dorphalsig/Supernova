package app.suprnova.core.images

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.suprnova.core.common.PosterSource

/** The wide picture behind a movie, or nothing. Never an error. It fills the size that [modifier] gives. */
interface Backdrop { @Composable fun Show(source: PosterSource, modifier: Modifier) }

/** The empty area alone, for a test or a preview. */
object NoBackdrop : Backdrop {
    @Composable
    override fun Show(source: PosterSource, modifier: Modifier) = Box(modifier)
}
