package app.suprnova.core.graph

import app.suprnova.core.common.DeviceFacts

internal fun deviceFactsPart(graph: CoreGraph): DeviceFacts = RealDeviceFacts(graph.context)
