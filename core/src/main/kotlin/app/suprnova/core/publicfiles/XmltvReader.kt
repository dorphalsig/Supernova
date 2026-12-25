package app.suprnova.core.publicfiles

import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import java.io.File

interface XmltvReader {
    suspend fun read(file: File, onChannels: suspend (List<GuideNames>) -> Unit, onProgram: suspend (GuideEntry) -> Unit): GuideReadResult
}

data class GuideReadResult(val complete: Boolean, val programs: Int, val skipped: Int)
