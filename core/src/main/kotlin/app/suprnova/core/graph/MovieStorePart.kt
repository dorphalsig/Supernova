package app.suprnova.core.graph

import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.RealMovieStore

internal fun movieStorePart(graph: CoreGraph): MovieStore = RealMovieStore(graph.database, graph.movieTitles, graph.display)
