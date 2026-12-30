package app.suprnova.core.screens

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.suprnova.core.common.Tunables
import app.suprnova.core.playback.TitlePlayer
import app.suprnova.core.playback.TitleState
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * Follows [player] and decides when the controls show and how far a jump goes. It lives as long as the activity and serves
 * each movie. Everything runs on main.
 *
 * @param clock measures how long a key is held
 */
class RealMoviePlayerViewModel(
    private val player: TitlePlayer,
    private val clock: TimeSource = TimeSource.Monotonic,
) : ViewModel(), MoviePlayerViewModel {
    private val shown = MutableStateFlow(MoviePlayerScreenState(player.state.value, player.progress.value, controlsVisible = false))
    override val state: StateFlow<MoviePlayerScreenState> get() = shown

    /** Hides the controls after a while. */
    private var controlsTime: Job? = null

    /** The first press of the key that is held, and its direction. */
    private var holdStart: TimeMark? = null
    private var holdForward = false

    init {
        viewModelScope.launch { player.state.collect(::follow) }
        viewModelScope.launch { player.progress.collect { progress -> shown.update { it.copy(progress = progress) } } }
        viewModelScope.launch { player.tracks.collect { tracks -> shown.update { it.copy(tracks = tracks) } } }
    }

    private fun follow(new: TitleState) {
        val before = shown.value.player
        shown.update { it.copy(player = new) }
        when (new) {
            // A movie that came back by itself after a drop shows no controls.
            is TitleState.Playing -> if (before !is TitleState.Playing && before !is TitleState.Reconnecting) touch()
            is TitleState.Paused -> touch()
            else -> {
                // The panel closes with a problem and at the end of the movie.
                shown.update { it.copy(optionsOpen = false) }
                setControls(false)
            }
        }
    }

    private fun setControls(visible: Boolean) {
        controlsTime?.cancel()
        shown.update { it.copy(controlsVisible = visible) }
    }

    override fun touch() {
        val now = shown.value.player
        if (now !is TitleState.Playing && now !is TitleState.Paused) return
        setControls(true)
        if (now is TitleState.Paused || shown.value.optionsOpen) return
        controlsTime = viewModelScope.launch {
            delay(Tunables.CONTROLS_TIME)
            setControls(false)
        }
    }

    override fun hideControls() {
        if (shown.value.player !is TitleState.Paused && !shown.value.optionsOpen) setControls(false)
    }

    override fun togglePause() {
        when (player.state.value) {
            is TitleState.Playing -> player.pause()
            is TitleState.Paused -> player.goOn()
            else -> return
        }
        touch()
    }

    override fun jump(forward: Boolean, held: Boolean) {
        val start = holdStart?.takeIf { held && holdForward == forward } ?: clock.markNow().also {
            holdStart = it
            holdForward = forward
        }
        val step = if (start.elapsedNow() >= Tunables.SEEK_HOLD_AFTER) Tunables.SEEK_HOLD_STEP else Tunables.SEEK_STEP
        val way = step.inWholeMilliseconds
        seekTo(player.progress.value.positionMs + if (forward) way else -way)
    }

    override fun seekTo(positionMs: Long) {
        player.seekTo(positionMs)
        touch()
    }

    override fun retry() = player.retry()

    override fun stopTrying() = player.stopTrying()

    override fun leave() = player.stop()

    override fun showOptions() {
        val now = shown.value.player
        if (now !is TitleState.Playing && now !is TitleState.Paused) return
        shown.update { it.copy(optionsOpen = true) }
        // Ends the time after which the controls would hide.
        setControls(true)
    }

    override fun closeOptions() {
        if (!shown.value.optionsOpen) return
        shown.update { it.copy(optionsOpen = false) }
        touch()
    }

    override fun chooseAudio(id: String) = player.selectAudio(id)

    override fun chooseSubtitles(id: String?) = player.selectSubtitles(id)
}
