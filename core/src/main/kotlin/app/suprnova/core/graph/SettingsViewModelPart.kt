package app.suprnova.core.graph

import app.suprnova.core.screens.RealSettingsViewModel
import app.suprnova.core.screens.SettingsViewModel

internal fun settingsViewModelPart(graph: CoreGraph): SettingsViewModel = RealSettingsViewModel(
    gate = graph.gate,
    passes = graph.passHolder,
    settings = graph.settings,
    accounts = graph.accountStore,
    vault = graph.vault,
    sync = graph.syncQueue,
    appVersion = graph.deviceFacts.appVersion,
)
