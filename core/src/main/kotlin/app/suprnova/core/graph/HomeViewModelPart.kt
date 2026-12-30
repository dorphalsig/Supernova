package app.suprnova.core.graph

import app.suprnova.core.screens.HomeViewModel
import app.suprnova.core.screens.RealHomeViewModel

internal fun homeViewModelPart(graph: CoreGraph): HomeViewModel = RealHomeViewModel(
    gate = graph.gate,
    settings = graph.settings,
    live = graph.liveStore,
    movies = graph.movieStore,
    history = graph.historyStore,
    catalog = graph.catalogStore,
    sync = graph.syncQueue,
    users = graph.userStore,
    languages = graph.movieLanguages,
    device = graph.deviceFacts,
    tuner = graph.tuner,
    now = graph.now,
)
