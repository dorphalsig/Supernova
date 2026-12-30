package app.suprnova.core.graph

import app.suprnova.core.playback.RealTitlePlayer
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.playback.Tracks
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus

internal fun titlePlayerPart(graph: CoreGraph): TitlePlayer = RealTitlePlayer(
    holder = graph.playerHolder,
    parts = graph.playbackParts,
    stopTuner = { graph.tuner.stop() },
    movies = graph.movieStore,
    details = graph.detailsStore,
    history = graph.historyStore,
    trackChoice = Tracks(graph.context, graph.userStore),
    // immediate: a command takes effect before it returns, as far as it needs no other thread.
    scope = graph.scope + Dispatchers.Main.immediate,
)
