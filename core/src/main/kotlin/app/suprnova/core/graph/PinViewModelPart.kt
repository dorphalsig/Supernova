package app.suprnova.core.graph

import app.suprnova.core.screens.PinViewModel
import app.suprnova.core.screens.RealPinViewModel

internal fun pinViewModelPart(graph: CoreGraph): PinViewModel = RealPinViewModel(graph.gate, graph.passHolder, graph.settings, graph.accountStore, graph.syncQueue)
