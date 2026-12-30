package app.suprnova.core.graph

import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.RealHistoryStore

internal fun historyStorePart(graph: CoreGraph): HistoryStore =
    RealHistoryStore(graph.database, graph.cleanup, graph.movieTitles, graph.display)
