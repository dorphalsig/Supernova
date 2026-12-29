package app.suprnova.core.graph

import app.suprnova.core.hosts.ClientPurpose
import app.suprnova.core.playback.PlaybackParts
import app.suprnova.core.playback.StreamPlayer

/** One object for channels and movies, because they share the one player. */
internal fun playbackPartsPart(graph: CoreGraph) = PlaybackParts(
    accounts = graph.accountStore,
    connections = graph.connections,
    servers = graph.servers,
    api = graph.xcApi,
    device = graph.deviceFacts,
    client = { graph.clients.client(ClientPurpose.STREAM) },
    streams = StreamPlayer(graph.context, graph.playerHolder),
    now = graph.now,
)
