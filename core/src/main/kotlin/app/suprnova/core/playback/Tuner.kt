package app.suprnova.core.playback

import androidx.media3.common.Player
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import app.suprnova.core.common.ListingId
import app.suprnova.core.common.TitleId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.OpenList
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.PlayableListing
import kotlinx.coroutines.flow.StateFlow

interface Tuner {                                                            // all functions on main, all return at once
    fun tune(filter: Filter, title: TitleId, list: OpenList, listing: ListingId? = null)
    fun step(up: Boolean)                                                    // next or previous channel in the current list
    fun useList(list: OpenList)                                              // for this viewing only
    fun retry()
    fun stopTrying()
    fun stop()
    fun selectAudio(id: String);  fun selectSubtitles(id: String?)
    val state: StateFlow<PlayerState>
    val list: StateFlow<OpenList?>                                            // the list in use. null when Idle
    val stream: StateFlow<StreamFacts?>
}

sealed interface PlayerState {
    data object Idle : PlayerState
    data class Loading(val channel: PlayableChannel) : PlayerState
    data class Playing(val channel: PlayableChannel, val listing: PlayableListing) : PlayerState
    data class Reconnecting(val channel: PlayableChannel, val attempt: Int) : PlayerState
    data class Stopped(val channel: PlayableChannel?, val cause: StopCause, val otherListing: PlayableListing?) : PlayerState   // channel null: ChannelGone
    data class Locked(val channel: PlayableChannel) : PlayerState
}

sealed interface StopCause {
    data object ChannelNotResponding : StopCause
    data class AllConnectionsInUse(val limit: Int) : StopCause
    data object ProviderUnreachable : StopCause
    data object NoNetwork : StopCause
    data object LoginRefused : StopCause
    data class AccountExpired(val expiresAt: Long?) : StopCause
    data object FormatNotSupported : StopCause
    data object UserStopped : StopCause
    data object ChannelGone : StopCause
    data object LoginUnreadable : StopCause
}

data class StreamFacts(val audio: List<TrackChoice>, val subtitles: List<TrackChoice>, val listings: List<PlayableListing>,
                       val current: ListingId, val soundNotSupported: Boolean, val hasVideo: Boolean)

data class TrackChoice(val id: String, val label: String, val selected: Boolean, val supported: Boolean)

class PlayerHolder { var player: Player? = null }                            // one in CoreGraph, only on main. Tuner fills it, VideoArea and the media service read it

class ChannelRetryPolicy : DefaultLoadErrorHandlingPolicy()
