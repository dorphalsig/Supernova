package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.Sport
import app.suprnova.core.common.Written
import app.suprnova.core.guide.TypedProgram

interface GuideStore {
    suspend fun beginRefresh(key: String, account: AccountId?): Written<GuideRefresh>
    suspend fun saveGuideChannels(refresh: GuideRefresh, channels: List<GuideNames>): Written<Map<String, GuideChannelId>>
    suspend fun saveShifts(refresh: GuideRefresh, minutes: Map<GuideChannelId, Int?>): Written<Unit>
    suspend fun savePrograms(refresh: GuideRefresh, batch: List<StoredProgram>): Written<Unit>
    suspend fun finishRefresh(refresh: GuideRefresh): Written<Unit>
    suspend fun programs(channel: GuideChannelId, from: Long, to: Long): List<GuideEntry>
    suspend fun hasPrograms(key: String): Boolean                             // programs that end after now
    suspend fun publicFiles(): List<String>                                   // keys of the stored public files
    suspend fun deleteFile(key: String): Written<Unit>                        // with all its programs
}

data class GuideRefresh(val file: Long, val key: String, val number: Long)

data class StoredProgram(val channel: GuideChannelId, val entry: GuideEntry, val typed: TypedProgram, val sport: Sport?)
