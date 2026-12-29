package app.suprnova.core.graph

import app.suprnova.core.images.ChannelLogo
import app.suprnova.core.images.LetterLogo
import app.suprnova.core.images.empty

/** The two letters, also with the feature GUIDE, until the task of the channel logos writes the pictures. */
internal fun channelLogoPart(graph: CoreGraph): ChannelLogo = LetterLogo

/** Empties the memory and disk cache of the pictures. */
internal fun emptyPictureCache(graph: CoreGraph) = graph.pictureLoader.empty()
