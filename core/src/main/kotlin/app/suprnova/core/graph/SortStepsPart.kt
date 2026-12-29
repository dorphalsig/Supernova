package app.suprnova.core.graph

import app.suprnova.core.sync.SortSteps
import app.suprnova.core.sync.StepRunner
import java.io.File

internal fun sortStepsPart(graph: CoreGraph): List<StepRunner> = listOf(
    SortSteps(
        publicFiles = { graph.publicFiles },
        rules = { graph.channelRulesMaker },
        titles = { graph.titleStore },
        folder = File(graph.context.filesDir, "reference"),
        store = graph.store,
        now = graph.now,
        zone = graph.zone,
        turns = graph.storeTurns,
    ),
)
