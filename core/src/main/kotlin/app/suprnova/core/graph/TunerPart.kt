package app.suprnova.core.graph

import app.suprnova.core.playback.ProgramLock
import app.suprnova.core.playback.RealTuner
import app.suprnova.core.playback.Tracks
import app.suprnova.core.playback.Tuner
import app.suprnova.core.playback.decodableQualities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.plus
import kotlinx.coroutines.withContext

internal fun tunerPart(graph: CoreGraph): Tuner {
    val decodable by lazy { decodableQualities() }
    return RealTuner(
        live = graph.liveStore,
        users = graph.userStore,
        settings = graph.settings,
        holder = graph.playerHolder,
        parts = graph.playbackParts,
        tracks = Tracks(graph.context, graph.userStore),
        programLock = ProgramLock(),
        // The first question asks Android about every decoder, which takes too long for main.
        decodable = { withContext(Dispatchers.Default) { decodable } },
        // immediate: a command takes effect before it returns, as far as it needs no other thread.
        scope = graph.scope + Dispatchers.Main.immediate,
    )
}
