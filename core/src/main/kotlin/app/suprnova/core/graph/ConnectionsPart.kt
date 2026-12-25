package app.suprnova.core.graph

import app.suprnova.core.connections.Connections
import app.suprnova.core.connections.RealConnections

internal fun connectionsPart(graph: CoreGraph): Connections = RealConnections()
