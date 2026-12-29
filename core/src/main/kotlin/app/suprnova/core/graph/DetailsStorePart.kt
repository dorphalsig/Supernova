package app.suprnova.core.graph

import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.RealDetailsStore

internal fun detailsStorePart(graph: CoreGraph): DetailsStore =
    RealDetailsStore(graph.database, graph.cleanup, graph.store, graph.display)
