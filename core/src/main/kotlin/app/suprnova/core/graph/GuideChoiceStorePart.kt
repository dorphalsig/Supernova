package app.suprnova.core.graph

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Written
import app.suprnova.core.guide.ChannelForGuide
import app.suprnova.core.guide.Choice
import app.suprnova.core.storage.GuideChoiceStore
import app.suprnova.core.storage.GuideRefresh
import app.suprnova.core.storage.StoredCandidate
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** No channel has a guide until the task of this store writes it. A write succeeds, because there is nothing to do. */
internal fun guideChoiceStorePart(graph: CoreGraph): GuideChoiceStore = object : GuideChoiceStore {
    override suspend fun channelsForGuide(account: AccountId) = emptyList<ChannelForGuide>()
    override suspend fun saveCandidates(refresh: GuideRefresh, titles: Set<TitleId>, candidates: Map<TitleId, StoredCandidate>) =
        Written.Ok(Unit)
    override suspend fun candidates(account: AccountId) = emptyMap<TitleId, List<StoredCandidate>>()
    override suspend fun choices(account: AccountId) = emptyMap<TitleId, Choice>()
    override suspend fun saveChoices(account: AccountId, choices: Map<TitleId, Choice>) = Written.Ok(Unit)
    override suspend fun filesInUse(account: AccountId) = emptySet<String>()
    override val changed = MutableSharedFlow<Set<TitleId>>().asSharedFlow()
}
