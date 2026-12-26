package app.suprnova.core.graph

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.GuideEntry
import app.suprnova.core.common.GuideNames
import app.suprnova.core.common.Written
import app.suprnova.core.storage.GuideRefresh
import app.suprnova.core.storage.GuideStore
import app.suprnova.core.storage.StoredProgram

/** Keeps nothing until the task of the guide store writes it. A write succeeds, because there is nothing to do. */
internal fun guideStorePart(graph: CoreGraph): GuideStore = object : GuideStore {
    override suspend fun beginRefresh(key: String, account: AccountId?) = Written.Ok(GuideRefresh(file = 0, key = key, number = 0))
    override suspend fun saveGuideChannels(refresh: GuideRefresh, channels: List<GuideNames>) =
        Written.Ok(emptyMap<String, GuideChannelId>())
    override suspend fun saveShifts(refresh: GuideRefresh, minutes: Map<GuideChannelId, Int?>) = Written.Ok(Unit)
    override suspend fun savePrograms(refresh: GuideRefresh, batch: List<StoredProgram>) = Written.Ok(Unit)
    override suspend fun finishRefresh(refresh: GuideRefresh) = Written.Ok(Unit)
    override suspend fun programs(channel: GuideChannelId, from: Long, to: Long) = emptyList<GuideEntry>()
    override suspend fun hasPrograms(key: String) = false
    override suspend fun publicFiles() = emptyList<String>()
    override suspend fun deleteFile(key: String) = Written.Ok(Unit)
}
