package app.suprnova.core.graph

import app.suprnova.core.storage.AppDatabase
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.RealLiveStore

/** A test gives its own [database], because the one of the graph does not open on a computer. */
internal fun liveStorePart(graph: CoreGraph, database: AppDatabase = graph.database): LiveStore =
    RealLiveStore(database, graph.display, graph.zone)
