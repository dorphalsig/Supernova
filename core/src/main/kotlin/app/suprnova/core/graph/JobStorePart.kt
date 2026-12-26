package app.suprnova.core.graph

import app.suprnova.core.storage.JobStore
import app.suprnova.core.storage.RealJobStore

internal fun jobStorePart(graph: CoreGraph): JobStore = RealJobStore(graph.database, graph.cleanup, graph.store, graph.now)
