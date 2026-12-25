package app.suprnova.core.graph

import app.suprnova.core.catalog.NameIndexMaker
import app.suprnova.core.catalog.RealNameIndexMaker

internal fun nameIndexMakerPart(graph: CoreGraph): NameIndexMaker = RealNameIndexMaker()
