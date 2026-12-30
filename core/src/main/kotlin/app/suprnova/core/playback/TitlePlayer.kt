package app.suprnova.core.playback

import app.suprnova.core.common.MovieId
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.PlayableMovie
import kotlinx.coroutines.flow.StateFlow

/**
 * Plays movies with the same player as [Tuner]. All functions are called on main and return at once. It saves the place of the
 * movie by itself, also after its screen is gone.
 */
interface TitlePlayer {
    /** Stops the channel or the movie that plays, and starts [movie] at [fromMs]. The state stays Idle until the movie was read. */
    fun play(filter: Filter, movie: MovieId, fromMs: Long)

    /** Only while the movie is Playing. A long pause gives the connection back, and the state stays Paused. */
    fun pause()

    /** After a pause, also after one that the headphones or another app caused. */
    fun goOn()

    /** Jumps. Several calls in a row are one jump. Does nothing if [Progress.canSeek] is false. */
    fun seekTo(positionMs: Long)

    /** After Stopped: tries again at the last place. */
    fun retry()

    /** The user gives up waiting while the movie loads or reconnects. */
    fun stopTrying()

    /** Does nothing if no movie is open, so it never stops a channel. */
    fun stop()

    /** Plays the movie with the sound [id] of [tracks], and keeps its language for the profile. */
    fun selectAudio(id: String)

    /** Shows the subtitles [id] of [tracks], null: none. It keeps the choice for the profile. */
    fun selectSubtitles(id: String?)

    val state: StateFlow<TitleState>
    val progress: StateFlow<Progress>
    val tracks: StateFlow<MovieTracks>
}

/** The sound and the subtitles of the movie. Both are empty until its stream plays. */
data class MovieTracks(val audio: List<TrackChoice>, val subtitles: List<TrackChoice>)

/** What the movie does now. */
sealed interface TitleState {
    data object Idle : TitleState
    data class Loading(val movie: PlayableMovie) : TitleState

    /** @param waiting no picture moves, such as after a jump */
    data class Playing(val movie: PlayableMovie, val waiting: Boolean) : TitleState
    data class Paused(val movie: PlayableMovie) : TitleState
    data class Reconnecting(val movie: PlayableMovie, val attempt: Int) : TitleState

    /** @param movie null: ChannelGone */
    data class Stopped(val movie: PlayableMovie?, val cause: StopCause) : TitleState
    data class Ended(val movie: PlayableMovie) : TitleState
}

/** Where the movie is. @param durationMs 0: not known */
data class Progress(val positionMs: Long, val durationMs: Long, val canSeek: Boolean, val soundNotSupported: Boolean,
                    val pictureNotSupported: Boolean = false)
