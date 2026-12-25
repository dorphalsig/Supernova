package app.suprnova.core.graph

import app.suprnova.core.common.Written
import app.suprnova.core.storage.Cleanup

/** Frees nothing until the task of the cleanup writes it. So the stores work, and a full storage is reported at once. */
internal fun cleanupPart(graph: CoreGraph): Cleanup = object : Cleanup {
    override suspend fun weekly(): Written<Unit> = Written.Ok(Unit)
    override suspend fun freeSpace(): Boolean = false
}
