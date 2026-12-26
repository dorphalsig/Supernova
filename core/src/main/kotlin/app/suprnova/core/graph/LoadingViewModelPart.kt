package app.suprnova.core.graph

import app.suprnova.core.screens.LoadingViewModel
import app.suprnova.core.screens.RealLoadingViewModel

internal fun loadingViewModelPart(graph: CoreGraph): LoadingViewModel = RealLoadingViewModel(
    gate = graph.gate,
    settings = graph.settings,
    live = graph.liveStore,
    sync = graph.syncQueue,
    hosts = graph.hostList,
    background = graph.scope,
)
