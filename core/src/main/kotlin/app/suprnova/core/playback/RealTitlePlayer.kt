package app.suprnova.core.playback

import androidx.media3.common.Player
import app.suprnova.core.common.MovieId
import app.suprnova.core.common.ProfileId
import app.suprnova.core.common.ServerAddress
import app.suprnova.core.common.Tunables
import app.suprnova.core.common.Written
import app.suprnova.core.connections.Permit
import app.suprnova.core.profiles.Filter
import app.suprnova.core.storage.DetailsStore
import app.suprnova.core.storage.HistoryStore
import app.suprnova.core.storage.MovieStore
import app.suprnova.core.storage.Place
import app.suprnova.core.storage.PlayableMovie
import kotlin.math.abs
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.slf4j.LoggerFactory

private val log = LoggerFactory.getLogger("playback")

/** How often the place changes on the screen while the movie plays. */
private val PROGRESS_STEP = 500.milliseconds

/** A jump stays this far before the end, so that the user still sees where he is. */
private const val BEFORE_END_MS = 5_000L
private val NOTHING = Progress(0, 0, canSeek = false, soundNotSupported = false)
private val NO_TRACKS = MovieTracks(emptyList(), emptyList())

/**
 * Plays a movie on the one player of the app. It holds the permit, the states and the place. Creating it reads nothing
 * and creates no player.
 *
 * The place of the movie is always [progress]: while a stream plays it comes from the player, after a jump, during a long
 * pause and while the stream is opened again it is what the next request starts with.
 *
 * @param stopTuner [Tuner.stop]
 * @param scope runs on main and lives as long as the process
 */
internal class RealTitlePlayer(
    private val holder: PlayerHolder,
    private val parts: PlaybackParts,
    private val stopTuner: () -> Unit,
    private val movies: MovieStore,
    private val details: DetailsStore,
    private val history: HistoryStore,
    private val trackChoice: Tracks,
    private val scope: CoroutineScope,
) : TitlePlayer {
    /** What the user asked for. */
    private data class Wish(val filter: Filter, val movie: MovieId)

    override val state = MutableStateFlow<TitleState>(TitleState.Idle)
    override val progress = MutableStateFlow(NOTHING)
    override val tracks = MutableStateFlow(NO_TRACKS)

    /** null: no movie is open. */
    private var wish: Wish? = null

    /** null: the movie uses no connection, also during a long pause. */
    private var permit: Permit? = null

    /** Reads the movie and plays it. */
    private var viewing: Job? = null

    /** The picture or the sound of the stream is there, so the player knows place and length. */
    private var started = false

    /** Waits for further presses before the player jumps. null: no jump waits. */
    private var jump: Job? = null

    /** Gives the connection back after a long pause. */
    private var pauseLimit: Job? = null

    /** The movie whose place is to be saved. null: nothing of the movie was seen, or its end was saved. */
    private var seen: Seen? = null

    /** The place that was saved last. */
    private var savedMs = 0L

    /** One write after the other, so that the last place stays. */
    private val saving = Mutex()

    private data class Seen(val filter: Filter, val movie: PlayableMovie)

    override fun play(filter: Filter, movie: MovieId, fromMs: Long) {
        stop()
        stopTuner()
        wish = Wish(filter, movie)
        progress.value = NOTHING.copy(positionMs = fromMs)
        savedMs = fromMs
        read(before = null)
    }

    override fun pause() {
        if (state.value is TitleState.Playing) parts.streams.player.pause()
    }

    override fun goOn() {
        val movie = (state.value as? TitleState.Paused)?.movie ?: return
        if (permit != null) {
            parts.streams.player.play()
        } else {
            read(movie)
        }
    }

    override fun seekTo(positionMs: Long) {
        val now = progress.value
        val open = state.value.let {
            it is TitleState.Loading || it is TitleState.Playing || it is TitleState.Paused || it is TitleState.Reconnecting
        }
        if (!open || !now.canSeek) return
        val last = if (now.durationMs > 0) (now.durationMs - BEFORE_END_MS).coerceAtLeast(0) else Long.MAX_VALUE
        progress.value = now.copy(positionMs = positionMs.coerceIn(0, last))
        jump?.cancel()
        jump = scope.launch {
            delay(Tunables.SEEK_WAIT)
            jump = null
            // Without a stream, the next one starts at the new place.
            if (permit != null) parts.streams.player.seekTo(progress.value.positionMs)
            savePlace()
        }
    }

    override fun selectAudio(id: String) = withStream { player, profile -> trackChoice.selectAudio(player, profile, id) }

    override fun selectSubtitles(id: String?) = withStream { player, profile -> trackChoice.selectSubtitles(player, profile, id) }

    /** Without a stream of the movie there is nothing to choose, and the player can belong to a channel. */
    private fun withStream(change: suspend (Player, ProfileId) -> Unit) {
        val profile = wish?.filter?.profile ?: return
        if (!started) return
        scope.launch { change(parts.streams.player, profile) }
    }

    override fun retry() {
        (state.value as? TitleState.Stopped)?.let { read(it.movie) }
    }

    override fun stopTrying() {
        val movie = when (val now = state.value) {
            is TitleState.Loading -> now.movie
            is TitleState.Reconnecting -> now.movie
            else -> return
        }
        end(TitleState.Stopped(movie, StopCause.UserStopped))
    }

    override fun stop() {
        if (wish == null) return
        wish = null
        end(TitleState.Idle)
        progress.value = NOTHING
    }

    /** Reads the movie that the user asked for, and starts it. [before] is what played until now under its number. */
    private fun read(before: PlayableMovie?) {
        val asked = wish ?: return
        viewing?.cancel()
        viewing = scope.launch {
            val movie = movies.movieToPlay(asked.filter, asked.movie)
            if (movie == null || (before != null && !movie.isSame(before))) showGone() else view(movie)
        }
    }

    private fun showGone() {
        log.info("Movie {} is gone", wish?.movie?.value)
        end(TitleState.Stopped(null, StopCause.ChannelGone))
    }

    /** Plays the movie from the place of [progress] until nothing is left to try. To stop it earlier, call [endStream]. */
    private suspend fun view(movie: PlayableMovie) = coroutineScope {
        log.info("Movie {} loads", movie.card.movie.value)
        show(TitleState.Loading(movie))
        val account = parts.accounts.account(movie.account).first() ?: return@coroutineScope showGone()
        val stored = details.details(movie.card.movie)?.details
        if (progress.value.durationMs == 0L) progress.value = progress.value.copy(durationMs = (stored?.seconds ?: 0) * 1000L)
        wish?.let { trackChoice.prepare(parts.streams.player, it.filter.profile) }
        launch { followPlace() }
        val source = MovieSource(movie, stored?.extension ?: movie.extension)
        val cause = Viewing(parts, account, listOf(source), parts.openPermit(account).also { permit = it }).run()
        log.info("Movie {} stopped", movie.card.movie.value)
        // This also cancels followPlace.
        end(if (cause == null) TitleState.Ended(movie) else TitleState.Stopped(movie, cause))
    }

    /** Keeps [progress] up to date. */
    private suspend fun followPlace() {
        while (true) {
            readProgress()
            val unsaved = abs(progress.value.positionMs - savedMs)
            if (jump == null && unsaved >= Tunables.SAVE_PLACE_EVERY.inWholeMilliseconds) savePlace()
            delay(PROGRESS_STEP)
        }
    }

    /** The stream of a movie. It turns what [Viewing] reports into the states. */
    private inner class MovieSource(private val movie: PlayableMovie, private val extension: String?) : StreamSource {
        /** The movie was seen since [Viewing] began. */
        private var played = false

        /** Where the stream ended too early the last time. */
        private var earlyEndMs: Long? = null

        override val number get() = movie.card.movie.value

        override suspend fun address(server: ServerAddress) = parts.api.movieAddress(movie.account, movie.providerId, server, extension)

        override fun startAtMs(): Long {
            // A jump that still waits is part of this request.
            cancelJump()
            return progress.value.positionMs
        }

        override fun opening(reconnect: Int?) {
            // From here on the player no longer knows the place, because its stream is gone.
            if (started) savePlace()
            started = false
            tracks.value = NO_TRACKS
            show(if (reconnect == null) TitleState.Loading(movie) else TitleState.Reconnecting(movie, reconnect))
        }

        override fun plays(stream: OpenStream) {
            played = true
            started = true
            seen = wish?.let { Seen(it.filter, movie) }
            stream.onPlaying = { playerChanged(movie) }
            playerChanged(movie)
        }

        override fun tracksChanged(stream: OpenStream) = readProgress()

        override suspend fun whilePaused() {
            state.first { it !is TitleState.Paused }
        }

        /** An end that comes too early gets one more try. A second one at the same place is the end of what the provider has. */
        override fun isOver(): Boolean {
            readProgress()
            val (place, length) = progress.value
            val tolerance = Tunables.END_TOLERANCE.inWholeMilliseconds
            if (length > 0 && length - place <= tolerance) return true
            // Without a picture it is a broken file, not an end.
            if (!played) return false
            val before = earlyEndMs
            earlyEndMs = place
            return length == 0L || (before != null && abs(place - before) <= tolerance)
        }
    }

    /** Turns what the player does into a state. The headphones and other apps pause it too. */
    private fun playerChanged(movie: PlayableMovie) {
        if (!started) return
        val player = parts.streams.player
        if (player.playWhenReady) {
            pauseLimit?.cancel()
            show(TitleState.Playing(movie, waiting = !player.isPlaying))
        } else if (state.value !is TitleState.Paused) {
            show(TitleState.Paused(movie))
            pauseLimit = scope.launch {
                delay(Tunables.PAUSE_KEEPS_STREAM)
                log.info("Movie {} is paused for long, its connection is given back", movie.card.movie.value)
                readProgress()
                endStream()
            }
            savePlace()
        }
        readProgress()
    }

    /** Reads the place from the player, as long as its stream plays and no jump waits. */
    private fun readProgress() {
        if (!started) return
        val player = parts.streams.player
        val now = progress.value
        val found = trackChoice.read(player)
        tracks.value = MovieTracks(found.audio, found.subtitles)
        progress.value = Progress(
            positionMs = if (jump == null) player.currentPosition else now.positionMs,
            // Unknown lengths are negative.
            durationMs = player.duration.takeIf { it > 0 } ?: now.durationMs,
            canSeek = player.isCurrentMediaItemSeekable,
            soundNotSupported = found.soundNotSupported,
            pictureNotSupported = player.currentTracks.pictureNotSupported,
        )
    }

    /**
     * Saves the place without waiting for it, in [scope], because the screen can be gone at once. The daily read of the list
     * can give the number of this movie to another one while it plays, so the name is compared before.
     */
    private fun savePlace(ended: Boolean = false) {
        val (filter, movie) = seen ?: return
        readProgress()
        val (position, length) = progress.value
        savedMs = position
        // At the end, the place is the length. If no length is known, the movie is as long as it played.
        val end = if (length > 0) length else position
        val place = if (ended) Place(end, end) else Place(position, length)
        val at = parts.now()
        scope.launch {
            saving.withLock {
                val id = movie.card.movie
                if (movies.movieToPlay(filter, id)?.isSame(movie) != true) return@withLock
                if (history.savePlace(filter.profile, id, place, at) !is Written.Ok) log.info("The place of movie {} was not saved", id.value)
            }
        }
    }

    private fun cancelJump() {
        jump?.cancel()
        jump = null
    }

    /** Ends the stream and gives the connection back. [progress] keeps the place. */
    private fun endStream() {
        viewing?.cancel()
        pauseLimit?.cancel()
        cancelJump()
        started = false
        tracks.value = NO_TRACKS
        // Without a permit, the player can belong to a channel by now.
        if (permit != null) parts.streams.stop()
        permit?.close()
        permit = null
    }

    private fun end(last: TitleState) {
        savePlace(ended = last is TitleState.Ended)
        seen = null
        endStream()
        show(last)
    }

    private fun show(new: TitleState) {
        state.value = new
        holder.keepScreenOn = new is TitleState.Loading || new is TitleState.Playing || new is TitleState.Reconnecting
    }
}
