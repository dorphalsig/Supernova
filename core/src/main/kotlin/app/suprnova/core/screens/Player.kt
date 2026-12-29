package app.suprnova.core.screens

import app.suprnova.core.common.ListingId
import app.suprnova.core.common.Message
import app.suprnova.core.common.TitleId
import app.suprnova.core.playback.PlayerState
import app.suprnova.core.playback.StreamFacts
import app.suprnova.core.storage.ChannelList
import app.suprnova.core.storage.GridRow
import app.suprnova.core.storage.NowNext
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.ScopeCount
import app.suprnova.core.storage.TopicRow
import kotlinx.coroutines.flow.StateFlow

interface PlayerViewModel {
    val state: StateFlow<PlayerScreenState>
    fun step(up: Boolean)
    fun digit(value: Int)
    fun showChannelList()
    fun showLists()
    fun showOptions()
    fun closePanel()
    fun chooseScope(scope: ScopeChoice)                                       // for this viewing only. The lists show its topics. Live TV and last_scope stay
    fun useList(list: ChannelList)
    fun watch(title: TitleId)
    fun showMore(forward: Boolean)                                            // of the channel list
    fun chooseQuality(listing: ListingId)
    fun chooseAudio(id: String)
    fun chooseSubtitles(id: String?)
    fun toggleFavorite()
    fun retry()
    fun stopTrying()
    fun otherListing()
    fun touch()
}

data class PlayerScreenState(val player: PlayerState, val nowNext: NowNext, val stream: StreamFacts?, val infoVisible: Boolean, val showHint: Boolean,
                             val panel: Panel, val channels: List<GridRow>, val scope: ScopeChoice, val scopes: List<ScopeCount>, val lists: List<TopicRow>, val list: OpenList?, val typedNumber: String?, val message: Message?) {
    enum class Panel { NONE, CHANNELS, LISTS, OPTIONS }
}
