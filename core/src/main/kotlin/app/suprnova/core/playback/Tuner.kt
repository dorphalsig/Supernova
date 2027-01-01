package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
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
                       val current: ListingId, val soundNotSupported: Boolean, val hasVideo: Boolean,
                       val pictureNotSupported: Boolean = false)

data class TrackChoice(val id: String, val label: String, val selected: Boolean, val supported: Boolean)

/** One in CoreGraph, only on main. Tuner fills it, VideoArea and the media service read it. */
class PlayerHolder {
    /** Compose state, because the picture area is on the screen before the first channel creates the player. */
    var player: Player? by mutableStateOf(null)

    /** A channel with a picture loads, plays or reconnects. [Tuner] sets it, [VideoArea] keeps the screen on. */
    internal var keepScreenOn: Boolean by mutableStateOf(false)

    /** The number of the stream that was opened last, for the lines about the picture area in the log. */
    internal var stream: Long = 0
}

/** Turns off the player's own retries, so that a refused channel gets no request that [Tuner] does not know of. */
@OptIn(UnstableApi::class)
class ChannelRetryPolicy : DefaultLoadErrorHandlingPolicy() {
    override fun getRetryDelayMsFor(loadErrorInfo: LoadErrorHandlingPolicy.LoadErrorInfo): Long = C.TIME_UNSET
}
