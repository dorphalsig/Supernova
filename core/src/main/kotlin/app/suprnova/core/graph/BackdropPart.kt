package app.suprnova.core.graph

import app.suprnova.core.images.Backdrop
import app.suprnova.core.images.RealBackdrop

internal fun backdropPart(graph: CoreGraph): Backdrop = RealBackdrop(pictures(graph))
