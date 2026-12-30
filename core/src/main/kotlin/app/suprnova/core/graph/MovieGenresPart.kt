package app.suprnova.core.graph

import app.suprnova.core.catalog.MovieGenres
import app.suprnova.core.catalog.RealMovieGenres

internal fun movieGenresPart(graph: CoreGraph): MovieGenres = RealMovieGenres()
