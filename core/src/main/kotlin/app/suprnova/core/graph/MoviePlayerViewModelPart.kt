package app.suprnova.core.graph

import app.suprnova.core.screens.MoviePlayerViewModel
import app.suprnova.core.screens.RealMoviePlayerViewModel

internal fun moviePlayerViewModelPart(graph: CoreGraph): MoviePlayerViewModel = RealMoviePlayerViewModel(graph.titlePlayer)
