package app.suprnova.core.playback

import android.content.Context
import android.content.Intent
import androidx.lifecycle.Lifecycle
import app.suprnova.core.common.DeviceFacts
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ProfileType
import app.suprnova.core.common.SettingName
import app.suprnova.core.profiles.Gate
import app.suprnova.core.storage.PlayableChannel
import app.suprnova.core.storage.Settings
import app.suprnova.core.storage.UserStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/**
 * Follows [tuner] from its creation, and runs [RadioService] while a radio channel is in use. In every doubt it stops the
 * channel, because a stream that nobody sees keeps the one connection of the account.
 *
 * Creating it reads nothing and creates no player.
 *
 * @param appState the state of all activities together. Below STARTED, none of them is visible
 * @param scope runs on main and lives as long as the process
 */
internal class RealLeaving(
    private val context: Context,
    private val tuner: Tuner,
    private val movies: TitlePlayer,
    private val holder: PlayerHolder,
    private val gate: Gate,
    private val users: UserStore,
    private val settings: Settings,
    private val device: DeviceFacts,
    private val appState: StateFlow<Lifecycle.State>,
    scope: CoroutineScope,
) : Leaving {
    /** The type of the profile that watches. null: not read yet. */
    private var profile: ProfileType? = null

    /** What the media service shows and controls. null: the service does not run. */
    private var radio: RadioPlayer? = null

    init {
        scope.launch { tuner.state.collect { follow() } }
        // Only the stream says whether a radio channel has a picture.
        scope.launch { tuner.stream.collect { follow() } }
        scope.launch { appState.collect { follow() } }
        scope.launch {
            // Read ahead, because leave() has to answer at once.
            tuner.state.map { it.activeChannel()?.card?.title }.distinctUntilChanged().collectLatest { title ->
                profile = null
                if (title != null) profile = profileInUse()
            }
        }
    }

    override fun leave(pipAllowed: Boolean): LeaveAction {
        // A movie stops on every device, also a paused one or one on its way from the database. This comes before the
        // tuner, whose stop() would only take the stream away from the movie. The floating window comes with S39.
        movies.stop()
        val action = item()?.let { onLeave(device.type, profile ?: ProfileType.ADULT, it, pipAllowed) } ?: LeaveAction.STOP
        log.info("The user leaves the app: {}", action)
        // Also while nothing plays, because a channel can still be on its way from the database.
        if (action == LeaveAction.STOP) tuner.stop()
        return action
    }

    override fun hidden() = gate.hidden()

    override fun windowClosed() {
        // The same rule as for leaving, now without a window.
        leave(pipAllowed = false)
    }

    private suspend fun profileInUse(): ProfileType? =
        settings.get(SettingName.PROFILE_IN_USE)?.toLongOrNull()?.let { users.profile(ProfileId(it)).first().type }

    private fun item(): LeavingItem? {
        val state = tuner.state.value
        val channel = state.activeChannel() ?: return null
        // While a channel loads, its tracks are not known yet.
        val hasVideo = state !is PlayerState.Loading && tuner.stream.value?.hasVideo == true
        return if (channel.isRadio && !hasVideo) LeavingItem.RADIO else LeavingItem.VIDEO
    }

    private fun follow() {
        val item = item()
        if (item == LeavingItem.RADIO) keepRadio() else endRadio()
        // A radio channel can turn out to have a picture after the user left with its sound.
        if (item == LeavingItem.VIDEO && !appState.value.isAtLeast(Lifecycle.State.STARTED)) {
            log.info("A picture plays while the app is not visible, so it stops")
            tuner.stop()
        }
    }

    /** Starts the service at the first sound. A short interruption or another radio channel does not end it. */
    private fun keepRadio() {
        val state = tuner.state.value
        val name = state.activeChannel()?.card?.name.orEmpty()
        radio?.let { return it.show(name) }
        val player = holder.player ?: return
        // Without facts, the channel is just being stopped.
        if (state !is PlayerState.Playing || tuner.stream.value == null) return
        val new = RadioPlayer(player, name, tuner::stop)
        radio = new
        RadioService.radio = new
        try {
            context.startService(Intent(context, RadioService::class.java))
            log.info("The media service starts")
        } catch (e: IllegalStateException) {
            // Android allows no start in the background. Without the service it would end the sound at any time.
            log.warn("The media service cannot start, so the radio stops", e)
            tuner.stop()
        }
    }

    private fun endRadio() {
        val old = radio ?: return
        radio = null
        RadioService.radio = null
        old.detach()
        context.stopService(Intent(context, RadioService::class.java))
        log.info("The media service ends")
    }
}

/** The channel that uses the connection, or is about to. */
private fun PlayerState.activeChannel(): PlayableChannel? = when (this) {
    is PlayerState.Loading -> channel
    is PlayerState.Playing -> channel
    is PlayerState.Reconnecting -> channel
    PlayerState.Idle, is PlayerState.Stopped, is PlayerState.Locked -> null
}
