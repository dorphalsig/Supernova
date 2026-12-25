package app.suprnova.core.images

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.suprnova.core.common.LogoSource

// images
interface ChannelLogo { @Composable fun Show(source: LogoSource, modifier: Modifier) }   // logo on its plate, or two letters. Never an error
