package app.suprnova.core.graph

import app.suprnova.core.storage.UserStore
import app.suprnova.core.storage.RealUserStore

internal fun userStorePart(graph: CoreGraph): UserStore = RealUserStore(graph.database, graph.cleanup, graph.display)
