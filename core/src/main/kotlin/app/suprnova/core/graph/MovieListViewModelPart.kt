package app.suprnova.core.graph

import app.suprnova.core.screens.MovieListViewModel
import app.suprnova.core.screens.RealMovieListViewModel

internal fun movieListViewModelPart(graph: CoreGraph): MovieListViewModel =
    RealMovieListViewModel(gate = graph.gate, settings = graph.settings, movies = graph.movieStore)
