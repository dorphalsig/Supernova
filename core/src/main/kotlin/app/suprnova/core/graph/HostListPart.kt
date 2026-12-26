package app.suprnova.core.graph

import app.suprnova.core.hosts.HostList
import app.suprnova.core.hosts.RealHostList
import kotlinx.coroutines.plus

internal fun hostListPart(graph: CoreGraph): HostList = RealHostList(
    accounts = { graph.accountStore },
    hosts = { graph.hostStore },
    settings = { graph.settings },
    gate = { graph.gate },
    publicHosts = graph.publicHosts,
    scope = graph.scope + graph.network,
)
