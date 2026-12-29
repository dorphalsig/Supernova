package app.suprnova.core.graph

import app.suprnova.core.catalog.MovieLanguages
import app.suprnova.core.catalog.RealMovieLanguages

internal fun movieLanguagesPart(graph: CoreGraph): MovieLanguages = RealMovieLanguages()
