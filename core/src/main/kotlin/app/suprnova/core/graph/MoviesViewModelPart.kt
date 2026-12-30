package app.suprnova.core.graph

import app.suprnova.core.screens.MoviesViewModel
import app.suprnova.core.screens.RealMoviesViewModel

internal fun moviesViewModelPart(graph: CoreGraph): MoviesViewModel = RealMoviesViewModel(
    gate = graph.gate,
    settings = graph.settings,
    movies = graph.movieStore,
    history = graph.historyStore,
    catalog = graph.catalogStore,
    jobs = graph.jobStore,
    sync = graph.syncQueue,
    users = graph.userStore,
    languages = graph.movieLanguages,
    device = graph.deviceFacts,
)
