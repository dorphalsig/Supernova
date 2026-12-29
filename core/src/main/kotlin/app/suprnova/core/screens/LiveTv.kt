package app.suprnova.core.screens

import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Message
import app.suprnova.core.common.SyncProblem
import app.suprnova.core.common.Topic
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Scope
import app.suprnova.core.common.TitleId
import app.suprnova.core.storage.ListFacts
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.Chip
import app.suprnova.core.storage.EventRow
import app.suprnova.core.storage.GridProgram
import app.suprnova.core.storage.GridRow
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.TopicRow
import java.time.LocalDate
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

interface LiveTvViewModel {
    val state: StateFlow<LiveTvState>
    val playerOpens: SharedFlow<Unit>          // the screen goes to full-screen video. After watch and after a typed number
    fun open(list: ChannelList)
    fun chooseScope(scope: ScopeChoice)
    fun chooseChip(chip: Chip?)
    fun jumpToNow()
    fun jumpToEvening()
    fun jumpToDay(day: LocalDate)
    fun setOnlyWithGuide(on: Boolean)
    fun focus(title: TitleId, time: Long)
    fun showMore(forward: Boolean)
    fun moveTime(forward: Boolean)
    fun watch(title: TitleId, listing: ListingId? = null)
    fun digit(value: Int)
    fun toggleFavorite(title: TitleId)
    fun removeGone(savedEntry: Long)
    fun startMove(savedEntry: Long)
    fun moveTo(row: Int)
    fun finishMove(save: Boolean)
    fun openUnnamedSlots(open: Boolean)
    fun leave()                                // to Settings: stops the channel
}

sealed interface ScopeChoice { data class One(val scope: Scope) : ScopeChoice;  data object MyRegions : ScopeChoice }

data class LiveTvState(
    val scope: ScopeChoice, val scopes: List<ScopeCount>, val topics: List<TopicRow>, val list: ChannelList,
    val layout: Layout, val chips: List<Chip>, val chip: Chip?, val moving: Moving?,
    val rows: List<GridRow>, val firstRow: Int,                              // place of rows[0] in the whole list, from 0
    val events: List<EventRow>, val unnamed: UnnamedSlots,
    val windowStart: Long, val now: Long, val eveningLabel: Evening, val days: List<LocalDate>, val onlyWithGuide: Boolean,
    val details: GridProgram?, val focused: TitleId?, val playing: TitleId?, val guideAge: Long?,
    val typedNumber: String?, val message: Message?, val status: ScreenStatus,
    val problem: SyncProblem?) {                                            // see loginProblem
    enum class Layout { GRID, PLAIN_LIST }
}

data class UnnamedSlots(val count: Int, val isOpen: Boolean, val rows: List<GridRow>)   // rows: empty while closed

data class Moving(val savedEntry: Long, val row: Int, val count: Int)          // row from 0 in the whole list. `rows` shows the new order

data class Evening(val at: Long, val isTomorrow: Boolean)

enum class ScreenStatus { LOADING, READY, EMPTY, STILL_LOADING_CATALOG }

/** Whether [list] shows as a plain list instead of a grid, see "Topic and layout" in the build spec. */
fun isPlainList(list: ChannelList, facts: ListFacts): Boolean = when (list) {
    is ChannelList.Favorites, is ChannelList.Recent, is ChannelList.All -> false
    is ChannelList.InTopic -> list.chip == Chip.AlwaysOn || when (list.topic) {
        Topic.ALWAYS_ON, Topic.RADIO, Topic.OTHER -> true
        // Without channels there is no channel with a guide either.
        else -> facts.channels == 0 || facts.withGuide.toDouble() / facts.channels < Tunables.PLAIN_LIST_SHARE
    }
}
