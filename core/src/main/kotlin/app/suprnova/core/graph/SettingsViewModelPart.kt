package app.suprnova.core.graph

import app.suprnova.core.screens.RealSettingsViewModel
import app.suprnova.core.screens.SettingsViewModel

internal fun settingsViewModelPart(graph: CoreGraph): SettingsViewModel = RealSettingsViewModel(
    gate = graph.gate,
    passes = graph.passHolder,
    settings = graph.settings,
    accounts = graph.accountStore,
    vault = graph.vault,
    sync = graph.syncQueue,
    servers = graph.servers,
    connections = graph.connections,
    xcApi = graph.xcApi,
    catalog = graph.catalogStore,
    addresses = graph.typedAddress,
    device = graph.deviceFacts,
    zone = graph.zone,
    logFile = graph.logFile,
    openTarget = { graph.context.contentResolver.openOutputStream(it, "wt") },
)
