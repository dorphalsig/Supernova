package app.suprnova.core.playback

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

interface VideoArea { @Composable fun Show(modifier: Modifier) }             // the only video surface, one per activity
