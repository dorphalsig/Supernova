package app.suprnova.core.graph

import androidx.lifecycle.ProcessLifecycleOwner
import app.suprnova.core.playback.Leaving
import app.suprnova.core.playback.RealLeaving
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus

internal fun leavingPart(graph: CoreGraph): Leaving = RealLeaving(
    context = graph.context,
    tuner = graph.tuner,
    movies = graph.titlePlayer,
    holder = graph.playerHolder,
    gate = graph.gate,
    users = graph.userStore,
    settings = graph.settings,
    device = graph.deviceFacts,
    appState = ProcessLifecycleOwner.get().lifecycle.currentStateFlow,
    // immediate: the service follows a channel before the next event of the activity.
    scope = graph.scope + Dispatchers.Main.immediate,
)
