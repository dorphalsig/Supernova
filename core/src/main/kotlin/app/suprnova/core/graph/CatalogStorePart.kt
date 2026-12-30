package app.suprnova.core.graph

import app.suprnova.core.storage.CatalogStore
import app.suprnova.core.storage.RealCatalogStore

internal fun catalogStorePart(graph: CoreGraph): CatalogStore = RealCatalogStore(graph.database, graph.cleanup, graph.movieTitles, graph.movieLanguages, graph.movieGenres, graph.store, graph.now)
