package app.suprnova.core.graph

import app.suprnova.core.common.VaultResult
import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.xc.RealAddresses
import app.suprnova.core.xc.RealXcApi
import app.suprnova.core.xc.XcApi

internal fun xcApiPart(graph: CoreGraph): XcApi = RealXcApi(
    savedLogin = { graph.secretReader.login(it) },
    client = { graph.clients.client(ClientPurpose.PROVIDER) },
    servers = graph.servers,
    // Addresses reads the saved login, which may have changed since the request. So this one reads the login of the request.
    marks = { account, login ->
        RealAddresses({ VaultResult.Ok(login) }, graph.servers, { graph.serverMemory.servers(it) }).marks(account)
    },
    allowTyped = { graph.hostList.allowTyped(it) },
    network = graph.network,
    files = graph.listFiles,
    playing = { graph.connections.playbackActive.value },
)
