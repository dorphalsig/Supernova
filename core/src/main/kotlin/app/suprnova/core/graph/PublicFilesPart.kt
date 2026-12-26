package app.suprnova.core.graph

import app.suprnova.core.publicfiles.PublicFiles
import app.suprnova.core.publicfiles.RealPublicFiles

internal fun publicFilesPart(graph: CoreGraph): PublicFiles = RealPublicFiles(
    clients = graph.clients,
    reader = graph.referenceReader,
    sources = { graph.context.assets.open("guide-sources.json") },
    network = graph.network,
)
