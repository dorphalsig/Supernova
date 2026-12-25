package app.suprnova.core.parts

import app.suprnova.core.catalog.ChannelReference
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.publicfiles.FileResult
import app.suprnova.core.publicfiles.GuideReadResult
import app.suprnova.core.publicfiles.GuideSource
import app.suprnova.core.publicfiles.PublicFiles
import app.suprnova.core.publicfiles.XmltvReader
import java.io.File

class FakePublicFiles(val calls: Calls = Calls()) : PublicFiles {
    override suspend fun download(address: String, target: File): FileResult = calls.answer("download", address, target)
    override suspend fun channelReference(folder: File): ChannelReference? = calls.answer("channelReference", folder)
    override suspend fun guideSources(): List<GuideSource> = calls.answer("guideSources")
}

class FakeXmltvReader(val calls: Calls = Calls()) : XmltvReader {
    override suspend fun read(
        file: File,
        onChannels: suspend (List<GuideNames>) -> Unit,
        onProgram: suspend (GuideEntry) -> Unit,
    ): GuideReadResult = calls.answer("read", file, onChannels, onProgram)
}
