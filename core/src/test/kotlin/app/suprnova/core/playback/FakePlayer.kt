@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/** A player that plays an address with a login, and counts who stops it. */
internal class FakePlayer : SimpleBasePlayer(Looper.getMainLooper()) {
    var idle = false
    var stops = 0

    fun refresh() = invalidateState()

    override fun getState(): State = State.Builder()
        .setAvailableCommands(Player.Commands.Builder().addAllCommands().build())
        .setPlaylist(listOf(MediaItemData.Builder("item").setMediaItem(MediaItem.fromUri("http://provider.invalid/live/user/password/1.ts")).build()))
        .setPlaybackState(if (idle) STATE_IDLE else STATE_READY)
        .setPlayWhenReady(true, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
        .build()

    override fun handleStop(): ListenableFuture<*> {
        stops++
        return Futures.immediateVoidFuture()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        stops++
        return Futures.immediateVoidFuture()
    }
}
