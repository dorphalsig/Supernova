package app.suprnova.core.graph

import app.suprnova.core.images.Poster
import app.suprnova.core.images.RealPoster

internal fun posterPart(graph: CoreGraph): Poster = pictures(graph)

/** The loading of pictures, also of the backdrops. */
internal fun pictures(graph: CoreGraph) = RealPoster(
    loader = graph.pictureLoader,
    addresses = graph.addresses,
    hosts = graph.hostList,
    clients = graph.clients,
    connections = graph.connections,
    pictures = graph.pictureStore,
    device = graph.deviceFacts,
    now = graph.now,
    network = graph.network,
    background = graph.scope,
)
