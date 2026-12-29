package app.suprnova.core.graph

import app.suprnova.core.catalog.MovieTitles
import app.suprnova.core.catalog.RealMovieTitles

internal fun movieTitlesPart(graph: CoreGraph): MovieTitles = RealMovieTitles()
