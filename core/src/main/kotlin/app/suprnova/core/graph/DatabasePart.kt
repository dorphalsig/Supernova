package app.suprnova.core.graph

import app.suprnova.core.storage.AppDatabase

internal fun databasePart(graph: CoreGraph): AppDatabase = AppDatabase.open(graph.context)
