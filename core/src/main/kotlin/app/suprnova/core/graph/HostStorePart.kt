package app.suprnova.core.graph

import app.suprnova.core.storage.HostStore
import app.suprnova.core.storage.RealHostStore

internal fun hostStorePart(graph: CoreGraph): HostStore = RealHostStore(graph.database, graph.cleanup, graph.store, graph.now)
