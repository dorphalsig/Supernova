package app.suprnova.core.graph

import app.suprnova.core.screens.PlayerViewModel
import app.suprnova.core.screens.RealPlayerViewModel

internal fun playerViewModelPart(graph: CoreGraph): PlayerViewModel = RealPlayerViewModel(
    gate = graph.gate,
    settings = graph.settings,
    users = graph.userStore,
    live = graph.liveStore,
    programs = graph.programStore,
    device = graph.deviceFacts,
    tuner = graph.tuner,
    now = graph.now,
)
