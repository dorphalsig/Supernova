package app.suprnova.core.graph

import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.publicfiles.PublicFiles
import java.io.File

/**
 * Has no public files until the task of the downloads writes it. A download answers [FileResult.Saved] without writing
 * anything: there is nothing to do, and a failure would show as a problem of the load.
 */
internal fun publicFilesPart(graph: CoreGraph): PublicFiles = object : PublicFiles {
    override suspend fun download(address: String, target: File): FileResult = FileResult.Saved
    override suspend fun channelReference(folder: File) = null
    override suspend fun guideSources() = emptyList<Nothing>()
}
