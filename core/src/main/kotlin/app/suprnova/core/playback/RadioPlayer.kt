@file:OptIn(UnstableApi::class)

package app.suprnova.core.playback

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.SimpleBasePlayer
import androidx.media3.common.util.UnstableApi
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

/**
 * The radio channel as Android sees it in the media notification: a name, and a sound that can only be stopped.
 *
 * It is not [source] itself, because Android shows the media item of a player to other apps, and the address of a stream
 * holds the login. A pause has to close the connection too, which only [Tuner] can do.
 *
 * @param source the player of the app. It is neither stopped nor released here
 * @param endChannel ends the channel and closes its connection
 */
internal class RadioPlayer(private val source: Player, private var name: String, private val endChannel: () -> Unit) :
    SimpleBasePlayer(source.applicationLooper) {
    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) = invalidateState()
    }

    init {
        source.addListener(listener)
    }

    /** Shows the [name] of the channel. */
    fun show(name: String) {
        if (name == this.name) return
        this.name = name
        invalidateState()
    }

    /** Stops following the player of the app. */
    fun detach() = source.removeListener(listener)

    override fun getState(): State {
        val item = MediaItem.Builder().setMediaMetadata(MediaMetadata.Builder().setTitle(name).build()).build()
        return State.Builder()
            .setAvailableCommands(COMMANDS)
            .setPlaylist(listOf(MediaItemData.Builder(ITEM).setMediaItem(item).setIsDynamic(true).build()))
            // Between two attempts to reconnect the player is idle. The channel goes on, so the service has to as well.
            .setPlaybackState(if (source.playbackState == STATE_READY) STATE_READY else STATE_BUFFERING)
            .setPlayWhenReady(source.playWhenReady, PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST)
            .setPlaybackSuppressionReason(source.playbackSuppressionReason)
            .build()
    }

    override fun handleSetPlayWhenReady(playWhenReady: Boolean): ListenableFuture<*> {
        if (!playWhenReady) endChannel()
        return Futures.immediateVoidFuture()
    }

    override fun handleStop(): ListenableFuture<*> {
        endChannel()
        return Futures.immediateVoidFuture()
    }

    private companion object {
        const val ITEM = "radio"
        val COMMANDS: Player.Commands = Player.Commands.Builder()
            .addAll(COMMAND_PLAY_PAUSE, COMMAND_STOP, COMMAND_GET_CURRENT_MEDIA_ITEM, COMMAND_GET_TIMELINE, COMMAND_GET_METADATA)
            .build()
    }
}
