package app.suprnova.core.graph

import app.suprnova.core.screens.AppViewModel
import app.suprnova.core.screens.RealAppViewModel

internal fun appViewModelPart(graph: CoreGraph): AppViewModel = RealAppViewModel(
    settings = graph.settings,
    logFile = graph.logFile,
    accounts = graph.accountStore,
    hosts = { graph.hostList },
    connections = graph.connections,
    sync = graph.syncQueue,
    // The tuner creates the player itself, at the first channel.
    createPlayingParts = {
        graph.vault
        graph.hostList
        graph.tuner
    },
)
