package app.suprnova.core.graph

import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.xc.RealServers
import app.suprnova.core.xc.Servers

internal fun serversPart(graph: CoreGraph): Servers = RealServers(
    savedLogin = { graph.secretReader.login(it) },
    client = { graph.clients.client(ClientPurpose.PROVIDER) },
    memory = graph.serverMemory,
    allowTyped = { graph.hostList.allowTyped(it) },
    now = graph.now,
    network = graph.network,
)
