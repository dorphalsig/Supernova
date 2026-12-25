package app.suprnova.core.graph

import app.suprnova.core.catalog.Areas
import app.suprnova.core.storage.RealTitleStore
import app.suprnova.core.storage.TitleStore

internal fun titleStorePart(graph: CoreGraph): TitleStore =
    RealTitleStore(graph.database, graph.cleanup, graph.store, graph.now) { Areas.countries }
