package app.suprnova.core.graph

import android.os.SystemClock
import android.provider.Settings
import app.suprnova.core.profiles.GateMemory

internal fun gateMemoryPart(graph: CoreGraph): GateMemory = RealGateMemory(
    pins = graph.pinVault,
    secrets = graph.secretReader,
    settings = { graph.settings },
    users = { graph.userStore },
    connections = { graph.connections },
    servers = { graph.servers },
    sync = { graph.syncQueue },
    sinceBoot = SystemClock::elapsedRealtime,
    bootCount = { Settings.Global.getInt(graph.context.contentResolver, Settings.Global.BOOT_COUNT, 0) },
)
