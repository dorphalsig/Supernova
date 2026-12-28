package app.suprnova.core.screens

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.parts.Calls
import app.suprnova.core.parts.FakeLiveStore
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.ChannelCard
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.GridPage
import app.suprnova.core.storage.GridRow
import app.suprnova.core.storage.ListFacts
import app.suprnova.core.storage.ListPlace
import app.suprnova.core.storage.LiveStore
import app.suprnova.core.storage.PageKey
import app.suprnova.core.storage.PageRequest
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.TopicRow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** A [FakeLiveStore] that pages through lists of title IDs. The IDs of a list ascend, and an ID is also its page key. */
class ChannelsInMemory(calls: Calls) : LiveStore by FakeLiveStore(calls) {
    val lists = mutableMapOf<ChannelList, List<Long>>()
    val offered = MutableStateFlow<List<ScopeCount>>(emptyList())

    /** The menu of each region. A region without an entry has no topics. */
    val menus = MutableStateFlow<Map<List<Scope>, List<TopicRow>>>(emptyMap())
    override val changes = MutableSharedFlow<Unit>()
    var withGuide = 0
    var goneTitle: Long? = null

    /** How long the topics of a region take. */
    var topicsTime = 0L

    /** How long each page takes. */
    var pageTime = 0L
    var pagesRead = 0

    override fun scopes(filter: Filter, account: AccountId): Flow<List<ScopeCount>> = offered
    override fun topics(filter: Filter, account: AccountId, scopes: List<Scope>): Flow<List<TopicRow>> =
        menus.map { it[scopes].orEmpty() }.onStart { delay(topicsTime) }

    override suspend fun facts(filter: Filter, account: AccountId, list: ChannelList, now: Long) =
        ListFacts(ids(list).size, withGuide, guideUntil = null, unnamedSlots = 0)

    override suspend fun page(filter: Filter, request: PageRequest): GridPage {
        pagesRead++
        delay(pageTime)
        val ids = ids(request.list.list)
        val after = request.after?.title
        val range = when {
            after == null -> 0 until minOf(PAGE, ids.size)
            request.backward -> ids.place(after).let { maxOf(0, it - PAGE) until it }
            else -> ids.place(after + 1).let { it until minOf(it + PAGE, ids.size) }
        }
        val rows = ids.subList(range.first, range.last + 1)
        return GridPage(
            rows.map(::row),
            next = rows.lastOrNull()?.takeIf { range.last < ids.lastIndex }?.let(::key),
            previous = rows.firstOrNull()?.takeIf { range.first > 0 }?.let(::key),
        )
    }

    override suspend fun find(filter: Filter, request: PageRequest, title: TitleId): ListPlace? {
        val ids = ids(request.list.list)
        val row = ids.binarySearch(title.value)
        return if (row < 0) null else ListPlace(row, ids.getOrNull(row - 1)?.let(::key))
    }

    private fun ids(list: ChannelList) = lists[list].orEmpty()
    private fun key(id: Long) = PageKey(0, 0, id, id)

    /** The place of the first ID that is not below [id]. */
    private fun List<Long>.place(id: Long) = binarySearch(id).let { if (it < 0) -it - 1 else it }

    private fun row(id: Long) = GridRow(
        ChannelCard(
            TitleId(id), number = null, name = "Channel $id", logo = LogoSource(AccountId(1), null, null, "C"), quality = Quality.HD,
            category = "", isFavorite = false, isGone = id == goneTitle, savedEntry = null, listings = emptyList(),
        ),
        programs = emptyList(), hasGuide = false, timesChecked = true, state = null,
    )

    private companion object {
        const val PAGE = 30
    }
}
