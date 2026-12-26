package app.suprnova.core.graph

import app.suprnova.core.profiles.Gate
import app.suprnova.core.profiles.RealGate

internal fun gatePart(graph: CoreGraph): Gate = RealGate { graph.gateMemory }
