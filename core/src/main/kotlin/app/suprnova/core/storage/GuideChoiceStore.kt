package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.GuideChannelId
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.guide.ChannelForGuide
import app.suprnova.core.guide.Choice
import kotlinx.coroutines.flow.SharedFlow

interface GuideChoiceStore {
    suspend fun channelsForGuide(account: AccountId): List<ChannelForGuide>
    suspend fun saveCandidates(refresh: GuideRefresh, titles: Set<TitleId>, candidates: Map<TitleId, StoredCandidate>): Written<Unit>   // titles: they lose their old candidate of this file
    suspend fun candidates(account: AccountId): Map<TitleId, List<StoredCandidate>>     // of all files
    suspend fun choices(account: AccountId): Map<TitleId, Choice>
    suspend fun saveChoices(account: AccountId, choices: Map<TitleId, Choice>): Written<Unit>
    suspend fun filesInUse(account: AccountId): Set<String>                   // keys of the files that at least one channel uses
    val changed: SharedFlow<Set<TitleId>>                                    // titles with another guide
}

data class StoredCandidate(val file: String, val guideChannel: GuideChannelId, val byNameOnly: Boolean, val timesChecked: Boolean)
