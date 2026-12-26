package app.suprnova.core.graph

import app.suprnova.core.xc.Addresses
import app.suprnova.core.xc.RealAddresses

internal fun addressesPart(graph: CoreGraph): Addresses = RealAddresses(
    savedLogin = { graph.secretReader.login(it) },
    servers = graph.servers,
    accountServers = { graph.serverMemory.servers(it) },
)
