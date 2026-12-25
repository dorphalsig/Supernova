package app.suprnova.core.graph

import app.suprnova.core.common.Feature
import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.images.LetterLogo

internal fun channelLogoPart(graph: CoreGraph): ChannelLogo =
    if (Feature.GUIDE in graph.features) TODO("RealChannelLogo") else LetterLogo

/** Empties the memory and disk cache of the pictures. There are none yet. */
internal fun emptyPictureCache() = Unit
