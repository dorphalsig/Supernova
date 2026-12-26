package app.suprnova.core.graph

import app.suprnova.core.hosts.Clients
import app.suprnova.core.hosts.RealClients
import app.suprnova.core.hosts.RealHostList

internal fun clientsPart(graph: CoreGraph): Clients = RealClients(graph.hostList as RealHostList)
