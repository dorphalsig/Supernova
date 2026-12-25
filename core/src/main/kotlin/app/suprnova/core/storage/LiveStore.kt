package app.suprnova.core.storage

import app.suprnova.core.common.AccountId
import app.suprnova.core.common.CountryState
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.LogoSource
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.Quality
import app.suprnova.core.common.Scope
import app.suprnova.core.common.Sport
import app.suprnova.core.common.StreamFormat
import app.suprnova.core.common.TitleId
import app.suprnova.core.common.Topic
import app.suprnova.core.profiles.Filter
import kotlinx.coroutines.flow.Flow

interface LiveStore {
    fun scopes(filter: Filter, account: AccountId): Flow<List<ScopeCount>>
    fun topics(filter: Filter, account: AccountId, scopes: List<Scope>): Flow<List<TopicRow>>    // a channel in several scopes counts once
    suspend fun facts(filter: Filter, account: AccountId, list: ChannelList, now: Long): ListFacts
    suspend fun page(filter: Filter, request: PageRequest): GridPage
    suspend fun find(filter: Filter, request: PageRequest, title: TitleId): ListPlace?   // where a channel is in the list. null: not in it
    suspend fun chips(filter: Filter, account: AccountId, scopes: List<Scope>, topic: Topic?, now: Long): List<Chip>   // null: All topics. Only chips with channels
    suspend fun channelToPlay(filter: Filter, title: TitleId, now: Long): PlayableChannel?   // null: not visible or gone
    suspend fun channelByNumber(filter: Filter, account: AccountId, number: Int): TitleId?   // several: the first one in "All topics"
    suspend fun neighbor(filter: Filter, account: AccountId, list: OpenList, now: Long, from: TitleId, step: Int): TitleId?   // null: the list has no other channel
    val changes: Flow<Unit>                                                   // live or program changed
}

data class ScopeCount(val scope: Scope, val channels: Int)

data class TopicRow(val list: ChannelList, val channels: Int)

data class ListFacts(val channels: Int, val withGuide: Int, val guideUntil: Long?, val unnamedSlots: Int)   // unnamedSlots: only for SPORTS, otherwise 0

sealed interface ChannelList {
    data class Favorites(val profile: ProfileId) : ChannelList
    data class Recent(val profile: ProfileId) : ChannelList
    data class InTopic(val scopes: List<Scope>, val topic: Topic, val chip: Chip? = null) : ChannelList
    data class All(val scopes: List<Scope>, val chip: Chip.OfCountry? = null) : ChannelList
}

data class OpenList(val list: ChannelList, val onlyWithGuide: Boolean)       // a list as the user sees it. onlyWithGuide is always false for a plain list

data class PageRequest(val account: AccountId, val list: OpenList, val after: PageKey?, val from: Long, val to: Long,
                       val now: Long, val backward: Boolean = false)

data class PageKey(val scopeIndex: Int, val topic: Int, val place: Long, val title: Long)

data class ListPlace(val row: Int, val before: PageKey?)                      // row from 0. before: the key of the row before it, null for row 0

data class GridPage(val rows: List<GridRow>, val next: PageKey?, val previous: PageKey?)

data class GridRow(val channel: ChannelCard, val programs: List<GridProgram>, val hasGuide: Boolean, val timesChecked: Boolean,
                   val state: String?)                                        // name of the state in LOCAL. null: none, or another topic

data class ChannelCard(val title: TitleId,                                    // a favorite that is gone has minus its savedEntry
                       val number: Int?, val name: String, val logo: LogoSource, val quality: Quality,
                       val category: String, val isFavorite: Boolean, val isGone: Boolean, val savedEntry: Long?,   // savedEntry: only in Favorites
                       val listings: List<PlayableListing>)                   // the lowest number first

data class GridProgram(val start: Long, val stop: Long, val name: String?, val description: String?, val genre: String?, val isMatch: Boolean, val locked: Boolean)

data class NowNext(val now: GridProgram?, val next: GridProgram?)

data class Schedule(val programs: List<GridProgram>, val timesChecked: Boolean)

data class EventRow(val channel: ChannelCard, val name: String, val start: Long?, val stop: Long?, val sport: Sport?)

sealed interface Chip {
    data class OfSport(val sport: Sport) : Chip
    data object LocalNews : Chip
    data object AlwaysOn : Chip                                               // "24/7" in Kids, Movies and Entertainment
    data class State(val state: CountryState) : Chip
    data class Theme(val name: String) : Chip
    data class ProviderCategory(val id: String, val name: String) : Chip
    data class OfCountry(val code: String) : Chip                             // in an area, such as Arabic
}

data class PlayableChannel(val card: ChannelCard, val account: AccountId, val format: StreamFormat, val askAgainAt: Long?, val lockedNow: Boolean, val isRadio: Boolean)

data class PlayableListing(val listing: ListingId, val providerId: Long, val quality: Quality, val rawName: String)
