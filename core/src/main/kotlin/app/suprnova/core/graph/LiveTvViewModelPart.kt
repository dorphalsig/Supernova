package app.suprnova.core.graph

import app.suprnova.core.screens.LiveTvViewModel
import app.suprnova.core.screens.RealLiveTvViewModel

internal fun liveTvViewModelPart(graph: CoreGraph): LiveTvViewModel = RealLiveTvViewModel(
    gate = graph.gate,
    settings = graph.settings,
    users = graph.userStore,
    live = graph.liveStore,
    sync = graph.syncQueue,
    device = graph.deviceFacts,
    tuner = graph.tuner,
    now = graph.now,
)
