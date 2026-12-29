package app.suprnova.core.graph

import app.suprnova.core.sync.RealSyncQueue
import app.suprnova.core.sync.SyncParts
import app.suprnova.core.sync.SyncQueue

internal fun syncQueuePart(graph: CoreGraph): SyncQueue = RealSyncQueue(
    makeParts = {
        // An interrupted load may have left files, also if no list is due now.
        graph.listFiles
        SyncParts(
            runners = graph.listSteps + graph.sortSteps + graph.cleanupStep,
            guideRunners = { graph.guideSteps },
            jobs = graph.jobStore,
            lists = graph.catalogStore,
            choices = { graph.guideChoiceStore },
            settings = graph.settings,
            accounts = graph.accountStore,
            connections = graph.connections,
            now = graph.now,
        )
    },
    features = graph.features,
    scope = graph.scope,
)
