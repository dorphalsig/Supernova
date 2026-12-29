package app.suprnova.core.screens

import androidx.compose.runtime.staticCompositionLocalOf
import app.suprnova.core.images.Backdrop
import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.images.LetterLogo
import app.suprnova.core.images.NoBackdrop
import app.suprnova.core.images.Poster
import app.suprnova.core.images.TitlePoster
import app.suprnova.core.playback.VideoArea

/** The activity sets it from CoreGraph, a test sets a fake. */
val LocalVideoArea = staticCompositionLocalOf<VideoArea> { error("No VideoArea is provided") }

/** The activity sets it from CoreGraph. Without a value it draws the two letters. */
val LocalChannelLogo = staticCompositionLocalOf<ChannelLogo> { LetterLogo }

/** The activity sets it from CoreGraph, a test sets a fake. Without a value it draws the title. */
val LocalPoster = staticCompositionLocalOf<Poster> { TitlePoster }

/** The activity sets it from CoreGraph, a test sets a fake. Without a value it shows nothing. */
val LocalBackdrop = staticCompositionLocalOf<Backdrop> { NoBackdrop }
