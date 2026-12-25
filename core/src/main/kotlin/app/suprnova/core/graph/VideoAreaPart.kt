package app.suprnova.core.graph

import app.suprnova.core.playback.RealVideoArea
import app.suprnova.core.playback.VideoArea

internal fun videoAreaPart(graph: CoreGraph): VideoArea = RealVideoArea(graph.playerHolder)
