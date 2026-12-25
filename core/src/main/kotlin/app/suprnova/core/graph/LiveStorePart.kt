package app.suprnova.core.graph

import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.RealLiveStore

internal fun liveStorePart(graph: CoreGraph): LiveStore = RealLiveStore(graph.database, graph.store, graph.zone)
