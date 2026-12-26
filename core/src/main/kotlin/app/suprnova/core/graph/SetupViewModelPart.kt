package app.suprnova.core.graph

import app.suprnova.core.screens.RealSetupViewModel
import app.suprnova.core.screens.SetupViewModel

internal fun setupViewModelPart(graph: CoreGraph): SetupViewModel = RealSetupViewModel(
    gate = graph.gate,
    settings = graph.settings,
    accounts = graph.accountStore,
    users = graph.userStore,
    vault = graph.vault,
    connections = graph.connections,
    servers = graph.servers,
    addresses = graph.typedAddress,
    sync = graph.syncQueue,
    device = graph.deviceFacts,
    zone = graph.zone,
)
