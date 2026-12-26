package app.suprnova.core.graph

import app.suprnova.core.storage.PictureStore
import app.suprnova.core.storage.RealPictureStore

internal fun pictureStorePart(graph: CoreGraph): PictureStore = RealPictureStore(graph.database, graph.cleanup, graph.store)
