package app.suprnova.core.screens

import android.icu.text.MeasureFormat
import android.icu.util.Measure
import android.icu.util.MeasureUnit
import app.suprnova.core.playback.MovieTracks
import app.suprnova.core.playback.Progress
import app.suprnova.core.playback.TitleState
import app.suprnova.core.storage.PlayableMovie
import java.util.Locale
import kotlinx.coroutines.flow.StateFlow

/** The logic of the movie player, for TV and tablet. `MoviePageViewModel.play` starts the movie. */
interface MoviePlayerViewModel {
    val state: StateFlow<MoviePlayerScreenState>
    fun togglePause()

    /** One jump back or forward. [held]: a repeat of a key that is held. After a while such a repeat jumps further. */
    fun jump(forward: Boolean, held: Boolean)

    /** The bar on the tablet, when the finger is lifted. */
    fun seekTo(positionMs: Long)

    /** Any key or tap: the controls show again for `CONTROLS_TIME`. */
    fun touch()

    /** Hides the controls of a movie that plays. During a pause they stay. */
    fun hideControls()
    fun retry()
    fun stopTrying()

    /** Stops the movie. */
    fun leave()

    /** Opens the panel for sound and subtitles. While it is open, the controls stay. */
    fun showOptions()
    fun closeOptions()
    fun chooseAudio(id: String)

    /** null: no subtitles. */
    fun chooseSubtitles(id: String?)
}

/** [controlsVisible] is true only while the movie plays or is paused. */
data class MoviePlayerScreenState(
    val player: TitleState, val progress: Progress, val controlsVisible: Boolean,
    val tracks: MovieTracks = MovieTracks(emptyList(), emptyList()), val optionsOpen: Boolean = false,
)

/** The movie of a state. Null when Idle, and for a movie that is gone. */
val TitleState.movie: PlayableMovie? get() = when (this) {
    TitleState.Idle -> null
    is TitleState.Loading -> movie
    is TitleState.Playing -> movie
    is TitleState.Paused -> movie
    is TitleState.Reconnecting -> movie
    is TitleState.Stopped -> movie
    is TitleState.Ended -> movie
}

/** A place in a movie or its length, such as `24:52` or `1:24:52`, in the digits of the device's language. */
fun placeText(milliseconds: Long): String {
    val seconds = milliseconds / 1000
    val parts = listOfNotNull(
        (seconds / 3600).takeIf { it > 0 }?.let { Measure(it, MeasureUnit.HOUR) },
        Measure(seconds / 60 % 60, MeasureUnit.MINUTE),
        Measure(seconds % 60, MeasureUnit.SECOND),
    )
    return MeasureFormat.getInstance(Locale.getDefault(), MeasureFormat.FormatWidth.NUMERIC).formatMeasures(*parts.toTypedArray())
}
