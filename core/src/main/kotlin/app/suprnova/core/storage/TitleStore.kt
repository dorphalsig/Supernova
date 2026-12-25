package app.suprnova.core.storage

import app.suprnova.core.catalog.ChannelTitle
import app.suprnova.core.catalog.RawChannel
import app.suprnova.core.catalog.SortedChannel
import app.suprnova.core.common.AccountId
import app.suprnova.core.common.SeriesTitle
import app.suprnova.core.common.Written

interface TitleStore {
    suspend fun rawChannels(account: AccountId): List<RawChannel>
    suspend fun seriesTitles(account: AccountId): List<SeriesTitle>
    suspend fun sortingDue(account: AccountId, basis: SortBasis): Boolean     // channels changed, or another basis than the last sorting
    suspend fun saveChannels(account: AccountId, basis: SortBasis, sorted: List<SortedChannel>, titles: List<ChannelTitle>): Written<Unit>
}

data class SortBasis(val rulesVersion: Int, val referenceVersion: Long)
