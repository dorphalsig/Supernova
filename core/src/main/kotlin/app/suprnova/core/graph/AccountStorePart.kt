package app.suprnova.core.graph

import app.suprnova.core.storage.AccountStore
import app.suprnova.core.storage.RealAccountStore

internal fun accountStorePart(graph: CoreGraph): AccountStore = RealAccountStore(graph.database, graph.cleanup, { graph.gate }, graph.display, graph.now)
