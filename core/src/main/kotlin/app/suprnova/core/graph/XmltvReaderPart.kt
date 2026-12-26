package app.suprnova.core.graph

import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.publicfiles.GuideReadResult
import app.suprnova.core.publicfiles.XmltvReader
import java.io.File

/** Reads nothing until the task of the reader writes it. Not complete, so that nobody replaces stored programs with it. */
internal fun xmltvReaderPart(graph: CoreGraph): XmltvReader = object : XmltvReader {
    override suspend fun read(file: File, onChannels: suspend (List<GuideNames>) -> Unit, onProgram: suspend (GuideEntry) -> Unit) =
        GuideReadResult(complete = false, programs = 0, skipped = 0)
}
