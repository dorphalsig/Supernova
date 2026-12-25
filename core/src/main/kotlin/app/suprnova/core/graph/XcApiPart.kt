package app.suprnova.core.graph

import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.xc.RealXcApi
import app.suprnova.core.xc.XcApi

internal fun xcApiPart(graph: CoreGraph): XcApi = RealXcApi(
    savedLogin = { graph.secretReader.login(it) },
    client = { graph.clients.client(ClientPurpose.PROVIDER) },
    servers = graph.servers,
    withMarks = { account, address -> graph.addresses.withMarks(account, address) },
    allowTyped = { graph.hostList.allowTyped(it) },
    network = graph.network,
)
