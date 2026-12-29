package app.suprnova.core.graph

import app.suprnova.core.sync.ListSteps
import app.suprnova.core.sync.StepRunner

internal fun listStepsPart(graph: CoreGraph): List<StepRunner> = listOf(
    ListSteps(
        connections = graph.connections,
        servers = graph.servers,
        api = { graph.xcApi },
        catalog = { graph.catalogStore },
        accounts = { graph.accountStore },
        now = graph.now,
        turns = graph.storeTurns,
    ),
)
