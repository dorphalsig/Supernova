package app.suprnova.core.screens

import androidx.compose.runtime.staticCompositionLocalOf
import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.images.LetterLogo
import app.suprnova.core.playback.VideoArea

/** The activity sets it from CoreGraph, a test sets a fake. */
val LocalVideoArea = staticCompositionLocalOf<VideoArea> { error("No VideoArea is provided") }

/** The activity sets it from CoreGraph. Without a value it draws the two letters. */
val LocalChannelLogo = staticCompositionLocalOf<ChannelLogo> { LetterLogo }
