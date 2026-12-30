package app.suprnova.core.graph

import app.suprnova.core.screens.MoviePageViewModel
import app.suprnova.core.screens.RealMoviePageViewModel

internal fun moviePageViewModelPart(graph: CoreGraph): MoviePageViewModel = RealMoviePageViewModel(
    gate = graph.gate,
    settings = graph.settings,
    movies = graph.movieStore,
    details = graph.detailsStore,
    history = graph.historyStore,
    api = graph.xcApi,
    connections = graph.connections,
    jobs = graph.jobStore,
    sync = graph.syncQueue,
    player = graph.titlePlayer,
    now = graph.now,
)
