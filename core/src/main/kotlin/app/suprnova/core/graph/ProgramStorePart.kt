package app.suprnova.core.graph

import app.suprnova.core.storage.ProgramStore
import app.suprnova.core.storage.RealProgramStore

internal fun programStorePart(graph: CoreGraph): ProgramStore =
    RealProgramStore(graph.database, graph.liveStore, graph.display, graph.zone)
