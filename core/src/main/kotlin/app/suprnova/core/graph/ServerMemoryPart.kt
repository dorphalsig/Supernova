package app.suprnova.core.graph

import app.suprnova.core.xc.ServerMemory

internal fun serverMemoryPart(graph: CoreGraph): ServerMemory = RealServerMemory { graph.accountStore }
