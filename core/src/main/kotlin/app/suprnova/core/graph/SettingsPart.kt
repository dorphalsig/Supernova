package app.suprnova.core.graph

import app.suprnova.core.storage.RealSettings
import app.suprnova.core.storage.Settings

internal fun settingsPart(graph: CoreGraph): Settings =
    RealSettings(graph.database, graph.cleanup, graph.scope, graph.display) { graph.deviceFacts.appVersion.endsWith("-test") }
